package oolong.client.ui.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import oolong.core.designsystem.theme.PressFeedback
import oolong.core.designsystem.theme.pressScale

/** Makes a round thing on the page, such as an avatar, a button: it presses in, dimmed to its circle. */
@Composable
fun Modifier.roundPress(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return pressScale(interaction).clickable(interaction, PressFeedback.overlay(CircleShape), onClick = onClick)
}
