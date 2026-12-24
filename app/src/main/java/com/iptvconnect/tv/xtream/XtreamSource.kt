package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.ChannelSource
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.SourceException.Reason
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.source.StreamType
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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

    override suspend fun connect() = get(urls.account(), XtreamParser::checkAccount)

    override val sections = listOf(Section.Live, Section.Films, Section.Shows)

    override suspend fun categories(section: Section): List<Category> {
        val listed = get(urls.categories(section), XtreamParser::categories)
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
        when (section) {
            Section.Live -> XtreamParser::channels
            Section.Films -> XtreamParser::films
            Section.Shows -> XtreamParser::shows
        },
    )

    override suspend fun details(item: Item): Details = when (item.kind) {
        Kind.Film -> get(urls.film(item.id), XtreamParser::details)
        Kind.Show -> get(urls.show(item.id), XtreamParser::details)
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

    private suspend fun <T> get(url: HttpUrl, parse: (InputStream) -> T): T =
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
