package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.iptvconnect.tv.source.Kind
import kotlinx.coroutines.launch

@Composable
fun App(model: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by model.state.collectAsStateWithLifecycle()

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RectangleShape,
            // Without a content colour, text on a custom background falls back to black.
            colors = SurfaceDefaults.colors(
                containerColor = Color(0xFF101418),
                contentColor = Color.White,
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
                    onSection = model::openSection,
                    onCategory = model::openCategory,
                    onItem = model::open,
                    onRetry = model::loadCategories,
                    onRefresh = model::refresh,
                    onAccount = model::openAccount,
                )

                Screen.Details -> state.opened?.let { item ->
                    BackHandler { model.backToLists() }
                    if (item.kind == Kind.Film) {
                        FilmScreen(
                            film = item,
                            details = state.details,
                            progress = remember(item, state.progressChanges) {
                                model.progress(item)
                            },
                            onPlay = { fromStart -> model.play(item, fromStart) },
                        )
                    } else {
                        ShowScreen(
                            show = item,
                            details = state.details,
                            episodes = state.episodes,
                            positions = positions,
                            progress = remember(state.progressChanges) { { model.progress(it) } },
                            onSeason = model::openSeason,
                            onEpisode = model::open,
                            onRetry = model::loadDetails,
                        )
                    }
                }

                Screen.Account -> {
                    BackHandler { model.backToLists() }
                    AccountScreen(
                        onBack = model::backToLists,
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
                        PlayerScreen(
                            channel = item,
                            streams = model::streams,
                            onSwitch = model::switchChannel,
                            onClose = model::stopPlaying,
                        )
                    } else {
                        // A new episode starts with a clean slate.
                        key(item.id) {
                            VideoScreen(
                                item = item,
                                title = if (item.kind == Kind.Episode) state.opened?.name else null,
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
