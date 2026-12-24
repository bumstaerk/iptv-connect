package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.ChannelSource
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class XtreamSource(login: XtreamLogin, private val http: OkHttpClient = defaultHttp) : ChannelSource {

    private val urls = XtreamUrls(login)

    /** Panels can take a while to put the whole guide together. */
    private val patient by lazy { http.newBuilder().readTimeout(2, TimeUnit.MINUTES).build() }

    /** The server's time zone. Few panels need it, so it is asked for once, when one does. */
    @Volatile private var zone: ZoneId? = null
    private var zoneAsked = false

    override suspend fun connect() = get(urls.account(), parse = XtreamParser::checkAccount)

    override val sections = listOf(Section.Live, Section.Films, Section.Shows)

    override suspend fun categories(section: Section): List<Category> {
        val listed = get(urls.categories(section), parse = XtreamParser::categories)
        return listed.filter { it.id != ALL } + everything(section)
    }

    override fun everything(section: Section) = Category(
        ALL,
        when (section) {
            Section.Live -> "All channels"
            Section.Films -> "All films"
            Section.Shows -> "All TV shows"
        },
    )

    override suspend fun items(section: Section, category: Category): List<Item> = get(
        urls.items(section, category.id.takeIf { it != ALL }),
        parse = when (section) {
            Section.Live -> XtreamParser::channels
            Section.Films -> XtreamParser::films
            Section.Shows -> XtreamParser::shows
        },
    )

    override suspend fun details(item: Item): Details = when (item.kind) {
        Kind.Film -> get(urls.film(item.id), parse = XtreamParser::details)
        Kind.Show -> get(urls.show(item.id), parse = XtreamParser::details)
        Kind.Channel, Kind.Episode -> Details()
    }

    override suspend fun streams(item: Item): List<Stream> {
        val format = item.format ?: "mp4"
        return when (item.kind) {
            // Raw MPEG-TS starts faster and is always offered; HLS is the fallback.
            Kind.Channel -> listOf(
                Stream(urls.liveStream(item.id, "ts").toString(), StreamType.MpegTs),
                Stream(urls.liveStream(item.id, "m3u8").toString(), StreamType.Hls),
            )
            Kind.Film ->
                listOf(Stream(urls.filmStream(item.id, format).toString(), StreamType.File))
            Kind.Episode ->
                listOf(Stream(urls.episodeStream(item.id, format).toString(), StreamType.File))
            Kind.Show -> emptyList()
        }
    }

    override suspend fun programmes(channel: Item): List<Programme> {
        val url = urls.programmes(channel.id)
        val answer = get(url) { XtreamParser.programmes(it, zone) }
        if (!answer.needsZone || zoneAsked) return answer.programmes
        zone = get(urls.account(), parse = XtreamParser::timeZone)
        zoneAsked = true
        return if (zone == null) answer.programmes
        else get(url) { XtreamParser.programmes(it, zone) }.programmes
    }

    override suspend fun guide(from: Long, until: Long, found: (String, Programme) -> Unit) =
        get(urls.guide(), patient) { ProgrammeParser.xmltv(it, from, until, found) }

    private suspend fun <T> get(
        url: HttpUrl, http: OkHttpClient = this.http, parse: (InputStream) -> T,
    ): T =
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) =
                    continuation.resumeWithException(e.toSourceException())

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!it.isSuccessful) throw statusException(it.code)
                            parse(it.body.byteStream())
                        }
                    }
                    result.fold(
                        onSuccess = { continuation.resumeWith(Result.success(it)) },
                        onFailure = {
                            continuation.resumeWithException(
                                when (it) {
                                    is SourceException -> it
                                    is IOException -> it.toSourceException()
                                    else -> SourceException(Reason.UnexpectedResponse)
                                },
                            )
                        },
                    )
                }
            })
        }

    private fun statusException(code: Int) = when (code) {
        401, 403 -> SourceException(Reason.LoginRejected, code)
        else -> SourceException(Reason.ServerError, code)
    }

    private fun IOException.toSourceException() = SourceException(
        when (this) {
            is UnknownHostException -> Reason.HostNotFound
            is SocketTimeoutException -> Reason.Timeout
            is SSLException -> Reason.InsecureConnection
            else -> Reason.Unreachable
        },
    )

    companion object {
        const val USER_AGENT = "IPTVConnect/0.1"

        private const val ALL = "all"

        private val defaultHttp by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}
