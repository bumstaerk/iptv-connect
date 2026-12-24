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
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import com.iptvconnect.tv.ui.userMessage
import com.iptvconnect.tv.xtream.XtreamSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface Status {
    data object Loading : Status
    data object Playing : Status
    data class Failed(val message: String) : Status
}

@Composable
fun PlayerScreen(channel: Channel, streams: suspend () -> List<Stream>, onClose: () -> Unit) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var status by remember { mutableStateOf<Status>(Status.Loading) }
    var showName by remember { mutableIntStateOf(1) }
    val screenFocus = remember { FocusRequester() }

    // The player exists only while the app is on screen: leaving frees the decoder and the
    // provider's connection, and coming back starts the live channel afresh.
    LifecycleStartEffect(channel.id, attempt) {
        val scope = CoroutineScope(Dispatchers.Main.immediate)
        status = Status.Loading
        val current = createPlayer(context)
        player = current
        scope.launch {
            try {
                current.playFirstWorking(streams()) { status = it }
            } catch (e: SourceException) {
                status = Status.Failed(e.userMessage())
            }
        }
        onStopOrDispose {
            scope.cancel()
            player = null
            current.release()
        }
    }

    LaunchedEffect(showName) {
        if (showName > 0) {
            delay(4_000)
            showName = 0
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(screenFocus)
            .onKeyEvent {
                val ok = it.key == Key.DirectionCenter || it.key == Key.Enter ||
                    it.key == Key.NumPadEnter || it.key == Key.MediaPlay ||
                    it.key == Key.MediaPlayPause
                if (!ok || status is Status.Failed) return@onKeyEvent false
                if (it.type == KeyEventType.KeyUp) {
                    showName++
                    // Another app can take the sound and pause us; OK picks up live again.
                    if (player?.playWhenReady == false) attempt++
                }
                true
            }
            .focusable(),
    ) {
        AndroidView(
            factory = ::createPlayerView,
            update = {
                it.player = player
                it.keepScreenOn = status !is Status.Failed
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        when (val now = status) {
            Status.Loading -> Label("Loading ${channel.name}…", Modifier.align(Alignment.Center))
            Status.Playing ->
                if (showName > 0) Label(channel.name, Modifier.align(Alignment.BottomStart))
            is Status.Failed -> Failure(
                channel.name, now.message, onRetry = { attempt++ }, onClose,
                Modifier.align(Alignment.Center),
            )
        }
    }

    val failed = status is Status.Failed
    LaunchedEffect(failed) { if (!failed) screenFocus.requestFocus() }
}

@Composable
private fun Label(text: String, modifier: Modifier) {
    Text(
        text,
        modifier
            .padding(48.dp)
            .background(Color(0xB3000000), RoundedCornerShape(8.dp))
            .padding(horizontal = 20.dp, vertical = 12.dp),
        color = Color.White,
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
private fun Failure(
    channelName: String,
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
        Text(channelName, color = Color.White, style = MaterialTheme.typography.headlineSmall)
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

@OptIn(UnstableApi::class)
private fun createPlayer(context: Context): ExoPlayer {
    // Media3 logs playback errors, and those can include the address with the login.
    Log.setLogLevel(Log.LOG_LEVEL_OFF)
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(XtreamSource.USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
    // Broadcast streams often lack the markers a tidy file has; accept them anyway.
    val extractors = DefaultExtractorsFactory().setTsExtractorFlags(
        DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
            DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
    )
    val media = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http), extractors)
        .setLoadErrorHandlingPolicy(GiveUpWhenRefused)
    val sound = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    return ExoPlayer.Builder(context, media)
        .setAudioAttributes(sound, /* handleAudioFocus = */ true)
        .build()
}

/** Asking again for a raw stream the provider has refused only delays the fallback. */
@OptIn(UnstableApi::class)
private object GiveUpWhenRefused : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val status = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)
            ?.responseCode
        // HLS parts and playlists have other types; there a single miss is often temporary.
        val rawStream = loadErrorInfo.mediaLoadData.dataType == C.DATA_TYPE_MEDIA &&
            loadErrorInfo.mediaLoadData.trackType == C.TRACK_TYPE_UNKNOWN
        return if (rawStream && status in 400..499) C.TIME_UNSET
        else super.getRetryDelayMsFor(loadErrorInfo)
    }
}

/** Plays the first of [streams] that works, moving on as long as nothing has been shown yet. */
private fun ExoPlayer.playFirstWorking(streams: List<Stream>, onStatus: (Status) -> Unit) {
    if (streams.isEmpty()) return onStatus(Status.Failed("This channel has no address to play."))
    var index = 0
    var started = false
    var firstError: PlaybackException? = null

    fun start() {
        setMediaItem(streams[index].toMediaItem())
        prepare()
        play()
    }

    addListener(object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> {
                    started = true
                    onStatus(Status.Playing)
                }
                Player.STATE_BUFFERING -> onStatus(Status.Loading)
                Player.STATE_ENDED -> onStatus(Status.Failed("The provider ended the stream."))
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                seekToDefaultPosition()
                prepare()
            } else if (!started && index < streams.lastIndex) {
                firstError = firstError ?: error
                index++
                start()
            } else {
                // If every address failed, the preferred one says most about why.
                onStatus(Status.Failed((firstError?.takeIf { !started } ?: error).userMessage()))
            }
        }
    })
    start()
}

private fun Stream.toMediaItem() = MediaItem.Builder()
    .setUri(url)
    .setMimeType(
        when (type) {
            StreamType.MpegTs -> MimeTypes.VIDEO_MP2T
            StreamType.Hls -> MimeTypes.APPLICATION_M3U8
        },
    )
    .build()
