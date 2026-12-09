package rs.ruffle.games

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tiny in-memory cache for catalog covers.
 *
 * Covers are small thumbnails (a few tens of KB), so a bounded LRU map is
 * enough — no image library needed for a grid this size.
 */
object CoverCache {
    private val map = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > 96
    }

    @Synchronized
    fun get(key: String): ImageBitmap? = map[key]

    @Synchronized
    fun put(key: String, value: ImageBitmap) {
        map[key] = value
    }
}

/**
 * Load a remote cover once and remember it for the rest of the session.
 *
 * The composable itself is always called; only the work inside the producer is
 * skipped, so Composable slot order stays stable across recompositions.
 */
@Composable
fun rememberCover(url: String?): ImageBitmap? {
    val state = produceState<ImageBitmap?>(
        initialValue = url?.let { CoverCache.get(it) },
        key1 = url,
    ) {
        if (url.isNullOrBlank()) {
            value = null
            return@produceState
        }
        CoverCache.get(url)?.let {
            value = it
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val conn = SwfResolver.open(url, "https://www.4399.com/")
                SwfResolver.requireOk(conn)
                val bytes = conn.inputStream.use { SwfResolver.readAll(it) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) CoverCache.put(url, loaded)
        value = loaded
    }
    return state.value
}
