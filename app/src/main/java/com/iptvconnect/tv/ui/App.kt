package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.darkColorScheme
import com.iptvconnect.tv.AppViewModel
import com.iptvconnect.tv.Screen
import com.iptvconnect.tv.player.PlayerScreen
import com.iptvconnect.tv.player.VideoScreen
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import kotlinx.coroutines.launch

@Composable
fun App(model: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by model.state.collectAsStateWithLifecycle()
    // Read only where a programme is shown, so news of one doesn't redraw everything.
    val programmes = model.programmes.collectAsStateWithLifecycle()
    val programmesOf = remember { { channel: Item -> programmes.value[channel.id].orEmpty() } }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RectangleShape,
            // Without a content colour, text on a custom background falls back to black.
            colors = SurfaceDefaults.colors(
                containerColor = Palette.Ground,
                contentColor = Palette.Text,
            ),
        ) {
            // Kept here so the lists are where they were when another screen closes.
            val positions = remember(state.login) { ListPositions() }

            when (state.screen) {
                Screen.Login -> {
                    BackHandler(enabled = model.canLeaveLogin()) { model.leaveLogin() }
                    LoginScreen(
                        initial = state.login,
                        connecting = state.connecting,
                        error = state.loginError?.userMessage(),
                        onConnect = model::connect,
                    )
                }

                Screen.Browse -> BrowseScreen(
                    state = state,
                    positions = positions,
                    isFavourite = remember(state.changes) { { model.isFavourite(it) } },
                    progress = remember(state.changes) { { model.progress(it) } },
                    onSection = model::openSection,
                    onCategory = model::openCategory,
                    onItem = model::open,
                    onFavourite = model::toggleFavourite,
                    onRetry = model::loadCategories,
                    onAccount = model::openAccount,
                    onSearch = model::openSearch,
                    programmes = programmesOf,
                    onChannelsShown = model::showProgrammes,
                    onChannelFocused = model::lookUp,
                )

                Screen.Search -> SearchScreen(
                    state = state,
                    positions = positions,
                    isFavourite = remember(state.changes) { { model.isFavourite(it) } },
                    progress = remember(state.changes) { { model.progress(it) } },
                    onSection = model::openSection,
                    onQuery = model::search,
                    onItem = model::open,
                    onFavourite = model::toggleFavourite,
                    onRetry = model::loadSearch,
                    onAccount = model::openAccount,
                    onClose = model::closeSearch,
                )

                Screen.Details -> state.opened?.let { item ->
                    BackHandler { model.backToLists() }
                    val favourite = remember(item, state.changes) { model.isFavourite(item) }
                    if (item.kind == Kind.Film) {
                        FilmScreen(
                            film = item,
                            details = state.details,
                            progress = remember(item, state.changes) {
                                model.progress(item)
                            },
                            favourite = favourite,
                            onPlay = { fromStart -> model.play(item, fromStart) },
                            onFavourite = { model.toggleFavourite(item) },
                        )
                    } else {
                        Row {
                            Menu(
                                state.sections, state.section.takeIf { !state.searching },
                                remember { FocusRequester() },
                                model::openSection, model::openAccount, model::openSearch,
                            )
                            ShowScreen(
                                show = item,
                                details = state.details,
                                episodes = state.episodes,
                                progress = remember(state.changes) { { model.progress(it) } },
                                favourite = favourite,
                                onSeason = model::openSeason,
                                onEpisode = model::open,
                                onFavourite = { model.toggleFavourite(item) },
                                onRetry = model::loadDetails,
                            )
                        }
                    }
                }

                Screen.Account -> {
                    BackHandler { model.backToLists() }
                    AccountScreen(
                        onBack = model::backToLists,
                        onRefresh = {
                            model.backToLists()
                            model.refresh()
                        },
                        onChangeLogin = model::changeLogin,
                        onLogOut = {
                            model.logOut()
                            scope.launch { Pictures.clear(context) }
                        },
                    )
                }

                Screen.Player -> state.playing?.let { item ->
                    BackHandler { model.stopPlaying() }
                    if (item.kind == Kind.Channel) {
                        val nearby = remember(item, state.channels) { state.nearby() }
                        // Only what this TV knows already: the connection is for the channel.
                        LaunchedEffect(item, nearby) {
                            model.showProgrammes(nearby.above + item + nearby.below)
                        }
                        PlayerScreen(
                            channel = item,
                            nearby = nearby,
                            programmes = programmesOf,
                            onWatched = model::watched,
                            streams = model::streams,
                            onSwitch = model::switchChannel,
                            onClose = model::stopPlaying,
                        )
                    } else {
                        // A new episode starts with a clean slate.
                        key(item.id) {
                            VideoScreen(
                                title = state.opened?.takeIf { item.kind == Kind.Episode }
                                    ?.let { episodeTitle(it.name, item) } ?: item.name,
                                place = state.opened?.takeIf { item.kind == Kind.Episode }
                                    ?.let { episodePlace(it, state.episodes.category, item) },
                                startAt = state.startAt,
                                hasNext = remember { model.nextEpisode() != null },
                                streams = { model.streams(item) },
                                onProgress = { at, of -> model.saveProgress(item, at, of) },
                                onNext = model::playNextEpisode,
                                onClose = model::stopPlaying,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** "Some show, season 2 episode 3" */
private fun episodePlace(show: Item, season: Category?, episode: Item) = listOfNotNull(
    show.name,
    listOfNotNull(
        season?.name?.lowercase(), episode.number?.let { "episode $it" },
    ).joinToString(" ").ifEmpty { null },
).joinToString(", ")
