package com.iptvconnect.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.iptvconnect.tv.source.Section

/**
 * The strip at the far left. [currentSection] is given to the open section, for focus; with no
 * [section] open, the search is.
 */
@Composable
fun Menu(
    sections: List<Section>,
    section: Section?,
    currentSection: FocusRequester,
    onSection: (Section) -> Unit,
    onAccount: () -> Unit,
    onSearch: () -> Unit,
) {
    Column(
        Modifier
            .padding(start = 40.px, top = 54.px, bottom = 54.px)
            .width(128.px)
            .fillMaxHeight()
            .focusRestorer(currentSection)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(14.px),
    ) {
        MenuItem(
            "Search", searchIcon, section == null, onSearch,
            if (section == null) Modifier.focusRequester(currentSection) else Modifier,
        )
        sections.forEach {
            val open = it == section
            MenuItem(
                it.title, it.icon, open, { onSection(it) },
                if (open) Modifier.focusRequester(currentSection) else Modifier,
            )
        }
        Spacer(Modifier.weight(1f))
        MenuItem("Account", accountIcon, false, onAccount)
    }
}

@Composable
private fun MenuItem(
    title: String,
    icon: ImageVector,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = Pressable(
    onClick, modifier.fillMaxWidth().height(108.px), current = open, radius = 14,
) { focused ->
    val color = if (open) Palette.text(focused) else Palette.quiet(focused)
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.px),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(icon, null, Modifier.size(44.px), colorFilter = ColorFilter.tint(color))
        Words(title, 25, color = color, weight = if (open) 700 else 600)
    }
}

val Section.title
    get() = when (this) {
        Section.Live -> "Live TV"
        Section.Films -> "Films"
        Section.Shows -> "TV shows"
    }

private val Section.icon
    get() = when (this) {
        Section.Live -> liveIcon
        Section.Films -> filmsIcon
        Section.Shows -> showsIcon
    }

private fun icon(lines: String) = ImageVector.Builder(
    defaultWidth = 22.dp, defaultHeight = 22.dp, viewportWidth = 40f, viewportHeight = 40f,
).addPath(
    pathData = addPathNodes(lines),
    stroke = SolidColor(Color.White),
    strokeLineWidth = 3f,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
).build()

private fun box(x: Int, y: Int, width: Int, height: Int) =
    "M${x + 3} ${y}h${width - 6}a3 3 0 0 1 3 3v${height - 6}a3 3 0 0 1 -3 3h-${width - 6}" +
        "a3 3 0 0 1 -3 -3v-${height - 6}a3 3 0 0 1 3 -3z "

private val searchIcon = icon("M7 18a11 11 0 1 0 22 0a11 11 0 1 0 -22 0z M26 26L36 36")
private val liveIcon = icon(box(4, 9, 32, 21) + "M13 36H27")
private val filmsIcon = icon(box(5, 7, 30, 26) + "M12 7V33M28 7V33M5 20H12M28 20H35")
private val showsIcon = icon(box(4, 15, 32, 20) + "M8 9H32M12 3H28")
private val accountIcon =
    icon("M13 13a7 7 0 1 0 14 0a7 7 0 1 0 -14 0z M6 35C6 26 13 24 20 24C27 24 34 26 34 35")
