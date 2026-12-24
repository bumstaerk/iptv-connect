package com.iptvconnect.tv.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

/** What to tell the viewer. Never uses the exception's own text, which may contain the address. */
@OptIn(UnstableApi::class)
fun PlaybackException.userMessage(): String {
    val status = generateSequence<Throwable>(this) { it.cause }
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()?.responseCode
    return when {
        status == 401 || status == 403 ->
            "The provider refused to play this (HTTP $status). " +
                "The account may already be in use on another device."
        status == 404 -> "This isn't available right now (HTTP 404)."
        status != null -> "The provider reported a problem (HTTP $status)."
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Lost the connection to the provider."
        errorCode in 3000..3999 -> "The provider sent something that isn't playable video."
        errorCode in 4000..4999 -> "This TV can't play this video or audio format."
        else -> "Playback stopped (${errorCodeName})."
    }
}
