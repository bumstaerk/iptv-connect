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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.iptvconnect.tv.Nearby
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.ui.BigButton
import com.iptvconnect.tv.ui.BigNumber
import com.iptvconnect.tv.ui.ChannelLogo
import com.iptvconnect.tv.ui.Condensed
import com.iptvconnect.tv.ui.Palette
import com.iptvconnect.tv.ui.Title
import com.iptvconnect.tv.ui.Words
import com.iptvconnect.tv.ui.on
import com.iptvconnect.tv.ui.ProgrammeProgress
import com.iptvconnect.tv.ui.px
import com.iptvconnect.tv.ui.rememberNow
import com.iptvconnect.tv.ui.timeOfDay
import com.iptvconnect.tv.ui.userMessage
import kotlinx.coroutines.delay

/** How long the remote must rest before a channel is really opened while switching. */
private const val SETTLE_MILLIS = 400L

/** How long a channel must play to count as watched. */
private const val WATCHED_MILLIS = 5_000L

@Composable
fun PlayerScreen(
    channel: Item,
    nearby: Nearby,
    programmes: (Item) -> List<Programme>,
    onWatched: (Item) -> Unit,
    streams: suspend (Item) -> List<Stream>,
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

    LaunchedEffect(channel.id, status) {
        if (status != PlayerStatus.Playing) return@LaunchedEffect
        delay(WATCHED_MILLIS)
        onWatched(channel)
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
            Ladder(channel, nearby, programmes, status == PlayerStatus.Loading)
            Clock(Modifier.align(Alignment.TopEnd))
        }
    }

    LaunchedEffect(failed) { if (!failed) screenFocus.requestFocus() }
}

/** The channel being watched between the ones the arrows lead to, in the order of the list. */
@Composable
private fun Ladder(
    channel: Item, nearby: Nearby, programmes: (Item) -> List<Programme>, loading: Boolean,
) {
    val now = rememberNow()
    val current = programmes(channel).on(now)
    Column(
        Modifier
            .padding(start = 96.px, top = 168.px)
            .width(800.px)
            .clip(RoundedCornerShape(20.px))
            .background(Palette.Ground)
            .padding(vertical = 16.px),
    ) {
        nearby.above.forEach { Rung(it, programmes(it).on(now)) }
        Row(
            Modifier
                .fillMaxWidth()
                .background(Palette.Focus)
                .padding(start = 20.px, end = 40.px, top = 26.px, bottom = 26.px)
                .heightIn(min = 126.px),
            horizontalArrangement = Arrangement.spacedBy(24.px),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BigNumber(
                channel.number, 150, 3, Palette.OnFocus, Modifier.width(210.px),
                weight = 800, lineHeight = 126f / 150,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.px)) {
                if (current != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.px)) {
                        Words(
                            channel.name, 28, Modifier.weight(1f), Palette.OnFocus, weight = 600,
                        )
                        // Up here, so the rows below stay where they are when it goes.
                        if (loading) Words("Loading…", 26, color = Palette.OnFocus)
                    }
                }
                Words(
                    current?.title ?: channel.name, 48, color = Palette.OnFocus, weight = 700,
                    family = Condensed, lines = 2, lineHeight = 52f / 48,
                )
                if (current != null) {
                    Spacer(Modifier.height(6.px))
                    ProgrammeProgress(current, now, focused = true, height = 10, size = 26)
                }
                if (loading && current == null) Words("Loading…", 26, color = Palette.OnFocus)
            }
        }
        nearby.below.forEach { Rung(it, programmes(it).on(now)) }
    }
}

@Composable
private fun Rung(channel: Item, programme: Programme?) = Row(
    Modifier.height(100.px).padding(horizontal = 40.px),
    horizontalArrangement = Arrangement.spacedBy(24.px),
    verticalAlignment = Alignment.CenterVertically,
) {
    BigNumber(channel.number, 64, 6, Palette.Quiet, Modifier.width(190.px))
    ChannelLogo(channel)
    Column {
        Words(channel.name, 32, weight = 600)
        if (programme != null) Words(programme.title, 26, color = Palette.Quiet)
    }
}

/** The time of day, the way this TV is set to write it. */
@Composable
private fun Clock(modifier: Modifier) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    Words(
        timeOfDay(context, now), 44,
        modifier
            .padding(end = 96.px, top = 54.px)
            .background(Palette.Ground, RoundedCornerShape(12.px))
            .padding(horizontal = 22.px, vertical = 10.px),
        weight = 700, family = Condensed,
    )
}

@Composable
private fun Failure(
    channel: Item,
    message: String,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) = PlaybackFailure(
    listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
    message, "Back to channels", onRetry, onClose, modifier,
)

@Composable
internal fun PlaybackFailure(
    title: String,
    message: String,
    back: String,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val retry = remember { FocusRequester() }
    LaunchedEffect(Unit) { retry.requestFocus() }
    Column(
        modifier
            .width(1100.px)
            .background(Palette.Ground, RoundedCornerShape(20.px))
            .padding(56.px),
        verticalArrangement = Arrangement.spacedBy(28.px),
    ) {
        Title(title, 72, 48, 2)
        Words(message, 32, lines = 5)
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            BigButton("Try again", onRetry, Modifier.focusRequester(retry))
            BigButton(back, onClose)
        }
    }
}

@OptIn(UnstableApi::class)
internal fun createPlayerView(context: Context) = PlayerView(context).apply {
    useController = false
    // The remote is handled by the screen around it.
    isFocusable = false
    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
}
