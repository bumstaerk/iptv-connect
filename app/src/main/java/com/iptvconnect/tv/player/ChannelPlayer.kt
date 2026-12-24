package com.iptvconnect.tv.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import com.iptvconnect.tv.xtream.XtreamSource

sealed interface PlayerStatus {
    data object Loading : PlayerStatus
    data object Playing : PlayerStatus
    data class Failed(val message: String) : PlayerStatus
}

/** Plays one live channel at a time and says how it is going. Use from the main thread. */
@OptIn(UnstableApi::class)
class ChannelPlayer(
    private val context: Context,
    private val connections: StreamConnections = StreamConnections(),
) {
    val player: ExoPlayer

    var status by mutableStateOf<PlayerStatus>(PlayerStatus.Loading)
        private set

    private var streams = emptyList<Stream>()
    private var index = 0
    private var started = false
    private var firstError: PlaybackException? = null

    // Broadcast streams often lack the markers a tidy file has; accept them anyway.
    private val extractors = DefaultExtractorsFactory().setTsExtractorFlags(
        DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
            DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
    )

    init {
        // Media3 logs playback errors, and those can include the address with the login.
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
        val sound = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        player = ExoPlayer.Builder(context)
            .setAudioAttributes(sound, /* handleAudioFocus = */ true)
            .build()
        player.addListener(Events())
    }

    /** Ends the current channel and frees its connection before returning. */
    fun stop() {
        connections.close()
        player.stop()
        player.clearMediaItems()
        status = PlayerStatus.Loading
    }

    /** Plays the first of [streams] that works. */
    fun play(streams: List<Stream>) {
        stop()
        this.streams = streams
        index = 0
        started = false
        firstError = null
        if (streams.isEmpty()) fail("This channel has no address to play.") else start()
    }

    fun fail(message: String) {
        connections.close()
        status = PlayerStatus.Failed(message)
    }

    fun release() {
        connections.close()
        player.release()
    }

    private fun start() {
        val http = OkHttpDataSource.Factory(connections.open())
            .setUserAgent(XtreamSource.USER_AGENT)
        val media = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http), extractors)
            .setLoadErrorHandlingPolicy(GiveUpWhenRefused)
        player.setMediaSource(media.createMediaSource(streams[index].toMediaItem()))
        player.prepare()
        player.play()
    }

    private inner class Events : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> {
                    started = true
                    status = PlayerStatus.Playing
                }
                Player.STATE_BUFFERING -> status = PlayerStatus.Loading
                // Clearing the player also counts as "ended", with nothing in it.
                Player.STATE_ENDED ->
                    if (player.mediaItemCount > 0) fail("The provider ended the stream.")
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player.seekToDefaultPosition()
                player.prepare()
            } else if (!started && index < streams.lastIndex) {
                firstError = firstError ?: error
                index++
                start()
            } else {
                // If every address failed, the preferred one says most about why.
                fail((firstError?.takeIf { !started } ?: error).userMessage())
            }
        }
    }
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

private fun Stream.toMediaItem() = MediaItem.Builder()
    .setUri(url)
    .setMimeType(
        when (type) {
            StreamType.MpegTs -> MimeTypes.VIDEO_MP2T
            StreamType.Hls -> MimeTypes.APPLICATION_M3U8
        },
    )
    .build()
