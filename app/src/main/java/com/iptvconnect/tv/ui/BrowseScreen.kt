package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.iptvconnect.tv.AppState
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.Refresh
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Channel

/**
 * Refresh and Account at the far left, then the categories, then the open category's channels.
 * Every column can be reached with Left and Right from any row.
 */
@Composable
fun BrowseScreen(
    state: AppState,
    categoryList: LazyListState,
    channelList: LazyListState,
    onCategory: (Category) -> Unit,
    onChannel: (Channel) -> Unit,
    onRefresh: () -> Unit,
    onAccount: () -> Unit,
    onChangeLogin: () -> Unit,
) {
    when (val categories = state.categories) {
        Load.Idle, Load.Loading -> Message("Loading categories…")
        is Load.Failed -> Failure(categories.error.userMessage(), onRefresh, onChangeLogin)
        is Load.Ready -> Box {
            Lists(
                state, categories.value, categoryList, channelList, onCategory, onChannel,
                onRefresh, onAccount,
            )
            RefreshNote(state, Modifier.align(Alignment.BottomEnd))
        }
    }
}

@Composable
private fun RefreshNote(state: AppState, modifier: Modifier) {
    val refreshes = listOf(state.channelsRefresh, state.categoriesRefresh)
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
private fun Lists(
    state: AppState,
    categories: List<Category>,
    categoryList: LazyListState,
    channelList: LazyListState,
    onCategory: (Category) -> Unit,
    onChannel: (Channel) -> Unit,
    onRefresh: () -> Unit,
    onAccount: () -> Unit,
) {
    val currentCategory = remember { FocusRequester() }
    val currentChannel = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    var inChannels by remember { mutableStateOf(false) }
    var focusInside by remember { mutableStateOf(false) }
    // Set when a category is chosen, so focus follows once its channels have arrived.
    var enterChannels by remember { mutableStateOf(state.channel != null) }
    val focusCategory = 
        categories.firstOrNull { it.id == state.category?.id }?.id ?: categories.first().id

    // Focus can only go to a row that is on screen, so scroll there first.
    LaunchedEffect(Unit) {
        if (!enterChannels) {
            categoryList.showItem(categories.indexOfFirst { it.id == focusCategory })
            currentCategory.requestFocus()
        }
    }
    LaunchedEffect(state.channels, enterChannels) {
        if (!enterChannels) return@LaunchedEffect
        when (val channels = state.channels) {
            is Load.Ready -> {
                if (channels.value.isNotEmpty()) {
                    val index = channels.value.indexOfFirst { it.id == state.channel?.id }
                    channelList.showItem(index.coerceAtLeast(0))
                    currentChannel.requestFocus()
                }
                // Last, because changing it restarts this effect.
                enterChannels = false
            }
            is Load.Failed -> {
                retry.requestFocus()
                enterChannels = false
            }
            else -> Unit
        }
    }

    // A refresh can remove the very row that has focus; don't leave the remote with nowhere to go.
    LaunchedEffect(state.channels, categories) {
        withFrameNanos { }
        if (!focusInside && !enterChannels) {
            categoryList.showItem(categories.indexOfFirst { it.id == focusCategory })
            currentCategory.requestFocus()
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

    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .onFocusChanged { focusInside = it.hasFocus },
    ) {
        Column(
            Modifier.width(116.dp).padding(top = 28.dp).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = onRefresh) { Text("Refresh") }
            OutlinedButton(onClick = onAccount) { Text("Account") }
        }
        LazyColumn(
            state = categoryList,
            modifier = Modifier
                .width(270.dp)
                .fillMaxHeight()
                .focusRestorer(currentCategory)
                .focusGroup(),
            contentPadding = PaddingValues(vertical = 28.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(categories, key = { it.id }) { category ->
                Item(
                    name = category.name,
                    leading = null,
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
                            modifier = Modifier.focusRestorer(currentChannel).focusGroup(),
                            contentPadding = PaddingValues(vertical = 28.dp, horizontal = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(channels.value, { it.id }, { "channel" }) { channel ->
                                Item(
                                    name = channel.name,
                                    leading = { NumberAndLogo(channel) },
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
    withFrameNanos { }
}

@Composable
private fun NumberAndLogo(channel: Channel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            channel.number?.toString().orEmpty(),
            Modifier.width(52.dp).padding(end = 10.dp),
            textAlign = TextAlign.End,
            maxLines = 1,
        )
        ChannelLogo(channel)
    }
}

@Composable
private fun Item(
    name: String,
    leading: (@Composable () -> Unit)?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    ListItem(
        selected = selected,
        onClick = onClick,
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = leading?.let { content -> { content() } },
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
