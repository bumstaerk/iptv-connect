package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.KeyboardType
import com.iptvconnect.tv.AppState
import com.iptvconnect.tv.AppViewModel
import com.iptvconnect.tv.Search
import com.iptvconnect.tv.data.Found
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind
import com.iptvconnect.tv.source.Section

/** One field for everything, with a row of results each for channels, films and shows. */
@Composable
fun SearchScreen(
    state: AppState,
    positions: ListPositions,
    isFavourite: (Item) -> Boolean,
    progress: (Item) -> Progress?,
    onSection: (Section) -> Unit,
    onQuery: (String) -> Unit,
    onItem: (Item) -> Unit,
    onFavourite: (Item) -> Unit,
    onRetry: () -> Unit,
    onAccount: () -> Unit,
    onClose: () -> Unit,
) {
    val search = state.search
    val menu = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val opened = remember { FocusRequester() }
    var inResults by remember { mutableStateOf(false) }
    var hasFocus by remember { mutableStateOf(false) }
    // A new answer starts from the beginning; coming back to the same one doesn't.
    val shelves = positions.list("search ${search.answered}")
    val sections = state.sections.filter { search.items(it).isNotEmpty() }

    LaunchedEffect(Unit) {
        val item = search.item
        val section = sections.firstOrNull { it.kind == item?.kind }
        val index = search.items(section ?: Section.Live).indexOfFirst { it.id == item?.id }
        if (item == null || section == null || index < 0) {
            field.requestFocus()
            return@LaunchedEffect
        }
        shelves.showItem(sections.indexOf(section))
        positions.list("search ${search.answered} $section").showItem(index)
        opened.requestFocus()
    }

    // Fresh lists can take away the very result that had the focus.
    LaunchedEffect(search.found) {
        withFrameNanos { }
        withFrameNanos { }
        if (!hasFocus) field.requestFocus()
    }

    // Back goes from the results to the field first.
    BackHandler { if (inResults) field.requestFocus() else onClose() }

    Row(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) {
        Menu(state.sections, null, menu, onSection, onAccount, onSearch = { field.requestFocus() })
        Column(Modifier.padding(top = 54.px)) {
            Box(Modifier.padding(start = 32.px, end = 60.px)) {
                Field(
                    label = "Search",
                    hint = "Channels, films and TV shows",
                    value = search.query,
                    onChange = onQuery,
                    keyboard = KeyboardType.Text,
                    modifier = Modifier.focusRequester(field).onPreviewKeyEvent {
                        // The keyboard on screen has arrows of its own for moving through the text.
                        if (it.key != Key.DirectionLeft) return@onPreviewKeyEvent false
                        if (it.type == KeyEventType.KeyDown) menu.requestFocus()
                        true
                    },
                    onDone = {},
                )
            }
            Remarks(search, sections.isEmpty(), onRetry)
            LazyColumn(
                state = shelves,
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { inResults = it.hasFocus }
                    .focusGroup(),
                contentPadding = PaddingValues(top = 28.px, bottom = 54.px),
                verticalArrangement = Arrangement.spacedBy(28.px),
            ) {
                items(sections, key = { it.name }) { section ->
                    Shelf(
                        section, search.found.getValue(section),
                        positions.list("search ${search.answered} $section"),
                        target = search.item?.takeIf { it.kind == section.kind }?.id,
                        opened, isFavourite, progress, onItem, onFavourite,
                    )
                }
            }
        }
    }
}

private val Section.kind
    get() = when (this) {
        Section.Live -> Kind.Channel
        Section.Films -> Kind.Film
        Section.Shows -> Kind.Show
    }

private val Section.things
    get() = when (this) {
        Section.Live -> "channels"
        Section.Films -> "films"
        Section.Shows -> "TV shows"
    }

/** What there is to say besides the results. */
@Composable
private fun Remarks(search: Search, nothing: Boolean, onRetry: () -> Unit) {
    val texts = buildList {
        if (!AppViewModel.canSearch(search.query)) {
            add("Type at least two letters, or a channel number.")
        } else if (nothing && search.loading == null && search.answered == search.query) {
            add("Nothing found for “${search.query.trim()}”.")
        }
        search.loading?.let { add("Fetching the list of ${it.things}…") }
        search.failed.forEach { (section, error) ->
            add("Can't search the ${section.things}. ${error.userMessage()}")
        }
    }
    if (texts.isEmpty()) return
    Column(
        // As wide as the field above, or going down from there would pass the button by.
        Modifier.padding(start = 32.px, top = 24.px, end = 60.px).fillMaxWidth().focusGroup(),
        verticalArrangement = Arrangement.spacedBy(12.px),
    ) {
        texts.forEach { Words(it, 28, color = Palette.Quiet, lines = 2) }
        if (search.failed.isNotEmpty()) BigButton("Try again", onRetry)
    }
}

@Composable
private fun Shelf(
    section: Section,
    found: Found,
    list: LazyListState,
    target: String?,
    opened: FocusRequester,
    isFavourite: (Item) -> Boolean,
    progress: (Item) -> Progress?,
    onItem: (Item) -> Unit,
    onFavourite: (Item) -> Unit,
) {
    var focused by remember { mutableStateOf<Item?>(null) }
    val first = remember { FocusRequester() }
    val entry = found.items.firstOrNull { it.id == target } ?: found.items.first()
    val focusOn = { item: Item ->
        when {
            item !== entry -> Modifier
            item.id == target -> Modifier.focusRequester(opened).focusRequester(first)
            else -> Modifier.focusRequester(first)
        }.onFocusChanged { if (it.isFocused) focused = item }
    }
    Column(Modifier.onFocusChanged { if (!it.hasFocus) focused = null }) {
        Row(
            Modifier.padding(start = 32.px, end = 60.px),
            horizontalArrangement = Arrangement.spacedBy(28.px),
        ) {
            Words(
                section.things.replaceFirstChar { it.uppercase() }, 44, Modifier.alignByBaseline(),
                weight = 700, family = Condensed,
            )
            Words(
                if (found.total > found.items.size) "The first ${found.items.size} of ${found.total}"
                else "${found.total}",
                26, Modifier.alignByBaseline(), Palette.Quiet,
            )
            focused?.takeIf { it.kind == Kind.Channel }?.let {
                Words(
                    "Hold OK to " +
                        if (isFavourite(it)) "remove from favourites." else "add to favourites.",
                    26, Modifier.alignByBaseline(), Palette.Quiet,
                )
            }
        }
        LazyRow(
            state = list,
            modifier = Modifier.fillMaxWidth().focusRestorer(first).focusGroup(),
            // The ring around a poster needs room.
            contentPadding = PaddingValues(start = 32.px, end = 60.px, top = 16.px),
            horizontalArrangement = Arrangement.spacedBy(if (section == Section.Live) 16.px else 34.px),
        ) {
            items(found.items, { it.id }, { section }) { item ->
                if (section == Section.Live) {
                    ChannelCard(item, { onItem(item) }, { onFavourite(item) }, focusOn(item))
                } else {
                    PosterCard(
                        item, progress(item), { onItem(item) }, focusOn(item).width(228.px),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelCard(
    channel: Item, onClick: () -> Unit, onHold: () -> Unit, modifier: Modifier,
) = Pressable(
    onClick, modifier.width(480.px).height(94.px), onHold, resting = Palette.Raised,
) { focused ->
    Row(
        Modifier.padding(horizontal = 20.px),
        horizontalArrangement = Arrangement.spacedBy(20.px),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(channel)
        if (channel.number != null) BigNumber(channel.number, 44, 4, Palette.text(focused))
        Words(channel.name, 32, color = Palette.text(focused), weight = 600)
    }
}
