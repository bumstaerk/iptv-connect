package com.iptvconnect.tv.xtream

import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.ChannelSource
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

    override suspend fun categories(): List<Category> =
        get(urls.categories(), XtreamParser::categories).filter { it.id != ALL.id } + ALL

    override suspend fun channels(category: Category): List<Channel> =
        get(urls.channels(category.id.takeIf { it != ALL.id }), XtreamParser::channels)

    // Raw MPEG-TS starts faster and is always offered; HLS is the fallback.
    override suspend fun streams(channel: Channel): List<Stream> =
        listOf(StreamType.MpegTs, StreamType.Hls)
            .map { Stream(urls.live(channel.id, it).toString(), it) }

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

        private val ALL = Category("all", "All channels")

        private val defaultHttp by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}
