package com.iptvconnect.tv.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.iptvconnect.tv.source.Programme
import java.util.Date
import kotlinx.coroutines.delay

/** The time, for what is on now: exact enough for minutes. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

fun List<Programme>.on(now: Long) = firstOrNull { now in it.start until it.end }

fun List<Programme>.after(now: Long) = filter { it.start > now }.take(2)

fun timeOfDay(context: Context, millis: Long): String =
    DateFormat.getTimeFormat(context).format(Date(millis))

/** The bar, the times and how long is left of a programme that is on. */
@Composable
fun ProgrammeProgress(programme: Programme, now: Long, focused: Boolean, height: Int, size: Int) {
    val context = LocalContext.current
    val length = programme.end - programme.start
    val left = (programme.end - now + 59_999) / 60_000
    val color = if (focused) Palette.OnFocus else Palette.Quiet
    ProgressBar((now - programme.start).toFloat() / length, height, Modifier.fillMaxWidth(), focused)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Words(
            "${timeOfDay(context, programme.start)} to ${timeOfDay(context, programme.end)}",
            size, color = color,
        )
        Words("$left min left", size, color = color)
    }
}

/** What comes after, with the times in a column of their own. */
@Composable
fun NextProgrammes(programmes: List<Programme>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.px)) {
        programmes.forEach {
            Row {
                Words(
                    timeOfDay(context, it.start), 30,
                    // Wide enough for "8:50 PM" where the TV writes it that way.
                    if (DateFormat.is24HourFormat(context)) Modifier.width(96.px)
                    else Modifier.width(140.px),
                    Palette.Quiet,
                )
                Words(it.title, 30)
            }
        }
    }
}
