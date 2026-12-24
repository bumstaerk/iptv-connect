package com.iptvconnect.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.iptvconnect.tv.R

/** The design is drawn on 1920 x 1080 pixels; a TV screen is 960 x 540 dp. */
val Int.px: Dp get() = (this / 2f).dp
val Int.pxText: TextUnit get() = (this / 2f).sp

/** Each colour has one job, so a look at the screen tells where the remote is. */
object Palette {
    val Ground = Color(0xFF0C2138)
    /** Buttons, and what is open but doesn't have focus. */
    val Raised = Color(0xFF18344F)
    val Text = Color(0xFFF2F6F9)
    val Quiet = Color(0xFFAFC3D4)
    /** Only for where the remote is. */
    val Focus = Color(0xFF8FD3FF)
    val OnFocus = Color(0xFF08182A)
    /** Only for how far something has come. */
    val Progress = Color(0xFFFFC46B)
    val Track = Color(0xFF36546F)
    val TrackOnFocus = Color(0xFF6DAFD8)
    /** Behind channel logos, with a colour for the initials of a channel without one. */
    val Logo = Color(0xFFF2F6F9)
    val Initials = listOf(
        0xFFB3261E, 0xFF1F5FA8, 0xFF1B6B4A, 0xFF7A3E9D, 0xFF0B6E7F,
        0xFFA6460F, 0xFF1F2F86, 0xFF8C1D4F, 0xFF33521C,
    ).map { Color(it) }

    fun text(focused: Boolean) = if (focused) OnFocus else Text
    fun quiet(focused: Boolean) = if (focused) OnFocus else Quiet
}

private fun family(file: Int) = FontFamily(
    listOf(400, 500, 600, 700, 800).map {
        Font(
            file, FontWeight(it),
            variationSettings = FontVariation.Settings(FontVariation.weight(it)),
        )
    },
)

val Sans = family(R.font.sofia_sans)
val Condensed = family(R.font.sofia_sans_condensed)

/** Text in the size the design gives it. Too long for [lines], it ends in an ellipsis. */
@Composable
fun Words(
    text: String,
    size: Int,
    modifier: Modifier = Modifier,
    color: Color = Palette.Text,
    weight: Int = 400,
    family: FontFamily = Sans,
    lines: Int = 1,
    lineHeight: Float = 1.25f,
    align: TextAlign? = null,
    spacing: Float = 0f,
) = Text(
    text,
    modifier,
    color = color,
    fontSize = size.pxText,
    fontWeight = FontWeight(weight),
    fontFamily = family,
    lineHeight = lineHeight.em,
    textAlign = align,
    maxLines = lines,
    overflow = TextOverflow.Ellipsis,
    letterSpacing = spacing.em,
    style = TextStyle(lineHeightStyle = ExactLines),
)

/** Lines exactly as high as asked for, also when that is less than the font would take. */
private val ExactLines =
    LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** A large title that gets smaller, down to [smallest], before it is cut off. */
@Composable
fun Title(text: String, size: Int, smallest: Int, lines: Int, modifier: Modifier = Modifier) =
    BasicText(
        text,
        modifier,
        style = TextStyle(
            color = Palette.Text,
            fontFamily = Condensed,
            fontWeight = FontWeight(800),
            lineHeight = 0.95.em,
            letterSpacing = (-0.01).em,
            lineHeightStyle = ExactLines,
        ),
        overflow = TextOverflow.Ellipsis,
        maxLines = lines,
        autoSize = TextAutoSize.StepBased(smallest.pxText, size.pxText, 2.sp),
    )

/** A channel or episode number; one with more than [digits] digits is drawn smaller to fit. */
@Composable
fun BigNumber(
    number: Int?,
    size: Int,
    digits: Int,
    color: Color,
    modifier: Modifier = Modifier,
    weight: Int = 700,
    lineHeight: Float = 1f,
) {
    val text = number?.toString().orEmpty()
    val fitting = if (text.length > digits) size * digits / text.length else size
    Words(
        text, fitting,
        // The font itself is higher than that, but digits have nothing below the line.
        if (lineHeight < 1f) {
            modifier.height((fitting * lineHeight / 2).dp).wrapContentHeight(unbounded = true)
        } else {
            modifier
        },
        color, weight, Condensed,
        lineHeight = lineHeight, align = TextAlign.End, spacing = -0.02f,
    )
}

/** OK chooses; keeping it down does [onHold], if there is one. */
@Composable
fun Modifier.pressable(
    onClick: () -> Unit,
    onHold: (() -> Unit)? = null,
    enabled: Boolean = true,
): Modifier {
    // When holding OK removes a row, the same press must not go on to the row that takes its place.
    var pressedHere by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { if (!it.isFocused) pressedHere = false }
        .onPreviewKeyEvent {
            if (it.key != Key.DirectionCenter && it.key != Key.Enter && it.key != Key.NumPadEnter) {
                return@onPreviewKeyEvent false
            }
            if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) pressedHere = true
            val foreign = !pressedHere
            if (it.type == KeyEventType.KeyUp) pressedHere = false
            foreign
        }
        // Otherwise Android's touch mode, which a mouse can switch on, takes the focus away.
        .focusProperties { canFocus = enabled }
        .combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            enabled = enabled,
            onLongClick = onHold,
            onClick = onClick,
        )
}

/** Anything the remote can stop at, except posters: filled with the focus colour when it does. */
@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onHold: (() -> Unit)? = null,
    current: Boolean = false,
    enabled: Boolean = true,
    radius: Int = 12,
    resting: Color = Color.Transparent,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val color = when {
        focused -> Palette.Focus
        current -> Palette.Raised
        else -> resting
    }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .background(color, RoundedCornerShape(radius.px))
            .semantics { selected = current }
            .pressable(onClick, onHold, enabled),
        contentAlignment = Alignment.CenterStart,
    ) { content(focused) }
}

@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Int = 84,
) = Pressable(
    onClick, modifier.height(height.px), enabled = enabled, radius = 14, resting = Palette.Raised,
) { focused ->
    Words(
        text, if (height < 84) 30 else 32, Modifier.padding(horizontal = 36.px),
        Palette.text(focused), 700,
    )
}

@Composable
fun ProgressBar(fraction: Float, height: Int, modifier: Modifier = Modifier, focused: Boolean = false) {
    val shape = RoundedCornerShape((height / 2f / 2f).dp)
    Box(
        modifier
            .height(height.px)
            .background(if (focused) Palette.TrackOnFocus else Palette.Track, shape),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(if (focused) Palette.OnFocus else Palette.Progress, shape),
        )
    }
}
