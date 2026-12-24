package com.iptvconnect.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import coil3.compose.AsyncImage
import com.iptvconnect.tv.Browse
import com.iptvconnect.tv.Load
import com.iptvconnect.tv.data.Progress
import com.iptvconnect.tv.source.Category
import com.iptvconnect.tv.source.Details
import com.iptvconnect.tv.source.Item

/** Can be played straight away: everything but the title and poster may still be loading. */
@Composable
fun FilmScreen(
    film: Item,
    details: Load<Details>,
    progress: Progress?,
    favourite: Boolean,
    onPlay: (fromStart: Boolean) -> Unit,
    onFavourite: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val canResume = progress != null && !progress.watched
    val known = (details as? Load.Ready)?.value

    Box(Modifier.fillMaxSize()) {
        FilmPicture(film, details)
        Column(
            Modifier
                .padding(start = 96.px, top = 54.px, bottom = 54.px)
                .width(640.px)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(28.px, Alignment.CenterVertically),
        ) {
            Title(film.name, 128, 56, 3, Modifier.heightIn(max = 372.px))
            Facts(known ?: Details(), film.year)
            // Whatever room is left, so that the buttons always fit.
            Words(
                when (details) {
                    is Load.Ready -> details.value.plot ?: "No description."
                    is Load.Failed -> "No description. ${details.error.userMessage()}"
                    else -> "Loading…"
                },
                32, Modifier.weight(1f, fill = false), lines = 8, lineHeight = 1.4f,
            )
            if (canResume) {
                Column(Modifier.width(560.px), verticalArrangement = Arrangement.spacedBy(12.px)) {
                    ProgressBar(progress.fraction, 10, Modifier.fillMaxWidth())
                    Words(progress.left(), 28, color = Palette.Progress)
                }
            } else if (progress != null) {
                Words("Watched", 28, color = Palette.Quiet)
            }
            Column(verticalArrangement = Arrangement.spacedBy(16.px)) {
                if (canResume) {
                    BigButton(
                        "Resume from ${clock(progress.position)}", { onPlay(false) },
                        Modifier.focusRequester(first),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
                    if (canResume) BigButton("Start over", { onPlay(true) })
                    else BigButton("Play", { onPlay(false) }, Modifier.focusRequester(first))
                    BigButton(favouriteText(favourite), onFavourite)
                }
            }
        }
    }
}

private fun favouriteText(favourite: Boolean) =
    if (favourite) "Remove favourite" else "Add to favourites"

/** The provider's wide picture behind a slanted edge, or else the poster. */
@Composable
private fun FilmPicture(film: Item, details: Load<Details>) {
    val backdrop = (details as? Load.Ready)?.value?.backdrop
    var broken by remember(backdrop) { mutableStateOf(false) }
    if (backdrop != null && !broken) {
        AsyncImage(
            model = backdrop,
            contentDescription = null,
            imageLoader = Pictures.loader(LocalContext.current),
            onError = { broken = true },
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().drawBehind {
                val edge = Path().apply {
                    lineTo(900.px.toPx(), 0f)
                    lineTo(760.px.toPx(), size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(edge, Palette.Ground)
            },
        )
    } else if (details !is Load.Loading) {
        Box(Modifier.fillMaxSize().padding(start = 900.px), contentAlignment = Alignment.Center) {
            Poster(film, Modifier.size(600.px, 900.px).clip(RoundedCornerShape(16.px)), 80)
        }
    }
}

/** Goes to the right of the menu, which stays on screen. */
@Composable
fun ShowScreen(
    show: Item,
    details: Load<Details>,
    episodes: Browse,
    progress: (Item) -> Progress?,
    favourite: Boolean,
    onSeason: (Category) -> Unit,
    onEpisode: (Item) -> Unit,
    onFavourite: () -> Unit,
    onRetry: () -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.padding(start = 56.px, top = 54.px).width(420.px),
            verticalArrangement = Arrangement.spacedBy(24.px),
        ) {
            Poster(show, Modifier.size(420.px, 630.px).clip(RoundedCornerShape(16.px)), 60)
            if (details is Load.Ready) {
                Facts(details.value, show.year, size = 28)
                details.value.plot?.let { Words(it, 28, lines = 6, lineHeight = 1.4f) }
            }
        }
        Column(Modifier.padding(start = 76.px, top = 54.px).width(1144.px)) {
            Title(show.name, 104, 60, 1, Modifier.height(104.px))
            when (details) {
                is Load.Ready -> Episodes(
                    show, episodes, progress, favourite, onSeason, onEpisode, onFavourite,
                )
                is Load.Failed ->
                    Failure(details.error.userMessage(), onRetry, Modifier.padding(top = 24.px))
                else -> Message("Loading…")
            }
        }
    }
}

@Composable
private fun Episodes(
    show: Item,
    browse: Browse,
    progress: (Item) -> Progress?,
    favourite: Boolean,
    onSeason: (Category) -> Unit,
    onEpisode: (Item) -> Unit,
    onFavourite: () -> Unit,
) {
    val seasons = (browse.categories as? Load.Ready)?.value.orEmpty()
    val list = remember(browse.category) { LazyListState() }
    val tabs = remember { LazyListState() }
    val currentSeason = remember { FocusRequester() }
    val currentEpisode = remember { FocusRequester() }
    val favouriteButton = remember { FocusRequester() }
    var inEpisodes by remember { mutableStateOf(false) }
    // Set when a season is chosen, so focus goes to its episodes once they are on screen.
    var entering by remember { mutableStateOf(browse.category.takeIf { browse.item != null }) }
    var backToSeasons by remember { mutableStateOf(browse.item == null) }

    suspend fun focusOnSeason() {
        val index = seasons.indexOf(browse.category)
        if (index < 0) {
            favouriteButton.requestFocus()
        } else {
            tabs.showItem(index)
            currentSeason.requestFocus()
        }
    }

    LaunchedEffect(entering, browse.category) {
        if (entering == null || entering != browse.category) return@LaunchedEffect
        if (browse.list.isNotEmpty()) {
            list.showItem(browse.list.indexOfFirst { it.id == browse.item?.id }.coerceAtLeast(0))
            currentEpisode.requestFocus()
        }
        entering = null
    }
    BackHandler(enabled = inEpisodes) { backToSeasons = true }
    LaunchedEffect(backToSeasons) {
        if (backToSeasons) {
            focusOnSeason()
            backToSeasons = false
        }
    }

    Row(
        Modifier.padding(top = 24.px).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.px),
    ) {
        LazyRow(
            Modifier
                .weight(1f)
                // Always by way of the open season, wherever focus comes from.
                .focusRestorer(currentSeason)
                .focusGroup(),
            state = tabs,
            horizontalArrangement = Arrangement.spacedBy(10.px),
        ) {
            items(seasons, key = { it.id }) { season ->
                val open = season == browse.category
                Pressable(
                    onClick = {
                        onSeason(season)
                        entering = season
                    },
                    (if (open) Modifier.focusRequester(currentSeason) else Modifier).height(72.px),
                    current = open,
                ) { focused ->
                    Words(
                        season.name, 30, Modifier.padding(horizontal = 30.px),
                        if (open) Palette.text(focused) else Palette.quiet(focused),
                        if (open) 700 else 500,
                    )
                }
            }
        }
        BigButton(
            favouriteText(favourite), onFavourite,
            Modifier.focusRequester(favouriteButton), height = 72,
        )
    }
    if (browse.list.isEmpty()) {
        return Message("The provider lists no episodes for this show.", Modifier.padding(top = 12.px))
    }
    val target = browse.list.firstOrNull { it.id == browse.item?.id } ?: browse.list.first()
    LazyColumn(
        Modifier
            .padding(top = 24.px)
            .onFocusChanged { inEpisodes = it.hasFocus }
            .focusRestorer(currentEpisode)
            .focusGroup(),
        state = list,
        contentPadding = PaddingValues(bottom = 54.px),
        verticalArrangement = Arrangement.spacedBy(10.px),
    ) {
        items(browse.list, key = { it.id }) { episode ->
            EpisodeRow(
                episodeTitle(show.name, episode), episode, progress(episode), { onEpisode(episode) },
                Modifier
                    .then(
                        if (episode === target) Modifier.focusRequester(currentEpisode)
                        else Modifier,
                    )
                    // To the open season, also when that has been scrolled out of sight.
                    .onPreviewKeyEvent {
                        val up = it.key == Key.DirectionUp && episode === browse.list.first()
                        if (up && it.type == KeyEventType.KeyDown) backToSeasons = true
                        up
                    },
            )
        }
    }
}

@Composable
private fun EpisodeRow(
    title: String,
    episode: Item,
    progress: Progress?,
    onClick: () -> Unit,
    modifier: Modifier,
) = Pressable(onClick, modifier.fillMaxWidth().height(100.px), radius = 14) { focused ->
    val watched = progress?.watched == true
    val color = if (watched) Palette.quiet(focused) else Palette.text(focused)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.px, end = 32.px),
        horizontalArrangement = Arrangement.spacedBy(28.px),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BigNumber(episode.number, 64, 2, color, Modifier.width(64.px), weight = 800)
        Words(title, 34, Modifier.weight(1f), color, 600)
        if (progress != null && !watched) {
            ProgressBar(progress.fraction, 10, Modifier.width(180.px), focused)
        }
        Words(
            when {
                watched -> "Watched"
                progress != null -> progress.left()
                else -> episode.minutes?.let(::length).orEmpty()
            },
            28, Modifier.width(170.px),
            if (progress != null && !watched && !focused) Palette.Progress else color,
            align = TextAlign.End,
        )
    }
}

@Composable
private fun Facts(details: Details, year: String?, size: Int = 30) {
    val facts = listOfNotNull(
        details.year ?: year, details.minutes?.let(::length), details.rating?.let { "Rating $it" },
    )
    if (facts.isEmpty() && details.genre == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(if (size < 30) 24.px else 28.px)) {
        facts.forEach { Words(it, size, color = Palette.Quiet) }
        // The only one that can be long.
        details.genre?.let {
            Words(it, size, Modifier.weight(1f, fill = false), Palette.Quiet)
        }
    }
}

private fun length(minutes: Int) =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

fun Progress.left() = "${(duration - position + 59_999) / 60_000} min left"

/** Providers often repeat the show and "S01E02" in front of the title, where the room is needed. */
fun episodeTitle(show: String, episode: Item): String {
    val between = "[\\s\\-–:.|]*"
    val short = episode.name
        .replace(Regex("^" + Regex.escape(show) + "(?![\\p{L}\\p{N}])" + between, RegexOption.IGNORE_CASE), "")
        .replace(Regex("^S\\d+\\s*E\\d+(?!\\d)$between", RegexOption.IGNORE_CASE), "")
    return short.ifBlank { episode.number?.let { "Episode $it" } ?: episode.name }
}

/** 754000 becomes "12:34", and an hour more "1:12:34". */
fun clock(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val short = "%02d:%02d".format(seconds / 60 % 60, seconds % 60)
    return if (seconds >= 3600) "${seconds / 3600}:$short" else short.removePrefix("0")
}
