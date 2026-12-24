package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvconnect.tv.Browse
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Item
import com.iptvconnect.tv.source.Kind

/** Remembers how far every list was scrolled, also while another screen is open. */
class ListPositions {
    private val lists = mutableMapOf<String, LazyListState>()
    private val grids = mutableMapOf<String, LazyGridState>()

    fun list(name: String) = lists.getOrPut(name) { LazyListState() }
    fun grid(name: String) = grids.getOrPut(name) { LazyGridState() }
}

/**
 * Categories (or seasons) next to what is in the open one: rows for channels and episodes, posters
 * for films and shows. [screenHasFocus] tells whether the remote has anything to act on at all.
 */
@Composable
fun Lists(
    name: String,
    browse: Browse,
    categories: List<Category>,
    positions: ListPositions,
    screenHasFocus: () -> Boolean,
    onCategory: (Category) -> Unit,
    onItem: (Item) -> Unit,
    modifier: Modifier = Modifier,
    categoryWidth: Dp = 250.dp,
    mark: (Item) -> String? = { null },
) {
    val categoryList = positions.list(name)
    val itemList = positions.list("$name/${browse.category?.id}")
    val itemGrid = positions.grid("$name/${browse.category?.id}")
    val currentCategory = remember { FocusRequester() }
    val currentItem = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    var inItems by remember { mutableStateOf(false) }
    // Set when a category is chosen, so focus follows once its contents have arrived.
    var enterItems by remember { mutableStateOf(browse.item != null) }
    val focusCategory =
        categories.firstOrNull { it.id == browse.category?.id }?.id ?: categories.first().id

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
                    if (items.value[index].hasPoster) itemGrid.showItem(index)
                    else itemList.showItem(index)
                    currentItem.requestFocus()
                } else if (!screenHasFocus()) {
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

    // A refresh can remove the very row that has focus; don't leave the remote with nowhere to go.
    LaunchedEffect(browse.items, categories) {
        withFrameNanos { }
        if (!screenHasFocus() && !enterItems) focusOnCategory()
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

    Row(modifier) {
        LazyColumn(
            state = categoryList,
            modifier = Modifier
                .width(categoryWidth)
                .fillMaxHeight()
                .focusRestorer(currentCategory)
                .focusGroup(),
            contentPadding = PaddingValues(vertical = 28.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(categories, key = { it.id }) { category ->
                ListItem(
                    selected = category.id == browse.category?.id,
                    onClick = {
                        enterItems = true
                        onCategory(category)
                    },
                    headlineContent = { OneLine(category.name) },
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
                .padding(start = 16.dp)
                .onFocusChanged { inItems = it.hasFocus }
                .focusGroup(),
        ) {
            when (val items = browse.items) {
                Load.Idle -> Message("Choose a category.")
                Load.Loading -> Message("Loading…")
                is Load.Failed -> Column(
                    Modifier.padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(items.error.userMessage())
                    Button(
                        onClick = {
                            browse.category?.let {
                                enterItems = true
                                onCategory(it)
                            }
                        },
                        modifier = Modifier.focusRequester(retry),
                    ) { Text("Try again") }
                }
                is Load.Ready -> if (items.value.isEmpty()) {
                    Message("There is nothing here.")
                } else {
                    val target = items.value.firstOrNull { it.id == browse.item?.id }
                        ?: items.value.first()
                    val focusOn = { item: Item ->
                        if (item === target) Modifier.focusRequester(currentItem) else Modifier
                    }
                    if (target.hasPoster) {
                        Posters(items.value, itemGrid, currentItem, focusOn, onItem)
                    } else {
                        Rows(items.value, browse.item, itemList, currentItem, focusOn, mark, onItem)
                    }
                }
            }
        }
    }
}

private val Item.hasPoster get() = kind == Kind.Film || kind == Kind.Show

@Composable
private fun Rows(
    items: List<Item>,
    last: Item?,
    list: LazyListState,
    current: FocusRequester,
    focusOn: (Item) -> Modifier,
    mark: (Item) -> String?,
    onItem: (Item) -> Unit,
) {
    LazyColumn(
        state = list,
        modifier = Modifier.focusRestorer(current).focusGroup(),
        contentPadding = PaddingValues(vertical = 28.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(items, { it.id }, { "row" }) { item ->
            val marked = mark(item)
            ListItem(
                selected = item.id == last?.id,
                onClick = { onItem(item) },
                headlineContent = { OneLine(item.name) },
                leadingContent = { NumberAndLogo(item) },
                trailingContent = marked?.let { { Text(it) } },
                modifier = focusOn(item),
            )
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
    onItem: (Item) -> Unit,
) {
    var focused by remember { mutableIntStateOf(0) }
    fun isLaidOut(index: Int) = grid.layoutInfo.visibleItemsInfo.any { it.index == index }

    CompositionLocalProvider(LocalBringIntoViewSpec provides KeepNextRowVisible) {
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
            contentPadding = PaddingValues(vertical = 28.dp, horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(
                items,
                key = { _, item -> item.id },
                contentType = { _, _ -> "poster" },
            ) { index, item ->
                Card(
                    onClick = { onItem(item) },
                    modifier = focusOn(item)
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) focused = index },
                ) {
                    Poster(item, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                    Text(
                        item.name,
                        Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private const val COLUMNS = 4

/** Scrolls so that the focused row is in the upper part and the one below it is on screen. */
@OptIn(ExperimentalFoundationApi::class)
private object KeepNextRowVisible : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
        offset - containerSize * 0.15f
}

// Both wait for the item to be laid out before anything asks it to take focus.
private suspend fun LazyListState.showItem(index: Int) {
    if (index >= 0 && layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    withFrameNanos { }
}

private suspend fun LazyGridState.showItem(index: Int) {
    if (index >= 0 && layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    withFrameNanos { }
}

@Composable
private fun NumberAndLogo(item: Item) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            item.number?.toString().orEmpty(),
            Modifier.width(52.dp).padding(end = 10.dp),
            textAlign = TextAlign.End,
            maxLines = 1,
        )
        ChannelLogo(item)
    }
}

@Composable
fun OneLine(text: String) = Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
fun Message(text: String) {
    Text(text, Modifier.padding(28.dp), style = MaterialTheme.typography.bodyLarge)
}
