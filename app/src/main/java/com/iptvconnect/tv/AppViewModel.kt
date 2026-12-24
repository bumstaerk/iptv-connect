package com.iptvconnect.tv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvconnect.tv.data.ChannelCache
import com.iptvconnect.tv.data.Library
import com.iptvconnect.tv.data.LoginStore
import com.iptvconnect.tv.data.OwnList
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.data.ProgressStore
import com.iptvconnect.tv.data.Saved
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.ChannelSource
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Season
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.xtream.XtreamLogin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val error: SourceException) : Load<Nothing>
}

/** Whether the lists on screen are being replaced by fresh ones. */
sealed interface Refresh {
    data object None : Refresh
    data object Running : Refresh
    /** The saved list stays on screen. */
    data class Failed(val error: SourceException) : Refresh
}

enum class Screen { Login, Browse, Account, Details, Player }

/** Categories and what is in the open one. Seasons and episodes have the same shape. */
data class Browse(
    val categories: Load<List<Category>> = Load.Idle,
    val categoriesRefresh: Refresh = Refresh.None,
    val category: Category? = null,
    val items: Load<List<Item>> = Load.Idle,
    val itemsRefresh: Refresh = Refresh.None,
    /** The item opened last. */
    val item: Item? = null,
    /** How much is in each category, by id, where that is known. */
    val counts: Map<String, Int> = emptyMap(),
) {
    val list: List<Item> get() = (items as? Load.Ready)?.value.orEmpty()
}

/** Categories the app adds itself, above the provider's. */
object Special {
    val Favourites = Category("app:favourites", "Favourites")
    val Recent = Category("app:recent", "Recent")
    val Continue = Category("app:continue", "Continue")
    val New = Category("app:new", "New")

    fun of(section: Section) = when (section) {
        Section.Live -> listOf(Favourites, Recent)
        Section.Films, Section.Shows -> listOf(Continue, Favourites, New)
    }

    /** The viewer's own list behind a category; null for [New] and the provider's. */
    fun ownList(category: Category?) = when (category) {
        Favourites -> OwnList.Favourites
        Recent -> OwnList.Recent
        Continue -> OwnList.Continue
        else -> null
    }
}

/** The channels the arrows lead to, in the order of the list. */
data class Nearby(val above: List<Item> = emptyList(), val below: List<Item> = emptyList())

data class AppState(
    val screen: Screen,
    val login: XtreamLogin?,
    val connecting: Boolean = false,
    val loginError: SourceException? = null,
    val sections: List<Section> = emptyList(),
    val section: Section = Section.Live,
    val lists: Map<Section, Browse> = emptyMap(),
    /** The film or show whose page is open. */
    val opened: Item? = null,
    val details: Load<Details> = Load.Idle,
    val episodes: Browse = Browse(),
    val playing: Item? = null,
    /** Where to start [playing], for a film or episode. */
    val startAt: Long = 0,
    /** Goes up with watch progress and favourites, so what shows them is drawn again. */
    val changes: Int = 0,
) {
    val browse: Browse get() = lists[section] ?: Browse()

    /** Up to two channels on each side of the one playing, going round at the ends. */
    fun nearby(): Nearby {
        val list = browse.list
        val current = list.indexOfFirst { it.id == playing?.id }
        if (current < 0) return Nearby()
        // In a very short list, don't show the same channel on both sides.
        val below = (list.size / 2).coerceAtMost(2)
        val above = (list.size - 1 - below).coerceIn(0, 2)
        return Nearby(
            (-above..-1).map { list[(current + it).mod(list.size)] },
            (1..below).map { list[(current + it).mod(list.size)] },
        )
    }
}

class AppViewModel(
    private val store: LoginStore,
    private val progress: ProgressStore,
    private val library: Library,
    private val openCache: () -> ChannelCache,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val createSource: (XtreamLogin) -> ChannelSource,
) : ViewModel() {

    private var source: ChannelSource? = null
    private var cache: ChannelCache = openCache()
    private var connectJob: Job? = null
    /** One request per list at a time; a new one replaces the old. */
    private val jobs = mutableMapOf<String, Job>()
    /** Lists saved before this are old, however recent. */
    private var refreshedAt = 0L

    private val _state: MutableStateFlow<AppState>
    val state: StateFlow<AppState>

    init {
        val saved = store.load()
        source = saved?.let { login ->
            try {
                createSource(login)
            } catch (_: SourceException) {
                null
            }
        }
        _state = MutableStateFlow(
            AppState(
                screen = if (source == null) Screen.Login else Screen.Browse,
                login = saved,
                sections = source?.sections.orEmpty(),
            ),
        )
        state = _state.asStateFlow()
        if (source != null) loadCategories()
    }

    // ---- Login ----

    fun connect(login: XtreamLogin) {
        if (_state.value.connecting) return
        _state.update { it.copy(connecting = true, loginError = null) }
        connectJob = viewModelScope.launch {
            try {
                val candidate = createSource(login)
                candidate.connect()
                val before = store.load()
                forgetLists()
                // A new password doesn't make it someone else's account.
                if (before?.server != login.server || before.username != login.username) {
                    forgetWatching()
                }
                store.save(login)
                source = candidate
                _state.value = AppState(Screen.Browse, login, sections = candidate.sections)
                loadCategories()
            } catch (e: SourceException) {
                _state.update { it.copy(connecting = false, loginError = e) }
            }
        }
    }

    fun openAccount() = show(Screen.Account)

    fun changeLogin() = _state.update { it.copy(screen = Screen.Login, loginError = null) }

    fun logOut() {
        connectJob?.cancel()
        store.clear()
        forgetLists()
        forgetWatching()
        source = null
        _state.value = AppState(Screen.Login, login = null)
    }

    /** True when there is a working list to go back to from the login screen. */
    fun canLeaveLogin() = source != null

    fun leaveLogin() {
        connectJob?.cancel()
        _state.update { it.copy(connecting = false, loginError = null) }
        backToLists()
    }

    /** Lists, watch progress and favourites belong to one account. */
    private fun forgetLists() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        cache.discard()
        cache = openCache()
    }

    private fun forgetWatching() {
        progress.clear()
        library.clear()
    }

    // ---- Lists ----

    fun openSection(section: Section) {
        _state.update { it.copy(section = section) }
        backToLists()
        loadCategories()
    }

    /** Fetches the open lists again now, and the others when they are opened. */
    fun refresh() {
        refreshedAt = System.currentTimeMillis()
        loadCategories(force = true)
        _state.value.browse.category?.let { loadItems(it, force = true) }
    }

    fun loadCategories(force: Boolean = false) {
        val from = source ?: return
        val saved = cache
        val section = _state.value.section
        showOwnLists()
        replaceJob("$section") {
            val counts = withContext(io) { saved.counts(section) }
            update(section) { it.copy(counts = counts + it.counts) }
            load(
                force = force,
                shown = browse(section).categories,
                read = { saved.categories(section) },
                fetch = { from.categories(section) },
                write = { saved.save(section, it) },
            ) { list, refresh ->
                update(section) { it.copy(categories = list, categoriesRefresh = refresh) }
            }
        }
    }

    fun openCategory(category: Category) {
        val section = _state.value.section
        if (category.id != browse(section).category?.id) {
            update(section) { it.copy(category = category, items = Load.Loading, item = null) }
        }
        loadItems(category)
    }

    private fun loadItems(category: Category, force: Boolean = false) {
        if (Special.ownList(category) != null) return showOwnLists()
        val from = source ?: return
        val saved = cache
        val section = _state.value.section
        // What is new has to be picked from everything there is.
        val all = from.everything(section)
        val real = if (category == Special.New) all else category
        replaceJob("$section items") {
            load(
                force = force,
                shown = browse(section).items,
                read = { saved.items(section, real) },
                fetch = { from.items(section, real) },
                write = { list ->
                    saved.save(section, real, list)
                    val counts = saved.counts(section) + (real.id to list.size) +
                        if (real == all) countByCategory(list) else emptyMap()
                    saved.saveCounts(section, counts)
                    update(section) { it.copy(counts = it.counts + counts) }
                },
                pick = { if (category == Special.New) newest(it) else it },
            ) { list, refresh ->
                update(section) { it.copy(items = list, itemsRefresh = refresh) }
                if (list is Load.Ready) {
                    val size = list.value.size
                    update(section) { it.copy(counts = it.counts + (category.id to size)) }
                    if (section == Section.Films) adoptUnfinished(list.value)
                }
            }
        }
    }

    private fun countByCategory(items: List<Item>): Map<String, Int> =
        items.mapNotNull { it.category }.groupingBy { it }.eachCount()

    private fun newest(items: List<Item>) =
        items.filter { it.added != null }.sortedByDescending { it.added }.take(NEW_ITEMS)

    // ---- The viewer's own lists ----

    fun isFavourite(item: Item) = library.contains(item.section, OwnList.Favourites, item)

    fun toggleFavourite(item: Item) {
        val section = item.section
        if (isFavourite(item)) {
            // In the list of favourites the row goes away, so its neighbour gets the focus.
            val list = browse(section).list
            val index = list.indexOfFirst { it.id == item.id }
            if (browse(section).category == Special.Favourites && index >= 0) {
                val neighbour = list.getOrNull(index + 1) ?: list.getOrNull(index - 1)
                update(section) { it.copy(item = neighbour) }
            }
            library.remove(section, OwnList.Favourites, item)
        } else {
            library.add(section, OwnList.Favourites, item)
        }
        changed()
        showOwnLists()
    }

    /** A channel counts as watched after a while, not when someone passes it. */
    fun watched(channel: Item) = library.add(Section.Live, OwnList.Recent, channel)

    /** Version 0.3 remembered how far a film was watched, but not which film it was. */
    private fun adoptUnfinished(films: List<Item>) {
        val listed = library.items(Section.Films, OwnList.Continue)
        val missing = progress.unfinishedFilms() - listed.map { it.id }.toSet()
        if (missing.isEmpty()) return
        val found = films.filter { it.id in missing }
        if (found.isEmpty()) return
        library.set(Section.Films, OwnList.Continue, listed + found)
        showOwnLists()
    }

    /** Brings the viewer's own lists of the open section up to date. */
    private fun showOwnLists() {
        val section = _state.value.section
        val lists = Special.of(section).mapNotNull { category ->
            Special.ownList(category)?.let { category.id to library.items(section, it) }
        }.toMap()
        update(section) { browse ->
            val open = lists[browse.category?.id]
            browse.copy(
                counts = browse.counts + lists.mapValues { it.value.size },
                items = if (open != null) Load.Ready(open) else browse.items,
                itemsRefresh = if (open != null) Refresh.None else browse.itemsRefresh,
            )
        }
    }

    private val Item.section
        get() = when (kind) {
            Kind.Channel -> Section.Live
            Kind.Film -> Section.Films
            Kind.Show, Kind.Episode -> Section.Shows
        }

    private fun changed() = _state.update { it.copy(changes = it.changes + 1) }

    /** Shows the saved list at once and replaces it when a fresh one arrives, if it is old. */
    private suspend fun <T> load(
        force: Boolean,
        shown: Load<List<T>>,
        read: () -> Saved<List<T>>?,
        fetch: suspend () -> List<T>,
        write: (List<T>) -> Unit,
        pick: (List<T>) -> List<T> = { it },
        show: (Load<List<T>>, Refresh) -> Unit,
    ) {
        if (shown !is Load.Ready) show(Load.Loading, Refresh.None)
        val saved = withContext(io) { read() }
        val known = (shown as? Load.Ready)
            ?: saved?.let { Load.Ready(withContext(io) { pick(it.value) }) }
        val oldest = minOf(FRESH_MILLIS, System.currentTimeMillis() - refreshedAt)
        if (known != null && !force && saved != null && saved.ageMillis in 0..oldest) {
            return show(known, Refresh.None)
        }
        if (known != null) show(known, Refresh.Running)
        try {
            val fresh = fetch()
            show(Load.Ready(withContext(io) { pick(fresh) }), Refresh.None)
            withContext(io) { write(fresh) }
        } catch (e: SourceException) {
            if (known != null) show(known, Refresh.Failed(e)) else show(Load.Failed(e), Refresh.None)
        }
    }

    // ---- Films and shows ----

    fun open(item: Item) {
        when (item.kind) {
            Kind.Channel, Kind.Episode -> play(item)
            Kind.Film, Kind.Show -> {
                update(_state.value.section) { it.copy(item = item) }
                _state.update {
                    it.copy(screen = Screen.Details, opened = item, episodes = Browse())
                }
                loadDetails()
            }
        }
    }

    fun loadDetails() {
        val from = source ?: return
        val item = _state.value.opened ?: return
        _state.update { it.copy(details = Load.Loading) }
        replaceJob("details") {
            try {
                val details = from.details(item)
                _state.update {
                    it.copy(details = Load.Ready(details), episodes = whereLeftOff(details.seasons))
                }
                val started = _state.value.episodes.item?.let { progress.get(it)?.watched != true }
                if (started == true && !library.contains(Section.Shows, OwnList.Continue, item)) {
                    library.add(Section.Shows, OwnList.Continue, item)
                }
            } catch (e: SourceException) {
                _state.update { it.copy(details = Load.Failed(e)) }
            }
        }
    }

    fun openSeason(category: Category) = _state.update { state ->
        val seasons = (state.details as? Load.Ready)?.value?.seasons.orEmpty()
        val season = seasons.firstOrNull { it.category == category } ?: return@update state
        if (category == state.episodes.category) return@update state
        state.copy(
            episodes = state.episodes.copy(
                category = category, items = Load.Ready(season.episodes), item = null,
            ),
        )
    }

    /** Opens the season with the episode to watch next, or the first season of a new show. */
    private fun whereLeftOff(seasons: List<Season>): Browse {
        val all = seasons.flatMap { season -> season.episodes.map { season to it } }
        val last = all.indexOfLast { (_, episode) -> progress.get(episode) != null }
        val next = all.getOrNull(last)?.let { found ->
            if (progress.get(found.second)?.watched == true) all.getOrNull(last + 1) ?: found
            else found
        }
        val season = next?.first ?: seasons.firstOrNull()
        return Browse(
            categories = Load.Ready(seasons.map { it.category }),
            category = season?.category,
            items = Load.Ready(season?.episodes.orEmpty()),
            item = next?.second,
        )
    }

    private val Season.category
        get() = Category("$number", if (number == 0) "Specials" else "Season $number")

    fun progress(item: Item): Progress? = progress.get(item)

    fun saveProgress(item: Item, position: Long, duration: Long) {
        // Looking in for a moment doesn't count, and must not replace the real position.
        if (duration > 0 && position >= MIN_PROGRESS_MILLIS) {
            val reached = Progress(position, duration)
            progress.set(item, reached)
            keepForLater(item, finished = reached.watched)
            changed()
        }
    }

    /** A show goes on after an episode, until the last one. */
    private fun keepForLater(item: Item, finished: Boolean) {
        val section = item.section
        val entry = if (item.kind == Kind.Episode) _state.value.opened ?: return else item
        if (finished && (item.kind == Kind.Film || nextEpisode(item) == null)) {
            library.remove(section, OwnList.Continue, entry)
        } else {
            library.add(section, OwnList.Continue, entry)
        }
    }

    // ---- Playing ----

    /** Films and episodes go on where they were left, unless [fromStart]. */
    fun play(item: Item, fromStart: Boolean = false) {
        val left = progress.get(item)?.takeIf { !fromStart && !it.watched }
        _state.update { state ->
            val playing = state.copy(
                screen = Screen.Player, playing = item, startAt = left?.position ?: 0,
            )
            if (item.kind == Kind.Episode) {
                playing.copy(episodes = state.episodes.copy(item = item))
            } else {
                playing.with(state.section) { it.copy(item = item) }
            }
        }
    }

    /** Moves through the open list by [step], going round at the ends. */
    fun switchChannel(step: Int) = _state.update { state ->
        val list = state.browse.list
        if (list.isEmpty()) return@update state
        val current = list.indexOfFirst { it.id == state.playing?.id }
        // A refresh can drop the channel being watched; start from the top then.
        val next = list[if (current < 0) 0 else (current + step).mod(list.size)]
        state.copy(playing = next).with(state.section) { it.copy(item = next) }
    }

    /** The episode after [item], also across seasons. */
    fun nextEpisode(item: Item? = _state.value.playing): Item? {
        val state = _state.value
        val seasons = (state.details as? Load.Ready)?.value?.seasons.orEmpty()
        val all = seasons.flatMap { it.episodes }
        val current = all.indexOfFirst { it.id == item?.id }
        return if (item?.kind == Kind.Episode && current >= 0) all.getOrNull(current + 1) else null
    }

    fun playNextEpisode() {
        val next = nextEpisode() ?: return stopPlaying()
        val seasons = (_state.value.details as Load.Ready).value.seasons
        openSeason(seasons.first { next in it.episodes }.category)
        play(next)
    }

    /** Back to the page the player was opened from. */
    fun stopPlaying() {
        if (_state.value.playing?.kind == Kind.Channel) backToLists() else show(Screen.Details)
    }

    fun backToLists() {
        // Only now, so the list doesn't change order while someone moves through it.
        showOwnLists()
        show(Screen.Browse)
    }

    suspend fun streams(item: Item): List<Stream> = source?.streams(item).orEmpty()

    // ---- Helpers ----

    private fun show(screen: Screen) = _state.update { it.copy(screen = screen) }

    private fun browse(section: Section) = _state.value.lists[section] ?: Browse()

    private fun update(section: Section, change: (Browse) -> Browse) =
        _state.update { it.with(section, change) }

    private fun AppState.with(section: Section, change: (Browse) -> Browse) =
        copy(lists = lists + (section to change(lists[section] ?: Browse())))

    private fun replaceJob(name: String, block: suspend () -> Unit) {
        jobs[name]?.cancel()
        jobs[name] = viewModelScope.launch { block() }
    }

    private companion object {
        const val FRESH_MILLIS = 60 * 60 * 1000L
        const val MIN_PROGRESS_MILLIS = 30_000L
        const val NEW_ITEMS = 120
    }
}
