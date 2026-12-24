package com.iptvconnect.tv.player

import android.content.Context
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.ui.ChannelLogo
import com.iptvconnect.tv.ui.userMessage
import kotlinx.coroutines.delay

/** How long the remote must rest before a channel is really opened while switching. */
private const val SETTLE_MILLIS = 400L

@Composable
fun PlayerScreen(
    channel: Channel,
    streams: suspend (Channel) -> List<Stream>,
    onSwitch: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var channelPlayer by remember { mutableStateOf<ChannelPlayer?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var opened by remember { mutableStateOf(channel.id) }
    var infoRequests by remember { mutableIntStateOf(0) }
    var showInfo by remember { mutableStateOf(true) }
    val screenFocus = remember { FocusRequester() }
    val status = channelPlayer?.status ?: PlayerStatus.Loading
    val failed = status is PlayerStatus.Failed

    // The player exists only while the app is on screen: leaving frees the decoder and the
    // provider's connection, and coming back starts the live channel afresh.
    LifecycleStartEffect(Unit) {
        val created = ChannelPlayer(context)
        channelPlayer = created
        onStopOrDispose {
            channelPlayer = null
            created.release()
        }
    }

    LaunchedEffect(channelPlayer, channel.id, attempt) {
        val current = channelPlayer ?: return@LaunchedEffect
        current.stop()
        // While someone runs through the channels, don't open each one on the way.
        if (opened != channel.id) delay(SETTLE_MILLIS)
        opened = channel.id
        try {
            current.play(streams(channel))
        } catch (e: SourceException) {
            current.fail(e.userMessage())
        }
    }

    LaunchedEffect(channel.id, infoRequests) {
        showInfo = true
        delay(4_000)
        showInfo = false
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(screenFocus)
            // Switching works on the error screen too, so this comes before its buttons.
            .onPreviewKeyEvent {
                val step = when (it.key) {
                    // The arrows move the way they do in the list; channel up means a higher number.
                    Key.DirectionDown, Key.ChannelUp -> 1
                    Key.DirectionUp, Key.ChannelDown -> -1
                    else -> return@onPreviewKeyEvent false
                }
                if (it.type == KeyEventType.KeyDown) onSwitch(step)
                true
            }
            .onKeyEvent {
                val ok = it.key == Key.DirectionCenter || it.key == Key.Enter ||
                    it.key == Key.NumPadEnter || it.key == Key.MediaPlay ||
                    it.key == Key.MediaPlayPause
                if (!ok || failed) return@onKeyEvent false
                if (it.type == KeyEventType.KeyUp) {
                    infoRequests++
                    // Another app can take the sound and pause us; OK picks up live again.
                    if (channelPlayer?.player?.playWhenReady == false) attempt++
                }
                true
            }
            .focusable(),
    ) {
        AndroidView(
            factory = ::createPlayerView,
            update = {
                it.player = channelPlayer?.player
                it.keepScreenOn = !failed
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        if (status is PlayerStatus.Failed) {
            Failure(
                channel, status.message, onRetry = { attempt++ }, onClose,
                Modifier.align(Alignment.Center),
            )
        } else if (showInfo || status == PlayerStatus.Loading) {
            Info(channel, status == PlayerStatus.Loading, Modifier.align(Alignment.BottomStart))
        }
    }

    LaunchedEffect(failed) { if (!failed) screenFocus.requestFocus() }
}

@Composable
private fun Info(channel: Channel, loading: Boolean, modifier: Modifier) {
    Row(
        modifier
            .padding(48.dp)
            .background(Color(0xCC101418), RoundedCornerShape(12.dp))
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (channel.number != null) {
            Text(
                channel.number.toString(),
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
            )
        }
        ChannelLogo(channel, width = 96.dp)
        Column {
            Text(channel.name, color = Color.White, style = MaterialTheme.typography.titleLarge)
            if (loading) Text("Loading…", color = Color.White)
        }
    }
}

@Composable
private fun Failure(
    channel: Channel,
    message: String,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val retry = remember { FocusRequester() }
    LaunchedEffect(Unit) { retry.requestFocus() }
    Column(
        modifier.padding(56.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(message, color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onRetry, Modifier.focusRequester(retry)) { Text("Try again") }
            OutlinedButton(onClick = onClose) { Text("Back to channels") }
        }
    }
}

@OptIn(UnstableApi::class)
private fun createPlayerView(context: Context) = PlayerView(context).apply {
    useController = false
    // The remote is handled by the screen around it.
    isFocusable = false
    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
}
