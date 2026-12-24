package com.iptvconnect.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.focus.onFocusChanged
import com.iptvconnect.tv.AppState
import com.iptvconnect.tv.Browse
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.Refresh
import com.iptvconnect.tv.Special
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.Section

/** The menu at the far left stays put; next to it are the lists of the open section. */
@Composable
fun BrowseScreen(
    state: AppState,
    positions: ListPositions,
    isFavourite: (Item) -> Boolean,
    progress: (Item) -> Progress?,
    onSection: (Section) -> Unit,
    onCategory: (Category) -> Unit,
    onItem: (Item) -> Unit,
    onFavourite: (Item) -> Unit,
    onRetry: () -> Unit,
    onAccount: () -> Unit,
    onSearch: () -> Unit,
    programmes: (Item) -> List<Programme>,
    onChannelsShown: (List<Item>) -> Unit,
    onChannelFocused: (Item) -> Unit,
) {
    var hasFocus by remember { mutableStateOf(false) }
    val currentSection = remember { FocusRequester() }
    // While the first list loads, the menu is all there is to focus.
    LaunchedEffect(Unit) {
        if (state.browse.categories !is Load.Ready) currentSection.requestFocus()
    }

    Box(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) {
        Row {
            Menu(state.sections, state.section, currentSection, onSection, onAccount, onSearch)
            key(state.section) {
                when (val categories = state.browse.categories) {
                    Load.Idle, Load.Loading -> Message("Loading…", Modifier.padding(top = 54.px))
                    is Load.Failed -> Failure(
                        categories.error.userMessage(), onRetry, Modifier.padding(top = 54.px),
                    )
                    is Load.Ready -> Lists(
                        section = state.section,
                        browse = state.browse,
                        categories = remember(categories) {
                            Special.of(state.section) + categories.value
                        },
                        positions = positions,
                        screenHasFocus = { hasFocus },
                        progress = progress,
                        onCategory = onCategory,
                        onItem = onItem,
                        onFavourite = onFavourite,
                        programmes = programmes,
                        onChannelsShown = onChannelsShown,
                    ) { channel ->
                        LaunchedEffect(channel.id) { onChannelFocused(channel) }
                        Preview(
                            channel, state.browse.category, isFavourite(channel),
                            programmes(channel),
                        )
                    }
                }
            }
        }
        RefreshNote(state.browse, Modifier.align(Alignment.BottomEnd))
    }
}

/**
 * What the panel next to the channels says about the one that has focus. [picture] fills the
 * place of the TV picture: a logo for now, so that browsing opens no stream.
 */
@Composable
private fun Preview(
    channel: Item,
    category: Category?,
    favourite: Boolean,
    programmes: List<Programme>,
    picture: @Composable (Item, Modifier) -> Unit = { item, modifier -> StillPicture(item, modifier) },
) {
    val now = rememberNow()
    Column(Modifier.fillMaxWidth()) {
        picture(channel, Modifier.size(608.px, 342.px))
        Row(
            Modifier.padding(top = 24.px),
            horizontalArrangement = Arrangement.spacedBy(28.px),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (channel.number != null) {
                BigNumber(
                    channel.number, 230, 3, Palette.Text, weight = 800, lineHeight = 176f / 230,
                )
            }
            Column(Modifier.weight(1f).padding(bottom = 4.px)) {
                Words(channel.name, 40, weight = 700, lines = 2, lineHeight = 1.15f)
                if (category != null && category !in Special.of(Section.Live)) {
                    Words(category.name, 28, color = Palette.Quiet)
                }
            }
        }
        programmes.on(now)?.let {
            Column(
                Modifier.padding(top = 36.px), verticalArrangement = Arrangement.spacedBy(12.px),
            ) {
                Words(
                    it.title, 48, weight = 700, family = Condensed, lines = 2, lineHeight = 54f / 48,
                )
                ProgrammeProgress(it, now, focused = false, height = 8, size = 28)
            }
        }
        val next = programmes.after(now)
        if (next.isNotEmpty()) NextProgrammes(next, Modifier.padding(top = 32.px))
        Words(
            "Press OK to watch. Hold OK to " +
                if (favourite) "remove from favourites." else "add to favourites.",
            26, Modifier.padding(top = 38.px), Palette.Quiet, lines = 2,
        )
    }
}

@Composable
private fun StillPicture(channel: Item, modifier: Modifier) = Box(
    modifier.background(Palette.Raised, RoundedCornerShape(16.px)),
    contentAlignment = Alignment.Center,
) { ChannelLogo(channel, width = 336, radius = 16) }

@Composable
private fun RefreshNote(browse: Browse, modifier: Modifier) {
    val refreshes = listOf(browse.itemsRefresh, browse.categoriesRefresh)
    val failed = refreshes.firstNotNullOfOrNull { it as? Refresh.Failed }
    val text = when {
        Refresh.Running in refreshes -> "Updating the lists…"
        failed != null -> "Showing the saved list. ${failed.error.userMessage()}"
        else -> return
    }
    Note(text, modifier.padding(end = 56.px, bottom = 40.px))
}

/** A short remark on top of whatever is on screen. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Words(
    text, 28,
    modifier
        .background(Palette.Raised, RoundedCornerShape(12.px))
        .padding(horizontal = 24.px, vertical = 14.px)
        .widthIn(max = 1100.px),
    lines = 3,
)

@Composable
fun Failure(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val retry = remember { FocusRequester() }
    LaunchedEffect(Unit) { retry.requestFocus() }
    Column(
        modifier.padding(start = 32.px).widthIn(max = 900.px),
        verticalArrangement = Arrangement.spacedBy(28.px),
    ) {
        Words(message, 32, weight = 600, lines = 5)
        BigButton("Try again", onRetry, Modifier.focusRequester(retry))
    }
}

@Composable
fun Message(text: String, modifier: Modifier = Modifier) = Words(
    text, 32, modifier.padding(start = 24.px, end = 24.px, top = 12.px).widthIn(max = 800.px),
    Palette.Quiet, lines = 4,
)
