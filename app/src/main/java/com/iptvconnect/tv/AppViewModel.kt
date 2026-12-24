package com.iptvconnect.tv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iptvconnect.tv.data.LoginStore
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel
import com.iptvconnect.tv.source.ChannelSource
import com.iptvconnect.tv.source.SourceException
import com.iptvconnect.tv.source.Stream
import com.iptvconnect.tv.xtream.XtreamLogin
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val error: SourceException) : Load<Nothing>
}

enum class Screen { Login, Browse, Player }

data class AppState(
    val screen: Screen,
    val login: XtreamLogin?,
    val connecting: Boolean = false,
    val loginError: SourceException? = null,
    val categories: Load<List<Category>> = Load.Idle,
    val category: Category? = null,
    val channels: Load<List<Channel>> = Load.Idle,
    /** The channel playing now, or the last one played. */
    val channel: Channel? = null,
)

class AppViewModel(
    private val store: LoginStore,
    private val createSource: (XtreamLogin) -> ChannelSource,
) : ViewModel() {

    private var source: ChannelSource? = null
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

    fun connect(login: XtreamLogin) {
        if (_state.value.connecting) return
        _state.update { it.copy(connecting = true, loginError = null) }
        connectJob = viewModelScope.launch {
            try {
                val candidate = createSource(login)
                candidate.connect()
                store.save(login)
                source = candidate
                categoriesJob?.cancel()
                channelsJob?.cancel()
                _state.value = AppState(Screen.Browse, login)
                loadCategories()
            } catch (e: SourceException) {
                _state.update { it.copy(connecting = false, loginError = e) }
            }
        }
    }

    fun changeLogin() = _state.update { it.copy(screen = Screen.Login, loginError = null) }

    /** True when there is a working list to go back to from the login screen. */
    fun canLeaveLogin() = source != null

    fun leaveLogin() {
        connectJob?.cancel()
        _state.update { it.copy(screen = Screen.Browse, connecting = false, loginError = null) }
    }

    fun loadCategories() {
        val from = source ?: return
        categoriesJob?.cancel()
        _state.update { it.copy(categories = Load.Loading) }
        categoriesJob = viewModelScope.launch {
            val result = load { from.categories() }
            _state.update { it.copy(categories = result) }
        }
    }

    fun openCategory(category: Category) {
        val from = source ?: return
        channelsJob?.cancel()
        _state.update { it.copy(category = category, channels = Load.Loading, channel = null) }
        channelsJob = viewModelScope.launch {
            val result = load { from.channels(category) }
            _state.update { it.copy(channels = result) }
        }
    }

    fun play(channel: Channel) =
        _state.update { it.copy(screen = Screen.Player, channel = channel) }

    fun stopPlaying() = _state.update { it.copy(screen = Screen.Browse) }

    suspend fun streams(channel: Channel): List<Stream> = source?.streams(channel).orEmpty()

    private suspend fun <T> load(block: suspend () -> T): Load<T> = try {
        Load.Ready(block())
    } catch (e: SourceException) {
        Load.Failed(e)
    }
}
