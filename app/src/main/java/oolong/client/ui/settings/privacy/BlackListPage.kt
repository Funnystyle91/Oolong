package oolong.client.ui.settings.privacy

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import oolong.client.R
import oolong.client.arch.Actions
import oolong.client.arch.LoadStatus
import oolong.client.arch.MessageController
import oolong.client.arch.PagerState
import oolong.client.arch.pager
import oolong.client.data.user.BlackSettings
import oolong.client.data.user.BlackedUser
import oolong.client.data.user.UserRepository
import oolong.client.navigation.LocalNavigator
import oolong.client.navigation.Navigator
import oolong.client.navigation.UserProfileKey
import oolong.client.ui.components.ErrorScreen
import oolong.client.ui.components.LoadMoreEffect
import oolong.client.ui.components.loadMoreFooter
import oolong.client.ui.designsystem.Avatar
import oolong.client.ui.designsystem.BackNavigationIcon
import oolong.client.ui.designsystem.EndPull
import oolong.client.ui.designsystem.GlassScaffold
import oolong.client.ui.designsystem.GlassTopBar
import oolong.client.ui.designsystem.GlassTopBarTitle
import oolong.client.ui.designsystem.MyLazyColumn
import oolong.client.ui.designsystem.PullRefresh
import oolong.client.ui.designsystem.SecondaryButton
import oolong.client.ui.designsystem.Sizes
import oolong.client.ui.designsystem.motionItem
import oolong.client.ui.designsystem.states.StateScreen
import oolong.client.ui.designsystem.theme.ExtendedTheme
import oolong.client.util.StringUtil
import oolong.core.designsystem.theme.Motion
import oolong.core.designsystem.theme.Spacing
import oolong.core.designsystem.theme.TextStyles
import javax.inject.Inject

/** The signed-in user's blacklist, a page at a time. */
@HiltViewModel
class BlackListViewModel @Inject constructor(
    private val repository: UserRepository,
    private val messages: MessageController,
) : ViewModel() {
    private val users = pager(initialKey = 1, itemKey = { it: BlackedUser -> it.user.id }) { page -> repository.blackList(page) }
    private val actions = Actions(viewModelScope)

    private val _leaving = MutableStateFlow(emptySet<Long>())

    /** Those being taken off the list, until the server answers. */
    val leaving = _leaving.asStateFlow()

    val state: StateFlow<PagerState<BlackedUser>> = users.state

    init {
        users.refresh()
    }

    fun refresh() = users.refresh()

    fun loadMore() = users.loadMore()

    /** Lifts every bar on [blacked] and takes them off the list, and offers to put them back. */
    fun remove(blacked: BlackedUser) = actions.launch("remove-${blacked.user.id}") {
        val place = users.state.value.items.indexOfFirst { it.user.id == blacked.user.id }
        if (place < 0) return@launch
        _leaving.update { it + blacked.user.id }
        runCatching { repository.setBlack(blacked.user.id, BlackSettings(follow = false, interact = false, chat = false)) }
            .onSuccess {
                users.update { list -> list.filterNot { it.user.id == blacked.user.id } }
                viewModelScope.launch {
                    if (messages.ask(R.string.toast_black_removed, R.string.button_undo)) putBack(blacked, place)
                }
            }
            .onFailure { messages.showError(R.string.toast_remove_black_failed, it) }
        _leaving.update { it - blacked.user.id }
    }

    private suspend fun putBack(blacked: BlackedUser, place: Int) {
        runCatching { repository.setBlack(blacked.user.id, blacked.settings) }
            .onSuccess {
                users.update { list ->
                    if (list.any { it.user.id == blacked.user.id }) list else list.toMutableList().apply { add(place.coerceAtMost(size), blacked) }
                }
            }
            .onFailure { messages.showError(R.string.toast_black_save_failed, it) }
    }
}

@Composable
fun BlackListPage(
    navigator: Navigator = LocalNavigator.current,
    viewModel: BlackListViewModel = hiltViewModel(),
) {
    val list by viewModel.state.collectAsStateWithLifecycle()
    val leaving by viewModel.leaving.collectAsStateWithLifecycle()
    GlassScaffold(
        backgroundColor = Color.Transparent,
        topBar = {
            GlassTopBar(
                title = { GlassTopBarTitle(text = stringResource(id = R.string.title_black_list)) },
                navigationIcon = { BackNavigationIcon(onBackPressed = { navigator.navigateUp() }) },
            )
        },
    ) { padding ->
        val error = (list.refresh as? LoadStatus.Error)?.error
        StateScreen(
            modifier = Modifier.fillMaxSize(),
            isEmpty = list.items.isEmpty(),
            isError = error != null,
            isLoading = list.refresh == LoadStatus.Loading,
            onReload = viewModel::refresh,
            errorScreen = { ErrorScreen(error = error) },
            emptyScreen = {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(id = R.string.black_list_empty),
                        style = TextStyles.label,
                        color = ExtendedTheme.colors.textSecondary,
                    )
                }
            },
        ) {
            val lazyListState = rememberLazyListState()
            LoadMoreEffect(lazyListState, enabled = list.hasMore && list.append == LoadStatus.Idle, onLoadMore = viewModel::loadMore)
            PullRefresh(refreshing = false, onRefresh = {}, enabled = false, endPull = if (list.hasMore) EndPull.None else EndPull.Tease) {
                MyLazyColumn(state = lazyListState, contentPadding = padding) {
                    items(list.items, key = { it.user.id }) { blacked ->
                        BlackedRow(
                            blacked = blacked,
                            onOpen = { navigator.navigate(UserProfileKey(blacked.user.id)) },
                            onRemove = { viewModel.remove(blacked) },
                            leaving = blacked.user.id in leaving,
                            modifier = Modifier.motionItem(this),
                        )
                    }
                    loadMoreFooter(list.append, list.hasMore, viewModel::loadMore)
                }
            }
        }
    }
}

/** One user: avatar, name, what they are barred from, and lifting it. */
@Composable
private fun BlackedRow(blacked: BlackedUser, onOpen: () -> Unit, onRemove: () -> Unit, leaving: Boolean, modifier: Modifier = Modifier) {
    // Dimmed at once, as the server takes a moment to let it go
    val shown = animateFloatAsState(if (leaving) LeavingAlpha else 1f, Motion.settle(Motion.ProgressThreshold), label = "leaving")
    val settings = blacked.settings
    val bars = listOfNotNull(
        stringResource(id = R.string.black_list_follow).takeIf { settings.follow },
        stringResource(id = R.string.black_list_interact).takeIf { settings.interact },
        stringResource(id = R.string.black_list_chat).takeIf { settings.chat },
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .graphicsLayer { alpha = shown.value }
            .padding(start = Spacing.md, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Avatar(data = StringUtil.getAvatarUrl(blacked.user.portrait), size = Sizes.Medium, contentDescription = null)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = blacked.user.displayName,
                style = TextStyles.nameCompact,
                color = ExtendedTheme.colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (bars.isNotEmpty()) {
                Text(
                    text = bars.joinToString(" · "),
                    style = TextStyles.caption,
                    color = ExtendedTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SecondaryButton(onClick = onRemove, enabled = !leaving, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            Text(text = stringResource(id = R.string.btn_remove_black), style = TextStyles.label)
        }
    }
}

/** How far a row dims while it is taken off its list. */
internal const val LeavingAlpha = 0.4f
