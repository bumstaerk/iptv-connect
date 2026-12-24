package com.iptvconnect.tv.source

/**
 * Where channels come from. The UI and the player only know this interface, so another kind of
 * source (an M3U playlist, for example) can be added without touching them.
 *
 * Every function throws [SourceException] when it fails.
 */
interface ChannelSource {
    /** Checks that the source can be reached and accepts the login. */
    suspend fun connect()

    suspend fun categories(): List<Category>

    suspend fun channels(category: Category): List<Channel>

    /** Addresses to try for [channel], best first. */
    suspend fun streams(channel: Channel): List<Stream>
}

/** Ids are unique within one list and mean something only to the source that made them. */
data class Category(val id: String, val name: String)

/** [number] and [logo], a web address, are missing when the source doesn't give a usable one. */
data class Channel(
    val id: String,
    val name: String,
    val number: Int? = null,
    val logo: String? = null,
)

enum class StreamType { MpegTs, Hls }

/** The address usually contains the login, so [toString] leaves it out. */
class Stream(val url: String, val type: StreamType) {
    override fun toString() = "Stream($type)"
}

/** Carries a reason only: messages of underlying errors can contain addresses with the login. */
class SourceException(val reason: Reason, val httpStatus: Int? = null) :
    Exception(if (httpStatus == null) reason.name else "$reason (HTTP $httpStatus)") {

    enum class Reason {
        InvalidAddress,
        LoginRejected,
        AccountInactive,
        HostNotFound,
        Timeout,
        Unreachable,
        InsecureConnection,
        ServerError,
        UnexpectedResponse,
    }
}
