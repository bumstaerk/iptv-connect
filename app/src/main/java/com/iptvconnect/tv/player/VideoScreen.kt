package com.iptvconnect.tv.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.C
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.ui.BigButton
import com.iptvconnect.tv.ui.Condensed
import com.iptvconnect.tv.ui.Note
import com.iptvconnect.tv.ui.Palette
import com.iptvconnect.tv.ui.Pressable
import com.iptvconnect.tv.ui.ProgressBar
import com.iptvconnect.tv.ui.Words
import com.iptvconnect.tv.ui.clock
import com.iptvconnect.tv.ui.px
import com.iptvconnect.tv.ui.timeOfDay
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
    title: String,
    /** Which show, season and episode; null for a film. */
    place: String?,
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
            PlaybackFailure(
                title, status.message, "Back", { attempt++ }, onClose,
                Modifier.align(Alignment.Center),
            )
        } else {
            val visible = showControls || paused || menu != null || jumpTo != null ||
                status == PlayerStatus.Loading
            if (visible && noSound != null) {
                Note(
                    "No sound: this TV can't play this file's audio format ($noSound).",
                    Modifier.align(Alignment.TopCenter).padding(top = 54.px),
                )
            }
            if (visible) {
                val shown = jumpTo ?: position
                Controls(
                    title = title,
                    place = place,
                    state = when {
                        status == PlayerStatus.Loading -> "Loading…"
                        paused -> "Paused"
                        duration > 0 -> "Ends at " +
                            timeOfDay(context, System.currentTimeMillis() + duration - shown)
                        else -> null
                    },
                    position = shown,
                    duration = duration,
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    val tracks = video?.tracks
                    MenuButtons(
                        open = menu != null,
                        hasNext = hasNext,
                        audio = tracks?.choices(C.TRACK_TYPE_AUDIO).orEmpty()
                            .takeIf { it.size > 1 },
                        subtitles = tracks?.choices(C.TRACK_TYPE_TEXT).orEmpty()
                            .takeIf { it.isNotEmpty() },
                        onNext = onNext,
                        onRestart = {
                            jumpTo = 0
                            menu = null
                        },
                        onMenu = { menu = it },
                    )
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
    place: String?,
    state: String?,
    position: Long,
    duration: Long,
    modifier: Modifier,
    buttons: @Composable () -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Palette.Ground)
            .padding(start = 96.px, end = 96.px, top = 36.px, bottom = 54.px),
        verticalArrangement = Arrangement.spacedBy(26.px),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(48.px),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.px)) {
                if (place != null) Words(place, 30, color = Palette.Quiet)
                Words(title, 72, weight = 800, family = Condensed, lineHeight = 76f / 72)
            }
            if (state != null) Words(state, 30, color = Palette.Quiet)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(28.px),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Words(clock(position), 32, weight = 600)
            ProgressBar(
                if (duration > 0) position.toFloat() / duration else 0f, 14, Modifier.weight(1f),
            )
            if (duration > 0) Words(clock(duration), 32, weight = 600)
        }
        buttons()
    }
}

/** Always shown with the panel, but the remote only gets to them once the menu is [open]. */
@Composable
private fun MenuButtons(
    open: Boolean,
    hasNext: Boolean,
    audio: List<TrackChoice>?,
    subtitles: List<TrackChoice>?,
    onNext: () -> Unit,
    onRestart: () -> Unit,
    onMenu: (Menu) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(open) {
        if (open) {
            withFrameNanos { }
            first.requestFocus()
        }
    }
    val firstButton = Modifier.focusRequester(first)
    val now = { choices: List<TrackChoice> ->
        choices.firstOrNull { it.selected }?.let { ": ${it.short}" }.orEmpty()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
        if (hasNext) BigButton("Next episode", onNext, firstButton, open)
        audio?.let {
            BigButton(
                "Audio${now(it)}", { onMenu(Menu.Audio) },
                if (hasNext) Modifier else firstButton, open,
            )
        }
        subtitles?.let {
            BigButton(
                "Subtitles${now(it)}", { onMenu(Menu.Subtitles) },
                if (hasNext || audio != null) Modifier else firstButton, open,
            )
        }
        BigButton(
            "Start over", onRestart,
            if (hasNext || audio != null || subtitles != null) Modifier else firstButton, open,
        )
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
    val list = rememberLazyListState(selected)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (choices.isNotEmpty()) current.requestFocus()
    }
    LazyColumn(
        modifier
            .padding(top = 54.px, end = 96.px)
            .width(720.px)
            .heightIn(max = 560.px)
            .background(Palette.Ground, RoundedCornerShape(20.px))
            .padding(16.px),
        state = list,
        verticalArrangement = Arrangement.spacedBy(6.px),
    ) {
        itemsIndexed(choices) { index, choice ->
            Pressable(
                { onChoice(choice) },
                (if (index == selected) Modifier.focusRequester(current) else Modifier)
                    .fillMaxWidth()
                    .height(76.px),
                current = choice.selected,
            ) { focused ->
                Words(
                    choice.label, 32, Modifier.padding(horizontal = 24.px),
                    if (choice.selected) Palette.text(focused) else Palette.quiet(focused),
                    if (choice.selected) 700 else 500,
                )
            }
        }
    }
}
