package oolong.client.ui.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import oolong.core.designsystem.theme.Motion

private val EnterBlur = 8.dp
private const val EnterScale = 0.96f

/** Opacity runs ahead of the spring, which starts from rest and would keep it faint at first. */
private const val EnterFadeFaster = 2.5f

/**
 * Shows [targetState]'s content in a region, such as loading, results or a page's body, and
 * replaces it as a whole when the state changes (design-system.md §7.2): what was there fades
 * away while the new content condenses from blurred and a little smaller into focus. With motion
 * reduced it only fades. The first state shows at once. For a line of text use [Refocus].
 *
 * @param contentKey what makes two states different content; states with the same key update in
 * place, as an account's counts do, without a swap
 */
@Composable
fun <T> ContentSwap(
    targetState: T,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    contentKey: (T) -> Any? = { it },
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        contentAlignment = contentAlignment,
        contentKey = contentKey,
        transitionSpec = { EnterTransition.None togetherWith fadeOut(Motion.fadeOut()) using null },
        label = "ContentSwap",
    ) { shown ->
        val focus = transition.animateFloat(
            transitionSpec = { Motion.settle(Motion.ProgressThreshold) },
            label = "ContentSwapFocus",
        ) { if (it == EnterExitState.PreEnter) 0f else 1f }
        Box(
            modifier = Modifier.condense({ focus.value }, blur = EnterBlur, scale = EnterScale, fadeFaster = EnterFadeFaster),
            contentAlignment = contentAlignment,
        ) {
            content(shown)
        }
    }
}

/**
 * [ContentSwap] for content laid out as what it replaces is, bars and all, as a page is over its
 * placeholders: one fades into the other where they are, so what the two share stands still. A
 * whole page takes long to show for the first time, so the fade waits until it is there.
 */
@Composable
fun <T> InPlaceSwap(targetState: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    var shown by remember { mutableStateOf(targetState) }
    val arriving = remember(targetState) { Animatable(if (targetState == shown) 1f else 0f) }
    LaunchedEffect(targetState) {
        if (targetState == shown) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        arriving.animateTo(1f, Motion.fadeIn())
        shown = targetState
    }
    Box(modifier = modifier) {
        for (state in if (targetState == shown) listOf(shown) else listOf(shown, targetState)) {
            key(state) {
                Box(modifier = Modifier.graphicsLayer { alpha = if (state == targetState) arriving.value else 1f - arriving.value }) {
                    content(state)
                }
            }
        }
    }
}
