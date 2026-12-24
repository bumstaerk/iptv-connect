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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.iptvconnect.tv.source.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The channel's logo, or its initials while there is none to show. Always the same size. */
@Composable
fun ChannelLogo(channel: Channel, modifier: Modifier = Modifier, width: Dp = 64.dp) {
    var loaded by remember(channel.logo) { mutableStateOf(false) }
    Box(
        // Mid grey, because logos are drawn for light and for dark backgrounds.
        modifier
            .size(width, width * 0.625f)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF4A5662))
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Text(
                initials(channel.name),
                color = Color.White,
                fontSize = (width.value / 4).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        if (channel.logo != null) {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                imageLoader = Logos.loader(LocalContext.current),
                onSuccess = { loaded = true },
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp),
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

object Logos {
    private var loader: ImageLoader? = null

    @Synchronized
    fun loader(context: Context): ImageLoader = loader ?: ImageLoader.Builder(context.applicationContext)
        .components { add(OkHttpNetworkFetcherFactory()) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(context.applicationContext.cacheDir.resolve("logos"))
                .maxSizeBytes(64L * 1024 * 1024)
                .build()
        }
        .build()
        .also { loader = it }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        loader(context).memoryCache?.clear()
        loader(context).diskCache?.clear()
    }
}
