package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.iptvconnect.tv.AppState
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel

/** Categories on the left, the open category's channels on the right. */
@Composable
fun BrowseScreen(
    state: AppState,
    categoryList: LazyListState,
    channelList: LazyListState,
    onCategory: (Category) -> Unit,
    onChannel: (Channel) -> Unit,
    onRetryCategories: () -> Unit,
    onChangeLogin: () -> Unit,
) {
    when (val categories = state.categories) {
        Load.Idle, Load.Loading -> Message("Loading categories…")
        is Load.Failed -> Failure(categories.error.userMessage(), onRetryCategories, onChangeLogin)
        is Load.Ready -> Lists(
            state, categories.value, categoryList, channelList, onCategory, onChannel, onChangeLogin,
        )
    }
}

@Composable
private fun Lists(
    state: AppState,
    categories: List<Category>,
    categoryList: LazyListState,
    channelList: LazyListState,
    onCategory: (Category) -> Unit,
    onChannel: (Channel) -> Unit,
    onChangeLogin: () -> Unit,
) {
    val currentCategory = remember { FocusRequester() }
    val currentChannel = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    var inChannels by remember { mutableStateOf(false) }
    // Set when a category is chosen, so focus follows once its channels have arrived.
    var enterChannels by remember { mutableStateOf(state.channel != null) }
    val focusCategory = state.category?.id ?: categories.first().id

    // Focus can only go to a row that is on screen, so scroll there first.
    LaunchedEffect(Unit) {
        if (!enterChannels) {
            categoryList.showItem(categories.indexOfFirst { it.id == focusCategory })
            currentCategory.requestFocus()
        }
    }
    LaunchedEffect(state.channels) {
        if (!enterChannels) return@LaunchedEffect
        when (val channels = state.channels) {
            is Load.Ready -> {
                enterChannels = false
                if (channels.value.isNotEmpty()) {
                    val index = channels.value.indexOfFirst { it.id == state.channel?.id }
                    channelList.showItem(index.coerceAtLeast(0))
                    currentChannel.requestFocus()
                }
            }
            is Load.Failed -> {
                enterChannels = false
                retry.requestFocus()
            }
            else -> Unit
        }
    }

    // Back goes from the channels to the categories, and from there out of the app.
    var backToCategories by remember { mutableStateOf(false) }
    BackHandler(enabled = inChannels) { backToCategories = true }
    LaunchedEffect(backToCategories) {
        if (backToCategories) {
            categoryList.showItem(categories.indexOfFirst { it.id == focusCategory })
            currentCategory.requestFocus()
            backToCategories = false
        }
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 40.dp)) {
        LazyColumn(
            state = categoryList,
            modifier = Modifier.width(300.dp).fillMaxHeight().focusGroup(),
            contentPadding = PaddingValues(vertical = 28.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(categories, key = { it.id }) { category ->
                Item(
                    name = category.name,
                    selected = category.id == state.category?.id,
                    onClick = {
                        enterChannels = true
                        onCategory(category)
                    },
                    modifier = if (category.id == focusCategory) {
                        Modifier.focusRequester(currentCategory)
                    } else {
                        Modifier
                    },
                )
            }
            item(key = "change-login", contentType = "button") {
                OutlinedButton(onClick = onChangeLogin, Modifier.padding(top = 16.dp)) {
                    Text("Change login")
                }
            }
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 24.dp)
                .onFocusChanged { inChannels = it.hasFocus }
                .focusGroup(),
        ) {
            when (val channels = state.channels) {
                Load.Idle -> Message("Choose a category.")
                Load.Loading -> Message("Loading channels…")
                is Load.Failed -> Column(
                    Modifier.padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(channels.error.userMessage())
                    Button(
                        onClick = {
                            state.category?.let {
                                enterChannels = true
                                onCategory(it)
                            }
                        },
                        modifier = Modifier.focusRequester(retry),
                    ) { Text("Try again") }
                }
                is Load.Ready ->
                    if (channels.value.isEmpty()) {
                        Message("This category has no channels.")
                    } else {
                        val target = channels.value
                            .firstOrNull { it.id == state.channel?.id } ?: channels.value.first()
                        LazyColumn(
                            state = channelList,
                            contentPadding = PaddingValues(vertical = 28.dp, horizontal = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(channels.value, key = { it.id }) { channel ->
                                Item(
                                    name = channel.name,
                                    selected = channel.id == state.channel?.id,
                                    onClick = { onChannel(channel) },
                                    modifier = if (channel == target) {
                                        Modifier.focusRequester(currentChannel)
                                    } else {
                                        Modifier
                                    },
                                )
                            }
                        }
                    }
            }
        }
    }
}

private suspend fun LazyListState.showItem(index: Int) {
    if (index >= 0 && layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    // Wait for the row to be laid out before anything asks it to take focus.
    androidx.compose.runtime.withFrameNanos { }
}

@Composable
private fun Item(name: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    ListItem(
        selected = selected,
        onClick = onClick,
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier,
    )
}

@Composable
private fun Message(text: String) {
    Text(text, Modifier.padding(28.dp), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Failure(message: String, onRetry: () -> Unit, onChangeLogin: () -> Unit) {
    val retry = remember { FocusRequester() }
    LaunchedEffect(Unit) { retry.requestFocus() }
    Column(Modifier.padding(56.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(message, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onRetry, Modifier.focusRequester(retry)) { Text("Try again") }
            OutlinedButton(onClick = onChangeLogin) { Text("Change login") }
        }
    }
}
