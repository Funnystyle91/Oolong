package oolong.client.ui.chat

import androidx.compose.foundation.layout.PaddingValues
import oolong.client.model.PrivateMessage
import oolong.client.testing.LegacyAppRule
import oolong.client.testing.captureScreenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "+w393dp-h851dp-xxhdpi")
class PrivateChatScreenshotTest {
    @get:Rule
    val legacyApp = LegacyAppRule()

    private fun text(id: Long, text: String, fromMe: Boolean = true, failure: String? = null, failed: Boolean = false) = PrivateMessage(
        id = id,
        peerId = 1,
        fromMe = fromMe,
        content = PrivateMessage.Content.Text(text),
        time = 1_700_000_000,
        delivery = if (failed) PrivateMessage.Delivery.Failed else PrivateMessage.Delivery.Sent,
        failure = failure,
    )

    @Test
    fun failed() {
        captureScreenshot {
            ChatList(
                list = listOf(
                    text(1, "这个怎么修？", fromMe = false),
                    text(2, "先看看说明书"),
                    text(-3, "第一页就有", failed = true, failure = "无法连接网络"),
                    text(-4, "照着上面的步骤一步一步来，注意先把电源关掉，再把后面的螺丝拧下来", failed = true),
                ),
                peerRead = 0,
                padding = PaddingValues(),
                sent = 0,
                onTapAway = {},
                onLoadOlder = {},
                picture = { null },
                onResend = {},
                onDelete = {},
            )
        }
    }
}
