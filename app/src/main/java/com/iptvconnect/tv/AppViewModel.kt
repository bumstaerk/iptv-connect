package com.iptvconnect.tv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvconnect.tv.data.ChannelCache
import com.iptvconnect.tv.data.Found
import com.iptvconnect.tv.data.GuideStore
import com.iptvconnect.tv.data.Library
import com.iptvconnect.tv.data.LoginStore
import com.iptvconnect.tv.data.OwnList
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.data.ProgressStore
import com.iptvconnect.tv.data.Saved
import com.iptvconnect.tv.data.SearchIndex
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.ChannelSource
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.Season
import com.iptvconnect.tv.source.Section
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.xtream.XtreamLogin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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

enum class Screen { Login, Browse, Search, Account, Details, Player }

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

/** Looking for something by name, in everything the provider has. */
data class Search(
    val query: String = "",
    /** The query that [found] answers; it is a moment behind while someone types. */
    val answered: String = "",
    val found: Map<Section, Found> = emptyMap(),
    /** The list being fetched, without which its section can't be searched. */
    val loading: Section? = null,
    val failed: Map<Section, SourceException> = emptyMap(),
    /** What was opened last from the results. */
    val item: Item? = null,
) {
    fun items(section: Section) = found[section]?.items.orEmpty()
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
    val search: Search = Search(),
    /** Whether films, shows and channels are opened from the search, and Back leads there. */
    val searching: Boolean = false,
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

    /** The channels the arrows go through while watching. */
    val channels: List<Item> get() = if (searching) search.items(Section.Live) else browse.list

    /** Up to two channels on each side of the one playing, going round at the ends. */
    fun nearby(): Nearby {
        val list = channels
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
    private val openGuide: () -> GuideStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val createSource: (XtreamLogin) -> ChannelSource,
) : ViewModel() {

    private var source: ChannelSource? = null
    private var cache: ChannelCache = openCache()
    private var guide: GuideStore = openGuide()
    private val index = SearchIndex()
    private var connectJob: Job? = null
    /** One request per list at a time; a new one replaces the old. */
    private val jobs = mutableMapOf<String, Job>()
    /** Lists saved before this are old, however recent. */
    private var refreshedAt = 0L

    /** What is on, by channel id, for the channels seen lately. */
    private val _programmes = MutableStateFlow(emptyMap<String, List<Programme>>())
    val programmes: StateFlow<Map<String, List<Programme>>> = _programmes.asStateFlow()
    private var channelsOnScreen = emptyList<Item>()
    /** When the provider was last asked about a single channel, by id. */
    private val askedAt = mutableMapOf<String, Long>()
    private var guideFailedAt = 0L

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
        guide.discard()
        guide = openGuide()
        guideFailedAt = 0
        askedAt.clear()
        channelsOnScreen = emptyList()
        _programmes.value = emptyMap()
        index.clear()
    }

    private fun forgetWatching() {
        progress.clear()
        library.clear()
    }

    // ---- Lists ----

    fun openSection(section: Section) {
        leaveSearch()
        _state.update { it.copy(section = section) }
        backToLists()
        loadCategories()
    }

    /** Fetches the open lists again now, and the others when they are opened. */
    fun refresh() {
        refreshedAt = System.currentTimeMillis()
        loadCategories(force = true)
        _state.value.browse.category?.let { loadItems(it, force = true) }
        index.clear()
        if (_state.value.searching) loadSearch()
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
        if (Special.ownList(category) != null) {
            showOwnLists()
            return updateGuide()
        }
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
                write = { keep(saved, section, real, it, everything = real == all) },
                pick = { if (category == Special.New) newest(it) else it },
            ) { list, refresh ->
                update(section) { it.copy(items = list, itemsRefresh = refresh) }
                if (list is Load.Ready) {
                    val size = list.value.size
                    update(section) { it.copy(counts = it.counts + (category.id to size)) }
                    if (section == Section.Films) adoptUnfinished(list.value)
                    if (section == Section.Live) nameGuides(list.value)
                }
            }
            updateGuide()
        }
    }

    /** Saves a list that was just fetched, and what it says about the size of the categories. */
    private fun keep(
        cache: ChannelCache, section: Section, category: Category, items: List<Item>,
        everything: Boolean,
    ) {
        cache.save(section, category, items)
        val counts = cache.counts(section) + (category.id to items.size) +
            if (everything) countByCategory(items) else emptyMap()
        cache.saveCounts(section, counts)
        update(section) { it.copy(counts = it.counts + counts) }
    }

    /** Favourites saved by version 0.4 don't know yet what the TV guide calls them. */
    private fun nameGuides(channels: List<Item>) {
        val names = channels.associate { it.id to it.guide }
        listOf(OwnList.Favourites, OwnList.Recent).forEach { list ->
            val before = library.items(Section.Live, list)
            val after = before.map { if (it.guide == null) it.copy(guide = names[it.id]) else it }
            if (after != before) library.set(Section.Live, list, after)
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

    // ---- What is on ----

    /** Looks up what is on for the channels that are on screen, in the guide on this TV. */
    fun showProgrammes(channels: List<Item>) {
        channelsOnScreen = channels
        replaceJob("programmes") { readGuide(channels) }
    }

    private suspend fun readGuide(channels: List<Item>) {
        val names = channels.filter { it.guide != null }.associate { it.id to it.guide!! }
        if (names.isEmpty()) return
        val now = System.currentTimeMillis()
        val store = guide
        val found = withContext(io) { store.programmes(names.values, now, now + AHEAD_MILLIS) }
        remember(names.mapNotNull { (id, name) -> found[name]?.let { id to it } }.toMap())
    }

    private fun remember(found: Map<String, List<Programme>>) {
        if (found.isEmpty()) return
        if (_programmes.value.size > MOST_PROGRAMMES) {
            _programmes.value = emptyMap()
            askedAt.clear()
        }
        _programmes.update { it + found }
    }

    /** Asks the provider about [channel] if the remote rests on it and the guide doesn't know. */
    fun lookUp(channel: Item) = replaceJob("focused channel") {
        val from = source ?: return@replaceJob
        delay(REST_MILLIS)
        readGuide(listOf(channel))
        val now = System.currentTimeMillis()
        val known = _programmes.value[channel.id].orEmpty().any { now in it.start until it.end }
        if (known || now - (askedAt[channel.id] ?: 0) < ASK_AGAIN_MILLIS) return@replaceJob
        val answer = try {
            from.programmes(channel)
        } catch (_: SourceException) {
            emptyList() // The rest of the app does fine without.
        }
        askedAt[channel.id] = now
        if (answer.any { it.end > now }) remember(mapOf(channel.id to answer))
    }

    /**
     * Fetches the guide twice a day, in the background. Never while something plays, because it
     * may be large and the provider may allow only one connection.
     */
    private fun updateGuide() {
        val from = source ?: return
        val state = _state.value
        if (state.section != Section.Live || state.screen == Screen.Player) return
        if (jobs[GUIDE]?.isActive == true) return
        val store = guide
        replaceJob(GUIDE) {
            val now = System.currentTimeMillis()
            val completed = withContext(io) { store.completedAt() }
            val fresh = now - completed in 0..GUIDE_MILLIS && completed >= refreshedAt
            val failed = now - guideFailedAt < ASK_AGAIN_MILLIS && guideFailedAt >= refreshedAt
            if (fresh || failed) return@replaceJob
            coroutineScope {
                // Shows what has come in so far.
                val showing = launch {
                    while (true) {
                        delay(SHOW_GUIDE_MILLIS)
                        readGuide(channelsOnScreen)
                    }
                }
                try {
                    val update = store.startUpdate()
                    from.guide(now, now + GUIDE_LENGTH_MILLIS, update::add)
                    withContext(io) { update.finish() }
                } catch (_: SourceException) {
                    guideFailedAt = now
                } finally {
                    showing.cancel()
                }
            }
            readGuide(channelsOnScreen)
        }
    }

    // ---- Search ----

    fun openSearch() {
        _state.update { it.copy(screen = Screen.Search, searching = true) }
        loadSearch()
    }

    /** Makes every section searchable: from the saved lists, or by fetching them one by one. */
    fun loadSearch() {
        val from = source ?: return
        val saved = cache
        searchState { it.copy(failed = emptyMap()) }
        replaceJob(SEARCH_LISTS) {
            try {
                for (section in from.sections) {
                    if (section in index) continue
                    val all = from.everything(section)
                    val list = withContext(io) { saved.items(section, all) }
                    if (list != null) makeSearchable(section, list.value)
                    val oldest = minOf(SEARCH_MILLIS, System.currentTimeMillis() - refreshedAt)
                    if (list != null && list.ageMillis in 0..oldest) continue
                    jobs[GUIDE]?.cancel()
                    searchState { it.copy(loading = section) }
                    try {
                        val fresh = from.items(section, all)
                        makeSearchable(section, fresh)
                        withContext(io) { keep(saved, section, all, fresh, everything = true) }
                    } catch (e: SourceException) {
                        if (list == null) searchState { it.copy(failed = it.failed + (section to e)) }
                    }
                }
            } finally {
                searchState { it.copy(loading = null) }
            }
        }
    }

    private suspend fun makeSearchable(section: Section, items: List<Item>) {
        withContext(io) { index.put(section, items) }
        answerSearch()
    }

    fun search(query: String) {
        searchState { it.copy(query = query) }
        replaceJob("search") {
            delay(TYPING_MILLIS)
            answerSearch()
        }
    }

    private suspend fun answerSearch() {
        val query = _state.value.search.query
        val sections = source?.sections.orEmpty()
        val found = withContext(io) {
            if (!canSearch(query)) emptyMap()
            else sections.filter { it in index }.associateWith { index.find(it, query) }
        }
        searchState { if (it.query == query) it.copy(answered = query, found = found) else it }
    }

    /** The names take up memory that is of better use elsewhere when nobody searches. */
    private fun leaveSearch() {
        if (!_state.value.searching) return
        jobs[SEARCH_LISTS]?.cancel()
        jobs["search"]?.cancel()
        index.clear()
        _state.update { it.copy(searching = false, search = Search()) }
    }

    /** Back from the search, to the lists it was opened from. */
    fun closeSearch() = openSection(_state.value.section)

    private fun searchState(change: (Search) -> Search) =
        _state.update { it.copy(search = change(it.search)) }

    // ---- Films and shows ----

    fun open(item: Item) {
        when (item.kind) {
            Kind.Channel, Kind.Episode -> play(item)
            Kind.Film, Kind.Show -> {
                jobs[SEARCH_LISTS]?.cancel()
                _state.update {
                    it.opening(item).copy(screen = Screen.Details, opened = item, episodes = Browse())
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
        // The provider may allow only one connection, and what plays needs it.
        listOf(GUIDE, SEARCH_LISTS, "focused channel").forEach { jobs[it]?.cancel() }
        val left = progress.get(item)?.takeIf { !fromStart && !it.watched }
        _state.update { state ->
            val playing = state.copy(
                screen = Screen.Player, playing = item, startAt = left?.position ?: 0,
            )
            if (item.kind == Kind.Episode) {
                playing.copy(episodes = state.episodes.copy(item = item))
            } else {
                playing.opening(item)
            }
        }
    }

    /** Moves through the open list by [step], going round at the ends. */
    fun switchChannel(step: Int) = _state.update { state ->
        val list = state.channels
        if (list.isEmpty()) return@update state
        val current = list.indexOfFirst { it.id == state.playing?.id }
        // A refresh can drop the channel being watched; start from the top then.
        val next = list[if (current < 0) 0 else (current + step).mod(list.size)]
        state.copy(playing = next).opening(next)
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
        if (_state.value.searching) {
            show(Screen.Search)
            if (jobs[SEARCH_LISTS]?.isActive != true) loadSearch()
        } else {
            show(Screen.Browse)
            if (_state.value.browse.items is Load.Ready) updateGuide()
        }
    }

    suspend fun streams(item: Item): List<Stream> = source?.streams(item).orEmpty()

    // ---- Helpers ----

    private fun show(screen: Screen) = _state.update { it.copy(screen = screen) }

    private fun browse(section: Section) = _state.value.lists[section] ?: Browse()

    private fun update(section: Section, change: (Browse) -> Browse) =
        _state.update { it.with(section, change) }

    private fun AppState.with(section: Section, change: (Browse) -> Browse) =
        copy(lists = lists + (section to change(lists[section] ?: Browse())))

    /** Remembers [item] as the one to go back to, in the list it was opened from. */
    private fun AppState.opening(item: Item) =
        if (searching) copy(search = search.copy(item = item))
        else with(section) { it.copy(item = item) }

    private fun replaceJob(name: String, block: suspend () -> Unit) {
        jobs[name]?.cancel()
        jobs[name] = viewModelScope.launch { block() }
    }

    companion object {
        /** One letter would find nearly everything; one digit can be a channel number. */
        fun canSearch(query: String) =
            query.trim().let { it.length >= 2 || it.firstOrNull()?.isDigit() == true }

        private const val GUIDE = "guide"
        private const val SEARCH_LISTS = "search lists"
        private const val HOUR = 60 * 60 * 1000L
        private const val SEARCH_MILLIS = 24 * HOUR
        private const val TYPING_MILLIS = 200L
        private const val GUIDE_MILLIS = 12 * HOUR
        /** Longer than until the next one is due, for when that fails. */
        private const val GUIDE_LENGTH_MILLIS = 24 * HOUR
        private const val SHOW_GUIDE_MILLIS = 5_000L
        private const val AHEAD_MILLIS = 8 * HOUR
        private const val MOST_PROGRAMMES = 500
        private const val REST_MILLIS = 500L
        private const val ASK_AGAIN_MILLIS = HOUR / 2

        private const val FRESH_MILLIS = 60 * 60 * 1000L
        private const val MIN_PROGRESS_MILLIS = 30_000L
        private const val NEW_ITEMS = 120
    }
}
