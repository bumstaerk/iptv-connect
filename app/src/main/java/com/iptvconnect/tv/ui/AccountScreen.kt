package com.iptvconnect.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

@Composable
fun AccountScreen(
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onChangeLogin: () -> Unit,
    onLogOut: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    Column(
        Modifier.padding(start = 96.px, top = 96.px).widthIn(max = 1500.px),
        verticalArrangement = Arrangement.spacedBy(36.px),
    ) {
        Title("Account", 104, 104, 1)
        Words("The lists refresh by themselves when they are more than an hour old.", 32)
        Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
            BigButton("Back to the lists", onBack, Modifier.focusRequester(first))
            BigButton("Refresh the lists", onRefresh)
            BigButton("Change login", onChangeLogin)
            BigButton("Log out", onLogOut)
        }
        Words(
            "Logging out removes the login, the saved lists, your favourites and your watch " +
                "progress from this TV.",
            28, color = Palette.Quiet, lines = 3,
        )
    }
}
