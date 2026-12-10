package rs.ruffle.games

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Cover images for the catalog, cached in memory and on disk.
 *
 * Disk caching matters here: the grid is rebuilt every time the screen opens,
 * and re-downloading a few dozen thumbnails each visit is wasteful. Files live
 * in `filesDir/cover_cache/` and can be wiped from Settings.
 */
object CoverCache {

    private const val DIR = "cover_cache"

    private val memory = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > 96
    }

    private fun dir(context: Context): File =
        File(context.filesDir, DIR).apply { if (!exists()) mkdirs() }

    private fun file(context: Context, url: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) } + ".img"
        return File(dir(context), name)
    }

    /** Decode from disk if present; null when this cover was never fetched. */
    fun load(context: Context, url: String): ImageBitmap? {
        synchronized(memory) { memory[url] }?.let { return it }
        val f = file(context, url)
        if (!f.exists()) return null
        val bitmap = runCatching {
            BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
        }.getOrNull() ?: return null
        synchronized(memory) { memory[url] = bitmap }
        return bitmap
    }

    fun store(context: Context, url: String, bytes: ByteArray): ImageBitmap? {
        val bitmap = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull() ?: return null
        runCatching { file(context, url).writeBytes(bytes) }
        synchronized(memory) { memory[url] = bitmap }
        return bitmap
    }

    fun sizeBytes(context: Context): Long = dir(context).listFiles().orEmpty().sumOf { it.length() }

    fun clear(context: Context) {
        synchronized(memory) { memory.clear() }
        dir(context).deleteRecursively()
    }
}

/**
 * Load a remote cover once and keep it for later visits.
 *
 * The composable itself is always called; only the work inside the producer is
 * skipped, so Composable slot order stays stable across recompositions.
 */
@Composable
fun rememberCover(url: String?): ImageBitmap? {
    val context = LocalContext.current
    val state = produceState<ImageBitmap?>(
        initialValue = url?.let { CoverCache.load(context, it) },
        key1 = url,
    ) {
        if (url.isNullOrBlank()) {
            value = null
            return@produceState
        }
        CoverCache.load(context, url)?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val conn = SwfResolver.open(url, "https://www.4399.com/")
                SwfResolver.requireOk(conn)
                val bytes = conn.inputStream.use { SwfResolver.readAll(it) }
                CoverCache.store(context, url, bytes)
            }.getOrNull()
        }
    }
    return state.value
}
