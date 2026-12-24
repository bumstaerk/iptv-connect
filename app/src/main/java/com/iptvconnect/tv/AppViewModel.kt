package com.iptvconnect.tv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvconnect.tv.data.ChannelCache
import com.iptvconnect.tv.data.LoginStore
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
) {
    val list: List<Item> get() = (items as? Load.Ready)?.value.orEmpty()
}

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
    /** Goes up when watch progress changes, so what shows it is drawn again. */
    val progressChanges: Int = 0,
) {
    val browse: Browse get() = lists[section] ?: Browse()
}

class AppViewModel(
    private val store: LoginStore,
    private val progress: ProgressStore,
    private val openCache: () -> ChannelCache,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val createSource: (XtreamLogin) -> ChannelSource,
) : ViewModel() {

    private var source: ChannelSource? = null
    private var cache: ChannelCache = openCache()
    private var connectJob: Job? = null
    /** One request per list at a time; a new one replaces the old. */
    private val jobs = mutableMapOf<String, Job>()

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
                forget()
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
        forget()
        source = null
        _state.value = AppState(Screen.Login, login = null)
    }

    /** True when there is a working list to go back to from the login screen. */
    fun canLeaveLogin() = source != null

    fun leaveLogin() {
        connectJob?.cancel()
        _state.update { it.copy(screen = Screen.Browse, connecting = false, loginError = null) }
    }

    /** Lists and watch progress belong to one login. */
    private fun forget() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        cache.discard()
        cache = openCache()
        progress.clear()
    }

    // ---- Lists ----

    fun openSection(section: Section) {
        _state.update { it.copy(section = section) }
        loadCategories()
    }

    fun refresh() {
        loadCategories(force = true)
        _state.value.browse.category?.let { loadItems(it, force = true) }
    }

    fun loadCategories(force: Boolean = false) {
        val from = source ?: return
        val saved = cache
        val section = _state.value.section
        replaceJob("$section") {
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
        val from = source ?: return
        val saved = cache
        val section = _state.value.section
        replaceJob("$section items") {
            load(
                force = force,
                shown = browse(section).items,
                read = { saved.items(section, category) },
                fetch = { from.items(section, category) },
                write = { saved.save(section, category, it) },
            ) { list, refresh ->
                update(section) { it.copy(items = list, itemsRefresh = refresh) }
            }
        }
    }

    /** Shows the saved list at once and replaces it when a fresh one arrives, if it is old. */
    private suspend fun <T> load(
        force: Boolean,
        shown: Load<List<T>>,
        read: () -> Saved<List<T>>?,
        fetch: suspend () -> List<T>,
        write: (List<T>) -> Unit,
        show: (Load<List<T>>, Refresh) -> Unit,
    ) {
        if (shown !is Load.Ready) show(Load.Loading, Refresh.None)
        val saved = withContext(io) { read() }
        val known = (shown as? Load.Ready) ?: saved?.let { Load.Ready(it.value) }
        if (known != null && !force && saved != null && saved.ageMillis in 0..FRESH_MILLIS) {
            return show(known, Refresh.None)
        }
        if (known != null) show(known, Refresh.Running)
        try {
            val fresh = fetch()
            show(Load.Ready(fresh), Refresh.None)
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
            progress.set(item, Progress(position, duration))
            _state.update { it.copy(progressChanges = it.progressChanges + 1) }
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

    /** The episode after the one playing, also across seasons. */
    fun nextEpisode(): Item? {
        val state = _state.value
        val seasons = (state.details as? Load.Ready)?.value?.seasons.orEmpty()
        val all = seasons.flatMap { it.episodes }
        val current = all.indexOfFirst { it.id == state.playing?.id }
        return if (state.playing?.kind == Kind.Episode && current >= 0) all.getOrNull(current + 1)
        else null
    }

    fun playNextEpisode() {
        val next = nextEpisode() ?: return stopPlaying()
        val seasons = (_state.value.details as Load.Ready).value.seasons
        openSeason(seasons.first { next in it.episodes }.category)
        play(next)
    }

    /** Back to the page the player was opened from. */
    fun stopPlaying() = show(
        if (_state.value.playing?.kind == Kind.Channel) Screen.Browse else Screen.Details,
    )

    fun backToLists() = show(Screen.Browse)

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
    }
}
