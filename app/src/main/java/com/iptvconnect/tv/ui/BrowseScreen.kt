package com.iptvconnect.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvconnect.tv.AppState
import com.iptvconnect.tv.Browse
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.Refresh
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Section

/** The menu at the far left stays put; next to it are the lists of the open section. */
@Composable
fun BrowseScreen(
    state: AppState,
    positions: ListPositions,
    onSection: (Section) -> Unit,
    onCategory: (Category) -> Unit,
    onItem: (Item) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onAccount: () -> Unit,
) {
    var hasFocus by remember { mutableStateOf(false) }
    val currentSection = remember { FocusRequester() }
    // While the first list loads, the menu is all there is to focus.
    LaunchedEffect(Unit) {
        if (state.browse.categories !is Load.Ready) currentSection.requestFocus()
    }

    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .onFocusChanged { hasFocus = it.hasFocus },
        ) {
            Menu(state, currentSection, onSection, onRefresh, onAccount)
            key(state.section) {
                when (val categories = state.browse.categories) {
                    Load.Idle, Load.Loading -> Message("Loading…")
                    is Load.Failed -> Failure(categories.error.userMessage(), onRetry)
                    is Load.Ready -> if (categories.value.isEmpty()) {
                        Message("There is nothing here.")
                    } else {
                        Lists(
                            name = state.section.name,
                            browse = state.browse,
                            categories = categories.value,
                            positions = positions,
                            screenHasFocus = { hasFocus },
                            onCategory = onCategory,
                            onItem = onItem,
                        )
                    }
                }
            }
        }
        RefreshNote(state.browse, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun Menu(
    state: AppState,
    currentSection: FocusRequester,
    onSection: (Section) -> Unit,
    onRefresh: () -> Unit,
    onAccount: () -> Unit,
) {
    Column(
        Modifier
            .width(150.dp)
            .padding(top = 28.dp, end = 12.dp)
            .focusRestorer(currentSection)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        state.sections.forEach { section ->
            ListItem(
                selected = section == state.section,
                onClick = { onSection(section) },
                headlineContent = { OneLine(section.title) },
                modifier = if (section == state.section) {
                    Modifier.focusRequester(currentSection)
                } else {
                    Modifier
                },
            )
        }
        Spacer(Modifier.height(20.dp))
        ListItem(false, onClick = onRefresh, headlineContent = { OneLine("Refresh") })
        ListItem(false, onClick = onAccount, headlineContent = { OneLine("Account") })
    }
}

private val Section.title
    get() = when (this) {
        Section.Live -> "Live TV"
        Section.Films -> "Films"
        Section.Shows -> "TV Shows"
    }

@Composable
private fun RefreshNote(browse: Browse, modifier: Modifier) {
    val refreshes = listOf(browse.itemsRefresh, browse.categoriesRefresh)
    val failed = refreshes.firstNotNullOfOrNull { it as? Refresh.Failed }
    val text = when {
        Refresh.Running in refreshes -> "Updating the lists…"
        failed != null -> "Showing the saved list. ${failed.error.userMessage()}"
        else -> return
    }
    Text(
        text,
        modifier
            .padding(24.dp)
            .background(Color(0xF02A333C), RoundedCornerShape(8.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        color = Color.White,
    )
}

@Composable
fun Failure(message: String, onRetry: () -> Unit) {
    val retry = remember { FocusRequester() }
    LaunchedEffect(Unit) { retry.requestFocus() }
    Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(message, style = MaterialTheme.typography.titleMedium)
        Button(onClick = onRetry, Modifier.focusRequester(retry)) { Text("Try again") }
    }
}
