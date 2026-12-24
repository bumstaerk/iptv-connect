package com.iptvconnect.tv.source

/**
 * Where channels, films and shows come from. The UI and the player only know this interface, so
 * another kind of source (an M3U playlist, for example) can be added without touching them.
 *
 * Every suspending function throws [SourceException] when it fails.
 */
interface ChannelSource {
    /** What this source has to offer. A source without films or shows leaves them out. */
    val sections: List<Section>

    /** Checks that the source can be reached and accepts the login. */
    suspend fun connect()

    suspend fun categories(section: Section): List<Category>

    /** The category that holds everything in [section]; [categories] lists it too. */
    fun everything(section: Section): Category

    suspend fun items(section: Section, category: Category): List<Item>

    /** More about a film or show; for a show also its episodes. */
    suspend fun details(item: Item): Details

    /** What is on now and next on [channel], as far as the source knows. */
    suspend fun programmes(channel: Item): List<Programme> = emptyList()

    /**
     * Goes through what is on between [from] and [until] on every channel that has a guide,
     * handing over each programme with the [Item.guide] of its channel. Can take minutes.
     */
    suspend fun guide(from: Long, until: Long, found: (String, Programme) -> Unit) = Unit

    /** Addresses to try for a channel, film or episode, best first. */
    suspend fun streams(item: Item): List<Stream>
}

enum class Section { Live, Films, Shows }

enum class Kind { Channel, Film, Show, Episode }

/** Ids are unique within one list and mean something only to the source that made them. */
data class Category(val id: String, val name: String)

/**
 * Something in a list. [number] is a channel or episode number; [picture] is the web address of a
 * logo or poster; [format] is the file type of a film or episode; [added] is when the provider got
 * it, in seconds since 1970; [category] is the id of a category it is in; [guide] is what the TV
 * guide calls a channel. All but the id and name can be missing.
 */
data class Item(
    val id: String,
    val name: String,
    val number: Int? = null,
    val picture: String? = null,
    val kind: Kind = Kind.Channel,
    val format: String? = null,
    val year: String? = null,
    val minutes: Int? = null,
    val added: Long? = null,
    val category: String? = null,
    val guide: String? = null,
)

/** Something on TV, with its times in milliseconds since 1970. */
data class Programme(val title: String, val start: Long, val end: Long)

data class Details(
    val plot: String? = null,
    val year: String? = null,
    val minutes: Int? = null,
    val rating: String? = null,
    val genre: String? = null,
    val seasons: List<Season> = emptyList(),
    /** The web address of a wide picture. */
    val backdrop: String? = null,
)

data class Season(val number: Int, val episodes: List<Item>)

/** [File] is a film or episode: it has an end and can be wound back and forth. */
enum class StreamType { MpegTs, Hls, File }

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
