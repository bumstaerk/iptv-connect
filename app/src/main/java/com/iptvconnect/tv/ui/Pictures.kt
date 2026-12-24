package com.iptvconnect.tv.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import com.iptvconnect.tv.source.Item
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The channel's logo, or its initials while there is none to show. [width] is in design pixels. */
@Composable
fun ChannelLogo(channel: Item, modifier: Modifier = Modifier, width: Int = 84, radius: Int = 8) {
    val colors = Palette.Initials
    Picture(
        url = channel.picture,
        background = Palette.Logo,
        scale = ContentScale.Fit,
        modifier = modifier.size(width.px, (width * 2 / 3).px).clip(RoundedCornerShape(radius.px)),
        padding = (width / 14).px,
    ) {
        Words(
            initials(channel.name), width * 33 / 84,
            color = colors[channel.name.hashCode().mod(colors.size)],
            weight = 800, family = Condensed,
        )
    }
}

/** The poster, or the title while there is none to show. The size comes from [modifier]. */
@Composable
fun Poster(item: Item, modifier: Modifier, titleSize: Int = 34) = Picture(
    url = item.picture,
    background = Palette.Raised,
    scale = ContentScale.Crop,
    modifier = modifier,
) {
    Words(
        item.name, titleSize, Modifier.padding(16.px),
        weight = 800, family = Condensed, lines = 6, lineHeight = 1f, align = TextAlign.Center,
    )
}

@Composable
private fun Picture(
    url: String?,
    background: Color,
    scale: ContentScale,
    modifier: Modifier,
    padding: Dp = 0.dp,
    fallback: @Composable () -> Unit,
) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(
        modifier.background(background).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) fallback()
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                imageLoader = Pictures.loader(LocalContext.current),
                onSuccess = { loaded = true },
                contentScale = scale,
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        }
    }
}

/** "DR 1 HD" becomes "D1", "News" becomes "NE". */
fun initials(name: String): String {
    val words = name.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    return when (words.size) {
        0 -> "TV"
        1 -> words[0].take(2)
        else -> words[0].take(1) + words[1].take(1)
    }.uppercase()
}

object Pictures {
    private var loader: ImageLoader? = null

    @Synchronized
    fun loader(context: Context): ImageLoader = loader ?: ImageLoader.Builder(context.applicationContext)
        .components { add(OkHttpNetworkFetcherFactory()) }
        // Half the memory for pictures without transparency, on a device that has little.
        .allowRgb565(true)
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(context.applicationContext.cacheDir.resolve("logos"))
                .maxSizeBytes(128L * 1024 * 1024)
                .build()
        }
        .build()
        .also { loader = it }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        loader(context).memoryCache?.clear()
        loader(context).diskCache?.clear()
    }
}
