package app.dormire.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Covers, fetched once and kept in memory (the newest [MAX]). */
object Images {
    private const val MAX = 400
    private val http = OkHttpClient()
    private val cache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > MAX
    }

    fun cached(url: String): ImageBitmap? = synchronized(cache) { cache[url] }

    suspend fun load(url: String): ImageBitmap? = cached(url) ?: withContext(Dispatchers.IO) {
        runCatching {
            val bytes = http.newCall(Request.Builder().url(url).build()).execute().use { it.body.bytes() }
            org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        }.getOrNull()?.also { img -> synchronized(cache) { cache[url] = img } }
    }
}

/** A cover on a grey square (or a circle, for artists). */
@Composable
fun Cover(url: String?, size: Dp, round: Boolean = false, modifier: Modifier = Modifier) {
    var bitmap by remember(url) { mutableStateOf(url?.let { Images.cached(it) }) }
    LaunchedEffect(url) { if (url != null && bitmap == null) bitmap = Images.load(url) }
    val shape = if (round) CircleShape else RoundedCornerShape(6.dp)
    Box(modifier.size(size).clip(shape).background(Palette.Raised2)) {
        bitmap?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size)) }
    }
}
