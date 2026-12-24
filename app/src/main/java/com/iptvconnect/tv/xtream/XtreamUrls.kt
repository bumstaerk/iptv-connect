package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Builds every address of the Xtream API. Throws if the server address makes no sense. */
class XtreamUrls(private val login: XtreamLogin) {

    private val base: HttpUrl = parseServer(login.server)
        ?: throw SourceException(Reason.InvalidAddress)

    fun account(): HttpUrl = api().build()

    fun categories(section: Section): HttpUrl = api(
        when (section) {
            Section.Live -> "get_live_categories"
            Section.Films -> "get_vod_categories"
            Section.Shows -> "get_series_categories"
        },
    ).build()

    /** Everything in the section when [categoryId] is null. */
    fun items(section: Section, categoryId: String?): HttpUrl = api(
        when (section) {
            Section.Live -> "get_live_streams"
            Section.Films -> "get_vod_streams"
            Section.Shows -> "get_series"
        },
    ).apply { if (categoryId != null) addQueryParameter("category_id", categoryId) }.build()

    fun film(id: String): HttpUrl = api("get_vod_info").addQueryParameter("vod_id", id).build()

    fun show(id: String): HttpUrl =
        api("get_series_info").addQueryParameter("series_id", id).build()

    fun programmes(channel: String): HttpUrl = api("get_short_epg")
        .addQueryParameter("stream_id", channel).addQueryParameter("limit", "4").build()

    /** What is on, on every channel, in one large file. */
    fun guide(): HttpUrl = script("xmltv.php").build()

    fun liveStream(id: String, extension: String) = stream("live", id, extension)

    fun filmStream(id: String, extension: String) = stream("movie", id, extension)

    fun episodeStream(id: String, extension: String) = stream("series", id, extension)

    private fun stream(folder: String, id: String, extension: String): HttpUrl = base.newBuilder()
        .addPathSegment(folder)
        .addPathSegment(login.username)
        .addPathSegment(login.password)
        .addPathSegment("$id.$extension")
        .build()

    private fun script(name: String): HttpUrl.Builder = base.newBuilder()
        .addPathSegment(name)
        .addQueryParameter("username", login.username)
        .addQueryParameter("password", login.password)

    private fun api(action: String? = null): HttpUrl.Builder = script("player_api.php")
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
