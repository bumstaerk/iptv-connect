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
 * it, in seconds since 1970; [category] is the id of a category it is in. All but the id and name
 * can be missing.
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
)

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
