package oolong.client.ui.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import oolong.client.ui.designsystem.theme.ExtendedTheme
import oolong.core.designsystem.theme.LocalReduceMotion
import oolong.core.designsystem.theme.Motion

/** [count] as a badge says it, or null for none. */
fun badgeText(count: Int): String? = when {
    count <= 0 -> null
    count > 99 -> "99+"
    else -> count.toString()
}

/**
 * How many new things there are, in a circle, or a capsule as wide as the count needs. It pops in
 * when something new comes, a new count refocuses, and once read (a null [text]) it shrinks away
 * still showing its last count. With motion reduced it only fades.
 *
 * @param inset room around the badge that comes and goes with it
 */
@Composable
fun CountBadge(
    text: String?,
    modifier: Modifier = Modifier,
    inset: Modifier = Modifier,
    size: Dp = 18.dp,
    padding: Dp = 5.dp,
    style: TextStyle = BadgeStyle,
) {
    var shown by remember { mutableStateOf(text.orEmpty()) }
    if (text != null) shown = text
    val reduced = LocalReduceMotion.current
    AnimatedVisibility(
        visible = text != null,
        enter = if (reduced) fadeIn(Motion.fadeIn()) else fadeIn(Motion.fadeIn()) + scaleIn(Motion.pop(), initialScale = 0.4f),
        exit = if (reduced) fadeOut(Motion.fadeOut()) else fadeOut(Motion.fadeOut()) + scaleOut(Motion.dismiss(), targetScale = 0.4f),
        modifier = modifier,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = inset
                .heightIn(min = size)
                .widthIn(min = size)
                .background(color = ExtendedTheme.colors.emphasis, shape = CircleShape)
                .padding(horizontal = padding),
        ) {
            Refocus(targetState = shown) {
                Text(text = it, textAlign = TextAlign.Center, color = Color.White, maxLines = 1, style = style)
            }
        }
    }
}

private val BadgeStyle = TextStyle(fontSize = 11.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
