package com.iptvconnect.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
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
    onPlay: (fromStart: Boolean) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val canResume = progress != null && !progress.watched

    Row(
        Modifier.fillMaxSize().padding(56.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Poster(film, Modifier.size(220.dp, 330.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(film.name, style = MaterialTheme.typography.headlineMedium, maxLines = 2)
            when (details) {
                is Load.Ready -> {
                    Facts(details.value)
                    details.value.plot?.let {
                        Text(it, maxLines = 8, overflow = TextOverflow.Ellipsis)
                    }
                }
                is Load.Failed -> Text("No description. ${details.error.userMessage()}")
                else -> Text("Loading…")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = { onPlay(false) }, Modifier.focusRequester(first)) {
                    Text(if (canResume) "Resume from ${clock(progress.position)}" else "Play")
                }
                if (canResume) {
                    OutlinedButton(onClick = { onPlay(true) }) { Text("Play from the beginning") }
                }
            }
            if (progress?.watched == true) Text("Watched")
        }
    }
}

@Composable
fun ShowScreen(
    show: Item,
    details: Load<Details>,
    episodes: Browse,
    positions: ListPositions,
    progress: (Item) -> Progress?,
    onSeason: (Category) -> Unit,
    onEpisode: (Item) -> Unit,
    onRetry: () -> Unit,
) {
    var hasFocus by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 40.dp, end = 24.dp, top = 28.dp)
            .onFocusChanged { hasFocus = it.hasFocus },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Poster(show, Modifier.size(80.dp, 120.dp).clip(RoundedCornerShape(6.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(show.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                if (details is Load.Ready) {
                    Facts(details.value)
                    details.value.plot?.let {
                        Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        when (details) {
            is Load.Failed -> Failure(details.error.userMessage(), onRetry)
            is Load.Ready -> {
                val seasons = (episodes.categories as? Load.Ready)?.value.orEmpty()
                if (seasons.isEmpty()) {
                    Message("The provider lists no episodes for this show.")
                } else {
                    Lists(
                        name = "Show ${show.id}",
                        browse = episodes,
                        categories = seasons,
                        positions = positions,
                        screenHasFocus = { hasFocus },
                        onCategory = onSeason,
                        onItem = onEpisode,
                        categoryWidth = 180.dp,
                        mark = { progress(it)?.mark() },
                    )
                }
            }
            else -> Message("Loading…")
        }
    }
}

@Composable
private fun Facts(details: Details) {
    val length = details.minutes?.let { if (it < 60) "$it min" else "${it / 60} h ${it % 60} min" }
    val rating = details.rating?.let { "Rating $it" }
    val facts = listOfNotNull(details.year, length, rating, details.genre)
    if (facts.isNotEmpty()) OneLine(facts.joinToString("  ·  "))
}

private fun Progress.mark(): String =
    if (watched) "✓ Watched" else "${(duration - position + 59_999) / 60_000} min left"

/** 754000 becomes "12:34", and an hour more "1:12:34". */
fun clock(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val short = "%02d:%02d".format(seconds / 60 % 60, seconds % 60)
    return if (seconds >= 3600) "${seconds / 3600}:$short" else short.removePrefix("0")
}
