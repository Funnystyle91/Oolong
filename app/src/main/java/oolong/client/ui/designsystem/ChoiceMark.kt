package oolong.client.ui.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import oolong.core.designsystem.theme.LocalReduceMotion
import oolong.core.designsystem.theme.Motion

/**
 * The [mark] of the one chosen among several: grows in as it is [chosen] and out as another is.
 * With motion reduced it only fades.
 */
@Composable
fun ChoiceMark(chosen: Boolean, modifier: Modifier = Modifier, mark: @Composable () -> Unit) {
    val reduced = LocalReduceMotion.current
    AnimatedVisibility(
        visible = chosen,
        modifier = modifier,
        enter = if (reduced) fadeIn(Motion.fadeIn()) else fadeIn(Motion.fadeIn()) + scaleIn(Motion.pop(Motion.ProgressThreshold), initialScale = 0.6f),
        exit = if (reduced) fadeOut(Motion.fadeOut()) else fadeOut(Motion.fadeOut()) + scaleOut(Motion.dismiss(Motion.ProgressThreshold), targetScale = 0.6f),
    ) { mark() }
}
