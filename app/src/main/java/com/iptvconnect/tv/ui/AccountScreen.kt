package com.iptvconnect.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text

@Composable
fun AccountScreen(onBack: () -> Unit, onChangeLogin: () -> Unit, onLogOut: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    Column(Modifier.padding(56.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Account", style = MaterialTheme.typography.headlineMedium)
        Text("Logging out removes the login and the saved lists and watch progress from this TV.")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onBack, Modifier.focusRequester(first)) { Text("Back to the lists") }
            OutlinedButton(onClick = onChangeLogin) { Text("Change login") }
            OutlinedButton(onClick = onLogOut) { Text("Log out") }
        }
    }
}
