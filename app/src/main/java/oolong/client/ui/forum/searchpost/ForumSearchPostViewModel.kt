package oolong.client.ui.forum.searchpost

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
import oolong.client.model.ForumSearchOrder
import oolong.client.model.SearchHistoryItem
import oolong.client.model.SearchedPost
import oolong.client.model.User
import oolong.client.navigation.ForumSearchPostKey

@Immutable
data class ForumSearchPostState(
    val forumName: String,
    /** The keyword searched for; empty until the user searches, while the history shows. */
    val keyword: String = "",
    val order: ForumSearchOrder = ForumSearchOrder.Newest,
    val onlyThreads: Boolean = false,
    val list: PagerState<SearchedPost> = PagerState(refresh = LoadStatus.Loading),
    /** What block rules say of the results, by [SearchedPost.key]; those they let through are left out. */
    val blocks: ImmutableMap<String, BlockVerdict> = persistentMapOf(),
    /** The keywords searched for in this forum; null until they are read. */
    val history: ImmutableList<SearchHistoryItem>? = null,
)

/** Searching one forum's threads and replies. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = ForumSearchPostViewModel.Factory::class)
class ForumSearchPostViewModel @AssistedInject constructor(
    @Assisted key: ForumSearchPostKey,
    private val repository: SearchRepository,
    private val messages: MessageController,
    blockRuleSource: BlockRuleSource,
) : ViewModel() {
    private val forumName: String = key.forumName
    private val forumId: Long = key.forumId

    private val actions = Actions(viewModelScope)
    private val local = MutableStateFlow(Local())
    private val pager = MutableStateFlow<Pager<Int, SearchedPost>?>(null)

    /** What was found in the order chosen before, or of all kinds, to show until what is asked for now comes. */
    private var before = PagerState<SearchedPost>()

    /** What is still shown, and what it was asked for with, while [job] waits for what was just asked for. */
    private class Switching(val pager: Pager<Int, SearchedPost>, val asked: Local, val job: Job)

    private var switching: Switching? = null

    private data class Local(
        val keyword: String = "",
        val order: ForumSearchOrder = ForumSearchOrder.Newest,
        val onlyThreads: Boolean = false,
    )

    val state: StateFlow<ForumSearchPostState> = combine(
        local,
        pager.flatMapLatest { it?.state?.holding(before) ?: flowOf(PagerState(refresh = LoadStatus.Loading)) },
        repository.forumHistory(forumName),
        blockRuleSource.rules,
    ) { local, list, history, rules ->
        ForumSearchPostState(
            forumName = forumName,
            keyword = local.keyword,
            order = local.order,
            onlyThreads = local.onlyThreads,
            list = list,
            blocks = list.items.mapNotNull { post ->
                val author = User(post.author.id, post.author.name, post.author.nameShow, post.author.portrait)
                rules.check(Blockable(author, post.content, BlockPlace.Forum, title = post.title, forum = forumName))
                    ?.let { post.key to it }
            }.toMap().toImmutableMap(),
            history = history.toImmutableList(),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ForumSearchPostState(forumName))

    init {
        pager.filterNotNull().flatMapLatest { it.state }.tellFailedRefresh(viewModelScope, messages)
    }

    /** Searches for [keyword], or with a blank one goes back to the history. */
    fun search(keyword: String) {
        val trimmed = keyword.trim()
        local.update { it.copy(keyword = trimmed) }
        if (trimmed.isEmpty()) {
            pager.value = null
            return
        }
        viewModelScope.launch { runCatching { repository.remember(trimmed, forumName) } }
        before = PagerState()
        load()
    }

    fun refresh() {
        // What was found stays in place while it loads again, as on any list pulled to refresh
        val current = pager.value
        if (current != null) current.refresh() else load()
    }

    fun loadMore() {
        pager.value?.loadMore()
    }

    fun setOrder(order: ForumSearchOrder) {
        if (order == local.value.order) return
        switchTo { it.copy(order = order) }
    }

    fun setOnlyThreads(onlyThreads: Boolean) {
        if (onlyThreads == local.value.onlyThreads) return
        switchTo { it.copy(onlyThreads = onlyThreads) }
    }

    /** Asks for what [change] asks for; what was found stays till it comes, and is gone back to if it doesn't. */
    private fun switchTo(change: (Local) -> Local) {
        val shown = switching?.takeIf { it.job.isActive }?.also { it.job.cancel() }
        val previous = shown?.pager ?: pager.value
        val asked = shown?.asked ?: local.value
        before = state.value.list
        local.update(change)
        if (previous == null) return
        load()
        val next = pager.value ?: return
        val job = viewModelScope.launch {
            val error = (next.state.first { it.refresh != LoadStatus.Loading }.refresh as? LoadStatus.Error)?.error ?: return@launch
            if (pager.value !== next || previous.state.value.items.isEmpty()) return@launch
            pager.value = previous
            local.value = asked
            messages.showError(R.string.toast_refresh_failed, error)
        }
        switching = Switching(previous, asked, job)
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
        runCatching { repository.clearForumHistory(forumName) }
            .onSuccess { offerBack(R.string.toast_clear_success, it) }
            .onFailure { messages.showError(R.string.toast_clear_failure, it) }
    }

    private fun load() {
        val (keyword, order, onlyThreads) = local.value
        if (keyword.isEmpty()) return
        pager.value = pager(initialKey = 1, itemKey = { post: SearchedPost -> "${post.threadId}_${post.postId}_${post.subPostId}" }) { page ->
            repository.threadsInForum(keyword, forumName, forumId, order, onlyThreads, page)
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(key: ForumSearchPostKey): ForumSearchPostViewModel
    }
}
