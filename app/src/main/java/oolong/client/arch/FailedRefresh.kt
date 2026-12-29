package oolong.client.arch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import oolong.client.R

/**
 * Tells the user through [messages] when refreshing these lists fails while they have items: the
 * items stay, so without a word the pull would seem to have worked. An empty list shows the error
 * in its place.
 */
fun <T> Flow<PagerState<T>>.tellFailedRefresh(scope: CoroutineScope, messages: MessageController) {
    map { list -> (list.refresh as? LoadStatus.Error)?.error?.takeIf { list.items.isNotEmpty() } }
        .distinctUntilChanged()
        .filterNotNull()
        .onEach { messages.showError(R.string.toast_refresh_failed, it) }
        .launchIn(scope)
}
