package com.iptvconnect.tv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvconnect.tv.data.ChannelCache
import com.iptvconnect.tv.data.LoginStore
import com.iptvconnect.tv.data.Saved
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.ChannelSource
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

enum class Screen { Login, Browse, Account, Player }

data class AppState(
    val screen: Screen,
    val login: XtreamLogin?,
    val connecting: Boolean = false,
    val loginError: SourceException? = null,
    val categories: Load<List<Category>> = Load.Idle,
    val categoriesRefresh: Refresh = Refresh.None,
    val category: Category? = null,
    val channels: Load<List<Channel>> = Load.Idle,
    val channelsRefresh: Refresh = Refresh.None,
    /** The channel playing now, or the last one played. */
    val channel: Channel? = null,
)

class AppViewModel(
    private val store: LoginStore,
    private val openCache: () -> ChannelCache,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val createSource: (XtreamLogin) -> ChannelSource,
) : ViewModel() {

    private var source: ChannelSource? = null
    private var cache: ChannelCache = openCache()
    private var connectJob: Job? = null
    private var categoriesJob: Job? = null
    private var channelsJob: Job? = null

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
            AppState(if (source == null) Screen.Login else Screen.Browse, saved),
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
                forgetLists()
                store.save(login)
                source = candidate
                _state.value = AppState(Screen.Browse, login)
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
        source = null
        _state.value = AppState(Screen.Login, login = null)
    }

    /** True when there is a working list to go back to from the login screen. */
    fun canLeaveLogin() = source != null

    fun leaveLogin() {
        connectJob?.cancel()
        _state.update { it.copy(screen = Screen.Browse, connecting = false, loginError = null) }
    }

    private fun forgetLists() {
        categoriesJob?.cancel()
        channelsJob?.cancel()
        cache.discard()
        cache = openCache()
    }

    // ---- Lists ----

    fun refresh() {
        loadCategories(force = true)
        _state.value.category?.let { loadChannels(it, force = true) }
    }

    fun loadCategories(force: Boolean = false) {
        val from = source ?: return
        val saved = cache
        categoriesJob?.cancel()
        categoriesJob = viewModelScope.launch {
            load(
                force = force,
                shown = _state.value.categories,
                read = saved::categories,
                fetch = from::categories,
                write = saved::save,
            ) { list, refresh ->
                _state.update { it.copy(categories = list, categoriesRefresh = refresh) }
            }
        }
    }

    fun openCategory(category: Category) {
        if (category.id != _state.value.category?.id) {
            _state.update { it.copy(category = category, channels = Load.Loading, channel = null) }
        }
        loadChannels(category)
    }

    private fun loadChannels(category: Category, force: Boolean = false) {
        val from = source ?: return
        val saved = cache
        channelsJob?.cancel()
        channelsJob = viewModelScope.launch {
            load(
                force = force,
                shown = _state.value.channels,
                read = { saved.channels(category) },
                fetch = { from.channels(category) },
                write = { saved.save(category, it) },
            ) { list, refresh ->
                _state.update { it.copy(channels = list, channelsRefresh = refresh) }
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

    // ---- Playing ----

    fun play(channel: Channel) =
        _state.update { it.copy(screen = Screen.Player, channel = channel) }

    /** Moves through the open list by [step], going round at the ends. */
    fun switchChannel(step: Int) = _state.update { state ->
        val list = (state.channels as? Load.Ready)?.value.orEmpty()
        if (list.isEmpty()) return@update state
        val current = list.indexOfFirst { it.id == state.channel?.id }
        // A refresh can drop the channel being watched; start from the top then.
        val next = if (current < 0) 0 else (current + step).mod(list.size)
        state.copy(channel = list[next])
    }

    fun backToLists() = show(Screen.Browse)

    suspend fun streams(channel: Channel): List<Stream> = source?.streams(channel).orEmpty()

    private fun show(screen: Screen) = _state.update { it.copy(screen = screen) }

    private companion object {
        const val FRESH_MILLIS = 60 * 60 * 1000L
    }
}
