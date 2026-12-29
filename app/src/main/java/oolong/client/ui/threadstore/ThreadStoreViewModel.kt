package oolong.client.ui.threadstore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import oolong.client.R
import oolong.client.arch.Actions
import oolong.client.arch.MessageController
import oolong.client.arch.PagerState
import oolong.client.arch.pager
import oolong.client.data.store.ThreadStoreRepository
import oolong.client.model.StoredThread
import javax.inject.Inject

/** The user's thread store, loaded page by page. */
@HiltViewModel
class ThreadStoreViewModel @Inject constructor(
    private val repository: ThreadStoreRepository,
    private val messages: MessageController,
) : ViewModel() {
    private val actions = Actions(viewModelScope)
    private val pager = pager(initialKey = 0, itemKey = StoredThread::threadId) { page -> repository.page(page) }

    val state: StateFlow<PagerState<StoredThread>> = pager.state

    /** The threads on their way out of the store, which wait dimmed for the server. */
    val removing: StateFlow<Set<Long>> get() = _removing
    private val _removing = MutableStateFlow(emptySet<Long>())

    init {
        // A thread read on from here comes back with its mark moved, or gone if it was taken out there
        viewModelScope.launch {
            repository.changes.collect { change ->
                pager.update { threads ->
                    if (change.markPostId == null) {
                        threads.filterNot { it.threadId == change.threadId }
                    } else {
                        threads.map { if (it.threadId == change.threadId) it.readUpTo(change.markPostId) else it }
                    }
                }
            }
        }
    }

    fun refresh() = pager.refresh()

    fun loadMore() = pager.loadMore()

    /** Takes [thread] out of the store, and off the list once the server agrees, with a way to put it back. */
    fun remove(thread: StoredThread) = actions.launch("remove-${thread.threadId}") {
        _removing.update { it + thread.threadId }
        runCatching { repository.remove(thread.threadId) }
            .also { _removing.update { it - thread.threadId } }
            .onSuccess {
                val place = state.value.items.indexOfFirst { it.threadId == thread.threadId }
                pager.update { threads -> threads.filterNot { it.threadId == thread.threadId } }
                offerBack(thread, place)
            }
            .onFailure { messages.showError(R.string.delete_store_failure, it) }
    }

    private fun offerBack(thread: StoredThread, place: Int) {
        viewModelScope.launch {
            if (!messages.ask(R.string.delete_store_success, R.string.button_undo)) return@launch
            runCatching { repository.putBack(thread) }
                .onSuccess {
                    pager.update { threads ->
                        if (threads.any { it.threadId == thread.threadId }) threads
                        else threads.toMutableList().apply { add(place.coerceIn(0, size), thread) }
                    }
                }
                .onFailure { messages.showError(R.string.message_add_favorite_failure, it) }
        }
    }
}
