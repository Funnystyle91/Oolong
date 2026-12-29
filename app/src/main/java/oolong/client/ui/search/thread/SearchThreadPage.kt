package oolong.client.ui.search.thread

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import oolong.client.arch.LoadStatus
import oolong.client.arch.PagerState
import oolong.client.data.block.BlockVerdict
import oolong.client.model.SearchAuthor
import oolong.client.model.SearchOrder
import oolong.client.model.SearchedPost
import oolong.client.ui.components.ErrorScreen
import oolong.client.ui.components.LoadMoreEffect
import oolong.client.ui.components.SearchThreadList
import oolong.client.ui.components.loadMoreFooter
import oolong.client.ui.designsystem.EndPull
import oolong.client.ui.designsystem.PullRefresh
import oolong.client.ui.designsystem.states.StateScreen
import oolong.core.designsystem.theme.Motion

/** Threads and replies a search found, which pull down to search again and load more at their end. */
@OptIn(ExperimentalMaterialApi::class)
@Composable
fun SearchThreadResults(
    list: PagerState<SearchedPost>,
    keyword: String,
    order: SearchOrder,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (SearchedPost) -> Unit,
    onOpenUser: (SearchAuthor) -> Unit,
    onOpenForum: (forumName: String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    blocks: ImmutableMap<String, BlockVerdict> = persistentMapOf(),
) {
    val refreshing = list.refresh == LoadStatus.Loading
    val error = (list.refresh as? LoadStatus.Error)?.error
    StateScreen(
        modifier = Modifier.fillMaxSize(),
        isEmpty = list.items.isEmpty(),
        isError = error != null,
        isLoading = refreshing,
        onReload = onRefresh,
        errorScreen = { ErrorScreen(error = error) },
    ) {
        // Another order starts from the top, once its results take the place of those dimmed
        val listed = remember { arrayOf(order) }
        if (!list.held) listed[0] = order
        val dim = animateFloatAsState(if (list.held) HeldAlpha else 1f, Motion.settle(Motion.ProgressThreshold), label = "searchSwitching")
        val lazyListState = key(listed[0]) { rememberLazyListState() }
        LoadMoreEffect(lazyListState, enabled = !list.held && list.hasMore && list.append == LoadStatus.Idle, onLoadMore = onLoadMore)
        PullRefresh(
            refreshing = refreshing && !list.held,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = dim.value },
            indicatorTop = contentPadding.calculateTopPadding(),
            endPull = if (list.hasMore) EndPull.None else EndPull.Tease,
        ) {
            SearchThreadList(
                data = list.items,
                lazyListState = lazyListState,
                onItemClick = onOpen,
                onItemUserClick = onOpenUser,
                onItemForumClick = onOpenForum,
                searchKeyword = keyword,
                contentPadding = contentPadding,
                blockOf = { blocks[it.key] },
                footer = { loadMoreFooter(list.append, list.hasMore, onLoadMore) },
            )
        }
    }
}

/** How far results dim while those in another order load. */
internal const val HeldAlpha = 0.4f
