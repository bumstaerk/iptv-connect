package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import com.iptvconnect.tv.source.StreamType
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Builds every address of the Xtream API. Throws if the server address makes no sense. */
class XtreamUrls(private val login: XtreamLogin) {

    private val base: HttpUrl = parseServer(login.server)
        ?: throw SourceException(Reason.InvalidAddress)

    fun account(): HttpUrl = api().build()

    fun categories(): HttpUrl = api("get_live_categories").build()

    /** All channels when [categoryId] is null. */
    fun channels(categoryId: String?): HttpUrl = api("get_live_streams")
        .apply { if (categoryId != null) addQueryParameter("category_id", categoryId) }
        .build()

    fun live(streamId: String, type: StreamType): HttpUrl {
        val extension = when (type) {
            StreamType.MpegTs -> "ts"
            StreamType.Hls -> "m3u8"
        }
        return base.newBuilder()
            .addPathSegment("live")
            .addPathSegment(login.username)
            .addPathSegment(login.password)
            .addPathSegment("$streamId.$extension")
            .build()
    }

    private fun api(action: String? = null): HttpUrl.Builder = base.newBuilder()
        .addPathSegment("player_api.php")
        .addQueryParameter("username", login.username)
        .addQueryParameter("password", login.password)
        .apply { if (action != null) addQueryParameter("action", action) }

    companion object {
        private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
        private val SCRIPTS = setOf("player_api.php", "get.php", "xmltv.php", "panel_api.php")

        /**
         * Accepts what people actually type or copy: no scheme, trailing slashes, or a whole
         * player_api.php / get.php link. Keeps only scheme, host, port and any folder.
         */
        fun parseServer(input: String): HttpUrl? {
            val text = input.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() }) return null
            val url = (if (SCHEME.containsMatchIn(text)) text else "http://$text")
                .toHttpUrlOrNull() ?: return null
            val folders = url.pathSegments.filter { it.isNotEmpty() && it.lowercase() !in SCRIPTS }
            return HttpUrl.Builder()
                .scheme(url.scheme)
                .host(url.host)
                .port(url.port)
                .apply { folders.forEach { addPathSegment(it) } }
                .build()
        }
    }
}
