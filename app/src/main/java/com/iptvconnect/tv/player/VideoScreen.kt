package com.iptvconnect.tv.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.C
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.ui.OneLine
import com.iptvconnect.tv.ui.clock
import com.iptvconnect.tv.ui.userMessage
import kotlinx.coroutines.delay

private enum class Menu { Buttons, Audio, Subtitles }

/** How long the remote must rest before the player really jumps. */
private const val SETTLE_MILLIS = 400L

/**
 * Plays a film or an episode. OK pauses, Left and Right skip, Up or Down opens the menu with next
 * episode, audio and subtitles.
 */
@Composable
fun VideoScreen(
    item: Item,
    title: String?,
    startAt: Long,
    hasNext: Boolean,
    streams: suspend () -> List<Stream>,
    onProgress: (position: Long, duration: Long) -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val finish by rememberUpdatedState {
        if (hasNext) onNext() else onClose()
    }
    var video by remember { mutableStateOf<ChannelPlayer?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(startAt) }
    var duration by remember { mutableLongStateOf(0L) }
    var jumpTo by remember { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf<Menu?>(null) }
    var keyPresses by remember { mutableIntStateOf(0) }
    var showControls by remember { mutableStateOf(true) }
    val screenFocus = remember { FocusRequester() }
    val status = video?.status ?: PlayerStatus.Loading
    val failed = status is PlayerStatus.Failed
    val paused = video?.playWhenReady == false

    /** Reads the player, unless it has nothing loaded and would answer zero. */
    fun readPosition(from: ChannelPlayer) {
        val length = from.player.duration
        if (length == C.TIME_UNSET || length <= 0) return
        duration = length
        position = from.player.currentPosition
    }

    // As with live TV, leaving the app gives up the connection; coming back goes on from here.
    LifecycleStartEffect(Unit) {
        val created = ChannelPlayer(context, onEnded = {
            video?.let(::readPosition)
            position = duration
            onProgress(duration, duration)
            finish()
        })
        video = created
        onStopOrDispose {
            if (created.status == PlayerStatus.Playing) readPosition(created)
            // Leaving right after skipping still counts as having skipped.
            jumpTo?.let { position = it }
            jumpTo = null
            onProgress(position, duration)
            video = null
            created.release()
        }
    }

    LaunchedEffect(video, attempt) {
        val current = video ?: return@LaunchedEffect
        try {
            current.play(streams(), position)
        } catch (e: SourceException) {
            current.fail(e.userMessage())
        }
    }

    LaunchedEffect(video) {
        val current = video ?: return@LaunchedEffect
        var ticks = 0
        while (true) {
            delay(500)
            if (current.status != PlayerStatus.Playing) continue
            readPosition(current)
            // Now and then, in case the TV loses power.
            if (++ticks % 20 == 0) onProgress(position, duration)
        }
    }

    // Presses add up first, so a long jump is one new request to the provider and not twenty.
    LaunchedEffect(jumpTo) {
        val target = jumpTo ?: return@LaunchedEffect
        delay(SETTLE_MILLIS)
        video?.player?.seekTo(target)
        position = target
        jumpTo = null
    }

    fun skip(direction: Int, repeats: Int) {
        val player = video?.player ?: return
        if (failed || duration <= 0 || !player.isCurrentMediaItemSeekable) return
        val step = when {
            repeats < 5 -> 10_000L
            repeats < 20 -> 30_000L
            else -> 60_000L
        }
        jumpTo = ((jumpTo ?: position) + direction * step)
            .coerceIn(0, (duration - 5_000).coerceAtLeast(0))
    }

    fun togglePause() {
        val player = video?.player ?: return
        if (player.playWhenReady) player.pause() else player.play()
    }

    LaunchedEffect(keyPresses) {
        showControls = true
        delay(4_000)
        showControls = false
    }

    BackHandler(enabled = menu != null) { menu = null }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(screenFocus)
            .onPreviewKeyEvent {
                val down = it.type == KeyEventType.KeyDown
                if (down) keyPresses++
                val action: () -> Unit = when (it.key) {
                    Key.MediaPlayPause -> ::togglePause
                    Key.MediaPlay -> ({ video?.player?.play() })
                    Key.MediaPause -> ({ video?.player?.pause() })
                    Key.MediaNext -> ({ if (hasNext) onNext() })
                    Key.MediaFastForward -> ({ skip(1, it.nativeKeyEvent.repeatCount) })
                    Key.MediaRewind -> ({ skip(-1, it.nativeKeyEvent.repeatCount) })
                    else -> {
                        // With a menu or an error on screen, the rest is for its buttons.
                        if (menu != null || failed) return@onPreviewKeyEvent false
                        when (it.key) {
                            Key.DirectionRight -> ({ skip(1, it.nativeKeyEvent.repeatCount) })
                            Key.DirectionLeft -> ({ skip(-1, it.nativeKeyEvent.repeatCount) })
                            Key.DirectionUp, Key.DirectionDown -> ({ menu = Menu.Buttons })
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                // On release, or holding OK would flicker.
                                if (!down) togglePause()
                                return@onPreviewKeyEvent true
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                    }
                }
                if (down) action()
                true
            }
            .focusable(enabled = menu == null && !failed),
    ) {
        AndroidView(
            factory = ::createPlayerView,
            update = {
                it.player = video?.player
                it.keepScreenOn = !failed && !paused
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        val noSound = video?.tracks?.unplayable(C.TRACK_TYPE_AUDIO)
        if (status is PlayerStatus.Failed) {
            VideoFailure(
                item.name, status.message, { attempt++ }, onClose, Modifier.align(Alignment.Center),
            )
        } else {
            val visible = showControls || paused || menu != null || jumpTo != null ||
                status == PlayerStatus.Loading
            if (visible && noSound != null) {
                Text(
                    "No sound: this TV can't play this file's audio format ($noSound).",
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(40.dp)
                        .background(Color(0xE6101418), RoundedCornerShape(8.dp))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    color = Color.White,
                )
            }
            if (visible) {
                Controls(
                    title = listOfNotNull(title, item.name).joinToString("  ·  "),
                    state = when {
                        status == PlayerStatus.Loading -> "Loading…"
                        paused -> "Paused"
                        else -> null
                    },
                    position = jumpTo ?: position,
                    duration = duration,
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    if (menu != null) {
                        MenuButtons(
                            hasNext = hasNext,
                            hasAudio = video?.tracks?.choices(C.TRACK_TYPE_AUDIO).orEmpty().size > 1,
                            hasSubtitles =
                                video?.tracks?.choices(C.TRACK_TYPE_TEXT).orEmpty().isNotEmpty(),
                            onNext = onNext,
                            onRestart = {
                                jumpTo = 0
                                menu = null
                            },
                            onMenu = { menu = it },
                        )
                    }
                }
            }
            val type = when (menu) {
                Menu.Audio -> C.TRACK_TYPE_AUDIO
                Menu.Subtitles -> C.TRACK_TYPE_TEXT
                else -> null
            }
            if (type != null) {
                TrackList(video?.tracks?.choices(type).orEmpty(), Modifier.align(Alignment.TopEnd)) {
                    video?.player?.let(it.select)
                    menu = null
                }
            }
        }
    }

    LaunchedEffect(failed, menu == null) {
        if (!failed && menu == null) {
            withFrameNanos { }
            screenFocus.requestFocus()
        }
    }
}

@Composable
private fun Controls(
    title: String,
    state: String?,
    position: Long,
    duration: Long,
    modifier: Modifier,
    buttons: @Composable () -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Color(0xCC101418))
            .padding(horizontal = 56.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(Color(0xFF4A5662), RoundedCornerShape(3.dp)),
        ) {
            val done = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(done)
                    .background(Color(0xFF8FD3FF), RoundedCornerShape(3.dp)),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (duration > 0) Text("${clock(position)} / ${clock(duration)}", color = Color.White)
            if (state != null) Text(state, color = Color.White)
        }
        buttons()
    }
}

@Composable
private fun MenuButtons(
    hasNext: Boolean,
    hasAudio: Boolean,
    hasSubtitles: Boolean,
    onNext: () -> Unit,
    onRestart: () -> Unit,
    onMenu: (Menu) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    Row(Modifier.focusRequester(first), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (hasNext) OutlinedButton(onClick = onNext) { Text("Next episode") }
        if (hasAudio) OutlinedButton(onClick = { onMenu(Menu.Audio) }) { Text("Audio") }
        if (hasSubtitles) OutlinedButton(onClick = { onMenu(Menu.Subtitles) }) { Text("Subtitles") }
        OutlinedButton(onClick = onRestart) { Text("Start over") }
    }
}

@Composable
private fun TrackList(
    choices: List<TrackChoice>,
    modifier: Modifier,
    onChoice: (TrackChoice) -> Unit,
) {
    val current = remember { FocusRequester() }
    val selected = choices.indexOfFirst { it.selected }.coerceAtLeast(0)
    LaunchedEffect(Unit) { if (choices.isNotEmpty()) current.requestFocus() }
    LazyColumn(
        modifier
            .padding(40.dp)
            .width(360.dp)
            .height(300.dp)
            .background(Color(0xF0101418), RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        itemsIndexed(choices) { index, choice ->
            ListItem(
                selected = choice.selected,
                onClick = { onChoice(choice) },
                headlineContent = { OneLine(choice.label) },
                trailingContent = if (choice.selected) ({ Text("✓") }) else null,
                modifier = if (index == selected) Modifier.focusRequester(current) else Modifier,
            )
        }
    }
}

@Composable
private fun VideoFailure(
    name: String,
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
        Text(name, color = Color.White, style = MaterialTheme.typography.headlineSmall)
        Text(message, color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onRetry, Modifier.focusRequester(retry)) { Text("Try again") }
            OutlinedButton(onClick = onClose) { Text("Back") }
        }
    }
}
