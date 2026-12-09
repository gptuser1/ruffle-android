package rs.ruffle.games

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The browsable game catalog.
 *
 * Shipped as an asset so the app works offline on first run, then optionally
 * refreshed from [REMOTE] and cached in filesDir. The catalog only carries page
 * and SWF URLs; nothing is downloaded until the user taps a game.
 */
object CatalogRepository {

    data class Entry(
        val id: String,
        val name: String,
        val swf: String,
        val cover: String?,
        val category: String,
        val page: String?,
    )

    data class Catalog(val games: List<Entry>) {
        val categories: List<String>
            get() = games.map { it.category }.filter { it.isNotEmpty() }.distinct().sorted()
    }

    private const val ASSET = "catalog.json"
    private const val CACHE = "catalog_cache.json"

    /** Hosted copy so the list can grow without shipping a new APK. */
    const val REMOTE =
        "https://raw.githubusercontent.com/gptuser1/ruffle-android/catalog/catalog.json"

    /** Bundled catalog; always available. */
    fun bundled(context: Context): Catalog =
        runCatching {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        }.getOrNull()?.let { parse(it) } ?: Catalog(emptyList())

    /** Last successfully fetched remote catalog, if any. */
    fun cached(context: Context): Catalog? {
        val f = File(context.filesDir, CACHE)
        if (!f.exists()) return null
        return runCatching { parse(f.readText()) }.getOrNull()
    }

    /** Best available list: cached remote beats the bundled copy. */
    fun current(context: Context): Catalog {
        val cached = cached(context)
        val bundled = bundled(context)
        return if (cached != null && cached.games.isNotEmpty()) cached else bundled
    }

    fun saveCache(context: Context, text: String) {
        runCatching { File(context.filesDir, CACHE).writeText(text) }
    }

    /** Fetch the hosted catalog, cache it on success. Returns null on any failure. */
    suspend fun refreshRemote(context: Context): Catalog? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val conn = SwfResolver.open(REMOTE, "https://github.com/")
                SwfResolver.requireOk(conn)
                val text = conn.inputStream.use { SwfResolver.readAll(it) }.toString(Charsets.UTF_8)
                val parsed = parse(text)
                if (parsed != null && parsed.games.isNotEmpty()) {
                    saveCache(context, text)
                    parsed
                } else {
                    null
                }
            }.getOrNull()
        }

    fun parse(text: String): Catalog? = runCatching {
        val root = JSONObject(text)
        val arr: JSONArray = root.optJSONArray("games") ?: return null
        val games = ArrayList<Entry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val swf = o.optString("swf")
            if (swf.isEmpty()) continue
            games.add(
                Entry(
                    id = o.optString("id"),
                    name = o.optString("name").ifBlank { "游戏" },
                    swf = swf,
                    cover = o.optString("cover").takeIf { it.isNotEmpty() && it != "null" },
                    category = o.optString("category"),
                    page = o.optString("page").takeIf { it.isNotEmpty() && it != "null" },
                )
            )
        }
        Catalog(games)
    }.getOrNull()
}
