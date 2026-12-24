package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
            // Kept here so the lists are where they were when the player closes.
            val categoryList = rememberLazyListState()
            val channelList = key(state.category?.id) { rememberLazyListState() }
            LaunchedEffect(state.login) { categoryList.scrollToItem(0) }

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
                    categoryList = categoryList,
                    channelList = channelList,
                    onCategory = model::openCategory,
                    onChannel = model::play,
                    onRefresh = model::refresh,
                    onAccount = model::openAccount,
                    onChangeLogin = model::changeLogin,
                )

                Screen.Account -> {
                    BackHandler { model.backToLists() }
                    AccountScreen(
                        onBack = model::backToLists,
                        onChangeLogin = model::changeLogin,
                        onLogOut = {
                            model.logOut()
                            scope.launch { Logos.clear(context) }
                        },
                    )
                }

                Screen.Player -> state.channel?.let { channel ->
                    BackHandler { model.backToLists() }
                    PlayerScreen(
                        channel = channel,
                        streams = model::streams,
                        onSwitch = model::switchChannel,
                        onClose = model::backToLists,
                    )
                }
            }
        }
    }
}
