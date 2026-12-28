package oolong.client.ui.designsystem

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import kotlinx.coroutines.delay
import oolong.client.R
import oolong.client.media.FileUtil
import oolong.client.ui.designsystem.theme.ExtendedTheme
import oolong.client.ui.designsystem.theme.Symbols
import oolong.core.designsystem.theme.Motion
import oolong.core.designsystem.theme.PressFeedback
import oolong.core.designsystem.theme.SmoothCornerShape
import oolong.core.designsystem.theme.pressScale

/**
 * A voice post: a capsule with a play button and its length, filled a shade darker as far as it
 * has played. Longer voices draw longer capsules. Dragging along it moves the playing position;
 * one voice plays at a time, wherever it is; a long press saves it.
 *
 * @param duration its length in milliseconds
 */
@Composable
fun VoicePlayer(
    url: String,
    duration: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = ExtendedTheme.colors
    val playing = VoicePlayback.url == url
    val state = if (playing) VoicePlayback.state else VoiceState.Idle
    val length = duration.toLong().takeIf { it > 0 } ?: VoicePlayback.duration.takeIf { playing } ?: 0L
    // Where a drag along the capsule has moved the position to, as a fraction, while dragging
    var dragged by remember { mutableStateOf<Float?>(null) }
    // Read as it draws and by the gesture, not here: it moves many times a second
    val currentLength by rememberUpdatedState(length)
    val playedNow = remember(url) {
        {
            val total = currentLength
            if (VoicePlayback.url == url && total > 0) (VoicePlayback.position.toFloat() / total).coerceIn(0f, 1f) else 0f
        }
    }
    // Once over, the fill fades from where it was instead of vanishing
    val lit = animateFloatAsState(if (playing || dragged != null) 1f else 0f, if (playing) Motion.fadeIn() else Motion.fadeOut(), label = "voiceFill")
    val lastFraction = remember(url) { floatArrayOf(0f) }

    // Stops when the voice leaves the screen
    DisposableEffect(url) {
        onDispose { if (VoicePlayback.url == url) VoicePlayback.stop() }
    }
    LaunchedEffect(playing, state) {
        while (playing && state == VoiceState.Playing) {
            VoicePlayback.updatePosition()
            delay(positionInterval(currentLength))
        }
    }

    val save = stringResource(id = R.string.menu_save_audio)
    val interactions = remember { MutableInteractionSource() }
    // The length may only be known once it has loaded
    val width by animateDpAsState(widthOf(length), Motion.settle(), label = "voiceWidth")
    Box(
        modifier = modifier
            .pressScale(interactions)
            .longPressMenu(
                items = { listOf(ContextMenuItem(Symbols.Download, save) { saveVoice(context, url) }) },
                onClick = { VoicePlayback.toggle(context, url) },
                indication = PressFeedback.overlay(SmoothCornerShape.Capsule),
                interactionSource = interactions,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .width(width)
                .height(40.dp)
                .background(colors.accent.copy(alpha = 0.10f), SmoothCornerShape.Capsule)
                .drawWithCache {
                    val outline = SmoothCornerShape.Capsule.createOutline(size, layoutDirection, this)
                    val fill = colors.accent.copy(alpha = 0.22f)
                    onDrawBehind {
                        val now = dragged ?: playedNow()
                        if (dragged != null || VoicePlayback.url == url) lastFraction[0] = now
                        val alpha = lit.value
                        if (alpha > 0f && lastFraction[0] > 0f) {
                            clipRect(right = size.width * lastFraction[0]) { drawOutline(outline, fill, alpha = alpha) }
                        }
                    }
                }
                .pointerInput(url, length) {
                    if (length <= 0) return@pointerInput
                    // By how far the finger moves, not where it lands: a drag that starts on the
                    // play button does not jump to the start
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = playedNow() },
                        onDragEnd = {
                            dragged?.let { VoicePlayback.seek(context, url, (it * length).toLong()) }
                            dragged = null
                        },
                        onDragCancel = { dragged = null },
                    ) { change, amount ->
                        change.consume()
                        dragged = ((dragged ?: playedNow()) + amount / size.width).coerceIn(0f, 1f)
                    }
                }
                .padding(start = 6.dp, end = 14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(28.dp).background(colors.accent, CircleShape),
            ) {
                Refocus(targetState = state) { shown ->
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(18.dp)) {
                        when (shown) {
                            VoiceState.Loading -> CircularProgressIndicator(
                                color = colors.onAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp),
                            )
                            VoiceState.Playing -> Icon(Symbols.PauseFill, contentDescription = null, tint = colors.onAccent)
                            VoiceState.Idle -> Icon(Symbols.PlayArrowFill, contentDescription = null, tint = colors.onAccent)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            val time by remember(url, state, length) {
                derivedStateOf {
                    val held = dragged
                    formatTime(
                        when {
                            held != null -> (held * length).toLong()
                            state == VoiceState.Idle -> length
                            else -> VoicePlayback.position
                        }
                    )
                }
            }
            Text(
                text = time,
                color = colors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                // Digits of one width, so the time doesn't shake as it counts
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}

/** How often the position is read: often enough that the fill moves by about a pixel, up to every frame. */
private fun positionInterval(length: Long) = (length / 500).coerceIn(16L, 100L)

/** Longer for longer voices, between a short and a long capsule; a minute or more is the longest. */
private fun widthOf(length: Long) = (MinWidth.value + (MaxWidth.value - MinWidth.value) * (length / 60_000f).coerceIn(0f, 1f)).dp

private val MinWidth = 140.dp
private val MaxWidth = 240.dp

private fun formatTime(millis: Long): String {
    val seconds = (millis / 1000).toInt()
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private fun saveVoice(context: Context, url: String) {
    val md5 = url.toUri().getQueryParameter("voice_md5")
    FileUtil.downloadBySystem(context, FileUtil.FILE_TYPE_AUDIO, url, (md5 ?: System.currentTimeMillis().toString()) + ".mp3")
}

enum class VoiceState { Idle, Loading, Playing }

/** The one voice playing, if any: starting another stops it. */
@Stable
object VoicePlayback {
    var url by mutableStateOf<String?>(null)
        internal set
    var state by mutableStateOf(VoiceState.Idle)
        internal set
    var position by mutableLongStateOf(0L)
        internal set
    var duration by mutableLongStateOf(0L)
        private set

    private var player: ExoPlayer? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> duration = player?.duration?.coerceAtLeast(0) ?: 0
                Player.STATE_ENDED -> stop()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) state = VoiceState.Playing else if (state == VoiceState.Playing) state = VoiceState.Idle
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            stop()
        }
    }

    /** Plays [url], or pauses it if it is the one playing. */
    fun toggle(context: Context, url: String) {
        val current = player
        if (this.url == url && current != null) {
            if (current.isPlaying) current.pause() else current.play()
            return
        }
        stop()
        this.url = url
        state = VoiceState.Loading
        position = 0
        duration = 0
        player = buildPlayer(context).apply {
            addListener(listener)
            setMediaItem(MediaItem.fromUri(url))
            prepare()
            play()
        }
    }

    /** Plays [url] from [position], from where it is if it is the one playing. */
    fun seek(context: Context, url: String, position: Long) {
        if (this.url != url || player == null) toggle(context, url)
        player?.run {
            seekTo(position)
            play()
        }
        this.position = position
    }

    fun updatePosition() {
        player?.let { position = it.currentPosition }
    }

    fun stop() {
        player?.run {
            removeListener(listener)
            release()
        }
        player = null
        url = null
        state = VoiceState.Idle
        position = 0
    }

    /**
     * Speech that takes the audio focus and pauses when the headphones are pulled out, decoded
     * with an extension such as FFmpeg where there is one, for formats the system cannot play.
     * Voices are short, so seeking reads the file up to the position instead of estimating where
     * it lies, and works in files without a seek table.
     */
    @OptIn(UnstableApi::class)
    private fun buildPlayer(context: Context): ExoPlayer {
        val app = context.applicationContext
        return ExoPlayer.Builder(app)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setRenderersFactory(DefaultRenderersFactory(app).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER))
            .setMediaSourceFactory(DefaultMediaSourceFactory(app, DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)))
            .build()
    }
}
