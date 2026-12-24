package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import com.iptvconnect.tv.Browse
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.Special
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Programme
import com.iptvconnect.tv.source.Section
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Remembers how far every list was scrolled, also while another screen is open. */
class ListPositions {
    private val lists = mutableMapOf<String, LazyListState>()
    private val grids = mutableMapOf<String, LazyGridState>()

    fun list(name: String) = lists.getOrPut(name) { LazyListState() }
    fun grid(name: String) = grids.getOrPut(name) { LazyGridState() }
}

/**
 * Categories next to what is in the open one: rows with a [preview] for channels, posters for films
 * and shows. [screenHasFocus] tells whether the remote has anything to act on at all.
 */
@Composable
fun Lists(
    section: Section,
    browse: Browse,
    categories: List<Category>,
    positions: ListPositions,
    screenHasFocus: () -> Boolean,
    progress: (Item) -> Progress?,
    onCategory: (Category) -> Unit,
    onItem: (Item) -> Unit,
    onFavourite: (Item) -> Unit,
    programmes: (Item) -> List<Programme>,
    onChannelsShown: (List<Item>) -> Unit,
    preview: @Composable (Item) -> Unit,
) {
    val name = section.name
    val categoryList = positions.list(name)
    val itemList = positions.list("$name/${browse.category?.id}")
    val itemGrid = positions.grid("$name/${browse.category?.id}")
    val posters = section != Section.Live
    val currentCategory = remember { FocusRequester() }
    val currentItem = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    var inItems by remember { mutableStateOf(false) }
    // Where focus was last, which still holds when the row that had it is gone.
    var wasInItems by remember { mutableStateOf(browse.item != null) }
    // Set when a category is chosen, so focus follows once its contents have arrived.
    var enterItems by remember { mutableStateOf(browse.item != null) }
    // Without an open category: the viewer's own list if there is anything in it, or the
    // provider's first category.
    val focusCategory = remember(browse.category, categories) {
        val own = categories.firstOrNull {
            Special.ownList(it) != null && (browse.counts[it.id] ?: 0) > 0
        }
        val theirs = categories.firstOrNull { it !in Special.of(section) }
        (categories.firstOrNull { it.id == browse.category?.id } ?: own ?: theirs
            ?: categories.first()).id
    }

    suspend fun focusOnCategory() {
        // Focus can only go to a row that is on screen, so scroll there first.
        categoryList.showItem(categories.indexOfFirst { it.id == focusCategory })
        currentCategory.requestFocus()
    }

    LaunchedEffect(Unit) { if (!enterItems) focusOnCategory() }
    LaunchedEffect(browse.items, enterItems) {
        if (!enterItems) return@LaunchedEffect
        when (val items = browse.items) {
            is Load.Ready -> {
                if (items.value.isNotEmpty()) {
                    val index = items.value.indexOfFirst { it.id == browse.item?.id }
                        .coerceAtLeast(0)
                    if (posters) itemGrid.showItem(index) else itemList.showItem(index)
                    currentItem.requestFocus()
                } else {
                    focusOnCategory()
                }
                // Last, because changing it restarts this effect.
                enterItems = false
            }
            is Load.Failed -> {
                retry.requestFocus()
                enterItems = false
            }
            else -> Unit
        }
    }

    // A favourite that is removed takes the focus with it; its neighbour gets it.
    var removed by remember { mutableStateOf<Item?>(null) }
    LaunchedEffect(browse.items, removed) {
        if (removed != null && browse.list.none { it.id == removed?.id }) {
            removed = null
            enterItems = true
        }
    }

    // A refresh can remove the very row that has focus; don't leave the remote with nowhere to go.
    LaunchedEffect(browse.items, categories) {
        withFrameNanos { }
        if (!screenHasFocus() && !enterItems) {
            if (wasInItems && browse.list.isNotEmpty()) enterItems = true else focusOnCategory()
        }
    }

    // Back goes from the items to the categories first.
    var backToCategories by remember { mutableStateOf(false) }
    BackHandler(enabled = inItems) { backToCategories = true }
    LaunchedEffect(backToCategories) {
        if (backToCategories) {
            focusOnCategory()
            backToCategories = false
        }
    }

    LazyColumn(
        state = categoryList,
        modifier = Modifier
            .padding(start = 32.px)
            .width(330.px)
            .fillMaxHeight()
            .onFocusChanged { if (it.hasFocus) wasInItems = false }
            .focusRestorer(currentCategory)
            .focusGroup(),
        contentPadding = PaddingValues(vertical = 54.px),
        verticalArrangement = Arrangement.spacedBy(6.px),
    ) {
        items(categories, key = { it.id }) { category ->
            CategoryRow(
                category,
                count = browse.counts[category.id],
                open = category.id == browse.category?.id,
                onClick = {
                    enterItems = true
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

    // Read only by the preview, so moving through the channels doesn't redraw the lists.
    val focused = remember(browse.items) { mutableStateOf<Item?>(null) }

    Row(
        Modifier
            .padding(start = 30.px)
            .fillMaxSize()
            .onFocusChanged {
                inItems = it.hasFocus
                if (it.hasFocus) wasInItems = true
            }
            .focusGroup(),
    ) {
        Column(if (posters) Modifier.fillMaxSize() else Modifier.width(650.px).fillMaxHeight()) {
            Words(
                browse.category?.name ?: section.title, 56,
                Modifier.padding(start = if (posters) 24.px else 20.px, top = 54.px, end = 60.px)
                    .height(64.px).wrapContentHeight(unbounded = true),
                weight = 700, family = Condensed, lineHeight = 64f / 56,
            )
            when (val items = browse.items) {
                Load.Idle -> Message("Choose a category.")
                Load.Loading -> Message("Loading…")
                is Load.Failed -> Column(
                    Modifier.padding(start = 24.px, top = 16.px, end = 24.px),
                    verticalArrangement = Arrangement.spacedBy(28.px),
                ) {
                    Words(items.error.userMessage(), 32, weight = 600, lines = 5)
                    BigButton(
                        "Try again",
                        onClick = {
                            browse.category?.let {
                                enterItems = true
                                onCategory(it)
                            }
                        },
                        Modifier.focusRequester(retry),
                    )
                }
                is Load.Ready -> if (items.value.isEmpty()) {
                    Message(emptyText(section, browse.category))
                } else {
                    val target = items.value.firstOrNull { it.id == browse.item?.id }
                        ?: items.value.first()
                    val focusOn = { item: Item ->
                        if (item === target) Modifier.focusRequester(currentItem) else Modifier
                    }
                    if (posters) {
                        Posters(items.value, itemGrid, currentItem, focusOn, progress, onItem)
                    } else {
                        Rows(
                            items.value, browse.item, itemList, currentItem, focusOn,
                            { focused.value = it }, onItem,
                            onFavourite = {
                                if (browse.category == Special.Favourites) removed = it
                                onFavourite(it)
                            },
                            programmes, onChannelsShown,
                        )
                    }
                }
            }
        }
        if (!posters) {
            Box(Modifier.padding(start = 46.px, top = 54.px).width(608.px)) {
                val fallback = browse.list.firstOrNull { it.id == browse.item?.id }
                    ?: browse.list.firstOrNull()
                PreviewOf({ focused.value ?: fallback }, preview)
            }
        }
    }
}

@Composable
private fun PreviewOf(item: () -> Item?, preview: @Composable (Item) -> Unit) {
    item()?.let { preview(it) }
}

private fun emptyText(section: Section, category: Category?) = when (category) {
    Special.Favourites -> when (section) {
        Section.Live -> "No favourites yet. Hold OK on a channel to add it."
        Section.Films -> "No favourites yet. Open a film to add it."
        Section.Shows -> "No favourites yet. Open a show to add it."
    }
    Special.Recent -> "Channels you watch will show up here."
    Special.Continue ->
        if (section == Section.Films) "Films you haven't finished will show up here."
        else "Shows you are watching will show up here."
    Special.New -> "The provider doesn't say when things were added."
    else -> "There is nothing here."
}

@Composable
private fun CategoryRow(
    category: Category,
    count: Int?,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) = Pressable(onClick, modifier.fillMaxWidth().height(76.px), current = open) { focused ->
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.px),
        horizontalArrangement = Arrangement.spacedBy(12.px),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Words(
            category.name, 32, Modifier.weight(1f),
            if (open) Palette.text(focused) else Palette.quiet(focused), if (open) 700 else 500,
        )
        if (count != null) Words("$count", 26, color = Palette.quiet(focused), weight = 500)
    }
}

@Composable
private fun Rows(
    items: List<Item>,
    last: Item?,
    list: LazyListState,
    current: FocusRequester,
    focusOn: (Item) -> Modifier,
    onFocused: (Item) -> Unit,
    onItem: (Item) -> Unit,
    onFavourite: (Item) -> Unit,
    programmes: (Item) -> List<Programme>,
    onShown: (List<Item>) -> Unit,
) {
    val now = rememberNow()
    // Once the list has come to rest, and again every so often as programmes end.
    val period = now / (10 * 60_000)
    LaunchedEffect(items, period) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.map { it.index } }.collectLatest { rows ->
            delay(150)
            onShown(rows.mapNotNull(items::getOrNull))
        }
    }

    LazyColumn(
        state = list,
        modifier = Modifier.padding(top = 16.px).focusRestorer(current).focusGroup(),
        contentPadding = PaddingValues(bottom = 54.px),
        verticalArrangement = Arrangement.spacedBy(6.px),
    ) {
        items(items, { it.id }, { "row" }) { item ->
            Pressable(
                onClick = { onItem(item) },
                focusOn(item)
                    .fillMaxWidth()
                    .height(94.px)
                    .onFocusChanged { if (it.isFocused) onFocused(item) },
                onHold = { onFavourite(item) },
                current = item.id == last?.id,
            ) { focused ->
                Row(
                    Modifier.padding(start = 2.px, end = 22.px),
                    horizontalArrangement = Arrangement.spacedBy(20.px),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BigNumber(item.number, 44, 4, Palette.text(focused), Modifier.width(82.px))
                    ChannelLogo(item)
                    Column {
                        Words(item.name, 32, color = Palette.text(focused), weight = 600)
                        programmes(item).on(now)?.let {
                            Words(it.title, 26, color = Palette.quiet(focused))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Posters(
    items: List<Item>,
    grid: LazyGridState,
    current: FocusRequester,
    focusOn: (Item) -> Modifier,
    progress: (Item) -> Progress?,
    onItem: (Item) -> Unit,
) {
    var focused by remember { mutableIntStateOf(0) }
    fun isLaidOut(index: Int) = grid.layoutInfo.visibleItemsInfo.any { it.index == index }
    val top = with(LocalDensity.current) { ABOVE_POSTERS.toPx() }

    CompositionLocalProvider(LocalBringIntoViewSpec provides remember(top) { RowAtTop(top) }) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(COLUMNS),
            state = grid,
            modifier = Modifier
                .focusRestorer(current)
                .focusGroup()
                // With the button held down, focus can catch up with the scrolling. Moving to a row
                // that isn't there yet would land in the first column, so wait for it.
                .onPreviewKeyEvent {
                    val next = when (it.key) {
                        Key.DirectionDown -> focused + COLUMNS
                        Key.DirectionUp -> focused - COLUMNS
                        else -> return@onPreviewKeyEvent false
                    }
                    it.type == KeyEventType.KeyDown && next in items.indices && !isLaidOut(next)
                },
            contentPadding = PaddingValues(
                start = 24.px, end = 60.px, top = ABOVE_POSTERS, bottom = 54.px,
            ),
            horizontalArrangement = Arrangement.spacedBy(34.px),
            verticalArrangement = Arrangement.spacedBy(28.px),
        ) {
            itemsIndexed(
                items,
                key = { _, item -> item.id },
                contentType = { _, _ -> "poster" },
            ) { index, item ->
                PosterCard(
                    item, progress(item), { onItem(item) },
                    focusOn(item).onFocusChanged { if (it.isFocused) focused = index },
                )
            }
        }
    }
}

@Composable
fun PosterCard(
    item: Item,
    progress: Progress?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier.onFocusChanged { focused = it.isFocused }.pressable(onClick)) {
        Poster(
            item,
            Modifier
                .fillMaxWidth()
                .height(342.px)
                .drawBehind {
                    if (!focused) return@drawBehind
                    // A ring of 8 pixels, 6 pixels away from the poster.
                    val out = 10.px.toPx()
                    drawRoundRect(
                        Palette.Focus,
                        Offset(-out, -out),
                        Size(size.width + 2 * out, size.height + 2 * out),
                        CornerRadius(22.px.toPx()),
                        Stroke(8.px.toPx()),
                    )
                }
                .clip(RoundedCornerShape(12.px)),
        )
        // Moves out of the ring's way without changing the height of the row.
        Column(
            Modifier.padding(top = 10.px, bottom = 6.px).offset(y = if (focused) 6.px else 0.px),
            verticalArrangement = Arrangement.spacedBy(2.px),
        ) {
            Words(item.name, 28, weight = if (focused) 700 else 500)
            val left = progress?.takeIf { !it.watched }
            Words(
                when {
                    left != null -> left.left()
                    progress != null -> "Watched"
                    else -> item.year.orEmpty()
                },
                25, color = if (left != null) Palette.Progress else Palette.Quiet,
            )
        }
    }
}

private const val COLUMNS = 5
private val ABOVE_POSTERS = 28.px

/** Keeps the focused row at the top, so that all of the next one is on screen too. */
@OptIn(ExperimentalFoundationApi::class)
private class RowAtTop(private val top: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
        offset - top
}

// Both wait for the item to be laid out before anything asks it to take focus.
suspend fun LazyListState.showItem(index: Int) {
    if (index >= 0 && layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    withFrameNanos { }
}

private suspend fun LazyGridState.showItem(index: Int) {
    if (index >= 0 && layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    withFrameNanos { }
}

