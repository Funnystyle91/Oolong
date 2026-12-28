package oolong.client.ui.search

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import oolong.client.R
import oolong.client.arch.Actions
import oolong.client.arch.LoadStatus
import oolong.client.arch.MessageController
import oolong.client.arch.Pager
import oolong.client.arch.PagerState
import oolong.client.arch.holding
import oolong.client.arch.pager
import oolong.client.arch.tellFailedRefresh
import oolong.client.data.block.BlockPlace
import oolong.client.data.block.BlockRuleSource
import oolong.client.data.block.BlockVerdict
import oolong.client.data.block.Blockable
import oolong.client.data.search.SearchRepository
import oolong.client.model.SearchHistoryItem
import oolong.client.model.SearchMatches
import oolong.client.model.SearchOrder
import oolong.client.model.SearchedForum
import oolong.client.model.SearchedPost
import oolong.client.model.SearchedUser
import oolong.client.model.User
import javax.inject.Inject

/** The kinds of results a search shows, each in its own tab. */
enum class SearchTab { Forums, Threads, Users }

/** Forums or users found for a keyword, and how loading them went. */
@Immutable
data class MatchesState<T>(
    val matches: SearchMatches<T> = SearchMatches(),
    val load: LoadStatus = LoadStatus.Loading,
)

@Immutable
data class SearchState(
    /** The keyword searched for; empty while the user is still typing one. */
    val keyword: String = "",
    /** The keywords searched for before; null until they are read. */
    val history: ImmutableList<SearchHistoryItem>? = null,
    /** Keywords that start like what the user typed. */
    val suggestions: ImmutableList<String> = persistentListOf(),
    val forums: MatchesState<SearchedForum> = MatchesState(),
    val threads: PagerState<SearchedPost> = PagerState(refresh = LoadStatus.Loading),
    /** How the block rules block found threads, by [SearchedPost.key]. */
    val threadBlocks: ImmutableMap<String, BlockVerdict> = persistentMapOf(),
    val users: MatchesState<SearchedUser> = MatchesState(),
    val order: SearchOrder = SearchOrder.Newest,
)

/**
 * Searching Tieba: the keywords searched before, suggestions while typing and, once the user
 * searches, the forums, threads and users found, each loaded the first time its tab shows.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: SearchRepository,
    private val messages: MessageController,
    blockRuleSource: BlockRuleSource,
) : ViewModel() {
    private val actions = Actions(viewModelScope)
    private val input = MutableStateFlow("")
    private val suggestions = MutableStateFlow<List<String>>(emptyList())
    private val local = MutableStateFlow(Local())
    private val threadPager = MutableStateFlow<Pager<Int, SearchedPost>?>(null)

    /** The threads in the order chosen before, to show until those in the new one come. */
    private var threadsBefore = PagerState<SearchedPost>()
    private val loadJobs = mutableMapOf<SearchTab, Job>()

    /** The threads still shown, and their order, while [job] waits for those in an order just picked. */
    private class Switching(val pager: Pager<Int, SearchedPost>, val order: SearchOrder, val job: Job)

    private var switching: Switching? = null

    private data class Local(
        val keyword: String = "",
        val order: SearchOrder = SearchOrder.Newest,
        val forums: MatchesState<SearchedForum> = MatchesState(),
        val users: MatchesState<SearchedUser> = MatchesState(),
        /** The tabs loaded for the keyword. */
        val opened: Set<SearchTab> = emptySet(),
    )

    val state: StateFlow<SearchState> = combine(
        local,
        repository.history,
        suggestions,
        threadPager.flatMapLatest { it?.state?.holding(threadsBefore) ?: flowOf(PagerState(refresh = LoadStatus.Loading)) },
        blockRuleSource.rules,
    ) { local, history, suggestions, threads, rules ->
        SearchState(
            keyword = local.keyword,
            history = history.toImmutableList(),
            suggestions = suggestions.toImmutableList(),
            forums = local.forums,
            threads = threads,
            threadBlocks = threads.items.mapNotNull { post ->
                val author = User(post.author.id, post.author.name, post.author.nameShow, post.author.portrait)
                rules.check(Blockable(author, post.content, BlockPlace.Feeds, title = post.title, forum = post.forumName))
                    ?.let { post.key to it }
            }.toMap().toImmutableMap(),
            users = local.users,
            order = local.order,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SearchState())

    init {
        threadPager.filterNotNull().flatMapLatest { it.state }.tellFailedRefresh(viewModelScope, messages)
        input.debounce(SUGGESTION_DELAY_MILLIS)
            .mapLatest { text ->
                if (text.isBlank()) emptyList() else runCatching { repository.suggestions(text) }.getOrDefault(emptyList())
            }
            .onEach { suggestions.value = it }
            .launchIn(viewModelScope)
    }

    /** Asks for suggestions for what the user typed, once they pause typing. */
    fun onInputChange(text: String) {
        input.value = text
    }

    /** Searches for [keyword], or with a blank one goes back to the history. */
    fun search(keyword: String) {
        val trimmed = keyword.trim()
        // What was typed is asked for now; suggestions for it, also those on their way, are late
        input.value = ""
        suggestions.value = emptyList()
        if (trimmed.isNotEmpty() && trimmed == local.value.keyword) {
            // Searched for once more, it is found anew
            local.value.opened.forEach(::refresh)
            return
        }
        loadJobs.values.forEach { it.cancel() }
        loadJobs.clear()
        threadsBefore = PagerState()
        threadPager.value = null
        local.update { Local(keyword = trimmed, order = it.order) }
        if (trimmed.isNotEmpty()) viewModelScope.launch { runCatching { repository.remember(trimmed) } }
    }

    /** Starts loading [tab] for the keyword unless it already has. */
    fun open(tab: SearchTab) {
        val current = local.value
        if (current.keyword.isEmpty() || tab in current.opened) return
        local.update { it.copy(opened = it.opened + tab) }
        load(tab)
    }

    fun refresh(tab: SearchTab) {
        if (local.value.keyword.isEmpty()) return
        local.update { it.copy(opened = it.opened + tab) }
        // The threads found stay in place while they load again, as on any list pulled to refresh
        val threads = threadPager.value
        if (tab == SearchTab.Threads && threads != null) threads.refresh() else load(tab)
    }

    fun loadMoreThreads() {
        threadPager.value?.loadMore()
    }

    fun setOrder(order: SearchOrder) {
        if (order == local.value.order) return
        val shown = switching?.takeIf { it.job.isActive }?.also { it.job.cancel() }
        val pager = shown?.pager ?: threadPager.value
        val before = shown?.order ?: local.value.order
        threadsBefore = state.value.threads
        local.update { it.copy(order = order) }
        if (pager == null) return
        load(SearchTab.Threads)
        val next = threadPager.value ?: return
        // Those found stay till they come in the other order; if they don't, it goes back to theirs
        val job = viewModelScope.launch {
            val error = (next.state.first { it.refresh != LoadStatus.Loading }.refresh as? LoadStatus.Error)?.error ?: return@launch
            if (threadPager.value !== next || pager.state.value.items.isEmpty()) return@launch
            threadPager.value = pager
            local.update { it.copy(order = before) }
            messages.showError(R.string.toast_refresh_failed, error)
        }
        switching = Switching(pager, before, job)
    }

    fun forget(item: SearchHistoryItem) = actions.launch("forget-${item.id}") {
        runCatching { repository.forget(item) }
            .onSuccess { offerBack(R.string.toast_delete_success, it) }
            .onFailure { messages.showError(R.string.toast_delete_failure, it) }
    }

    /** Says with [message] that keywords were deleted, with the way to put them back. */
    private fun offerBack(@StringRes message: Int, restore: SearchRepository.Restore) {
        viewModelScope.launch { if (messages.ask(message, R.string.button_undo)) restore() }
    }

    fun clearHistory() = actions.launch("clear") {
        runCatching { repository.clearHistory() }
            .onSuccess { offerBack(R.string.toast_clear_success, it) }
            .onFailure { messages.showError(R.string.toast_clear_failure, it) }
    }

    private fun load(tab: SearchTab) {
        val keyword = local.value.keyword
        when (tab) {
            SearchTab.Threads -> {
                val order = local.value.order
                threadPager.value = pager(initialKey = 1, itemKey = SearchedPost::key) { page ->
                    repository.threads(keyword, order, page)
                }
            }

            SearchTab.Forums -> loadMatches(tab, { repository.forums(keyword) }) { state -> copy(forums = state(forums)) }
            SearchTab.Users -> loadMatches(tab, { repository.users(keyword) }) { state -> copy(users = state(users)) }
        }
    }

    private fun <T> loadMatches(
        tab: SearchTab,
        fetch: suspend () -> SearchMatches<T>,
        set: Local.((MatchesState<T>) -> MatchesState<T>) -> Local,
    ) {
        loadJobs[tab]?.cancel()
        local.update { it.set { state -> state.copy(load = LoadStatus.Loading) } }
        loadJobs[tab] = viewModelScope.launch {
            try {
                val matches = fetch()
                local.update { it.set { MatchesState(matches, LoadStatus.Idle) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                local.update { it.set { state -> state.copy(load = LoadStatus.Error(e)) } }
            }
        }
    }

    private companion object {
        const val SUGGESTION_DELAY_MILLIS = 500L
    }
}
