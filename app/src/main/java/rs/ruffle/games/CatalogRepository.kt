package rs.ruffle.games

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * A browsable game catalog, loaded from one [CatalogSource].
 *
 * Each source is a static JSON index (see `docs/catalog-format.md`). The builtin
 * source reads the copy bundled in the APK; every other source is fetched once
 * and cached per URL, so switching back and forth stays offline-friendly.
 */
object CatalogRepository {

    /**
     * A file the movie fetches from an absolute URL at runtime (an ad shell, a
     * shared asset). The index may declare them so a self hosted library can
     * point at games whose loader builds URLs at runtime; [file] is the name it
     * is stored under next to the main SWF.
     */
    data class RemoteRef(val url: String, val file: String)

    data class Entry(
        val id: String,
        val name: String,
        val swf: String,
        val cover: String?,
        val category: String,
        val page: String?,
        val remotes: List<RemoteRef> = emptyList(),
    )

    data class Catalog(val games: List<Entry>) {
        val categories: List<String>
            get() = games.map { it.category }.filter { it.isNotEmpty() }.distinct().sorted()
    }

    private const val ASSET = "catalog.json"

    /** Hosted copy of the built-in list, used as the default extra source. */
    const val REMOTE =
        "https://raw.githubusercontent.com/gptuser1/ruffle-android/catalog/catalog.json"

    /** Bundled catalog; always available. */
    fun bundled(context: Context): Catalog =
        runCatching {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        }.getOrNull()?.let { parse(it) } ?: Catalog(emptyList())

    private fun cacheFile(context: Context, source: CatalogSource): File =
        File(context.filesDir, "catalog_${hash(source.url)}.json")

    private fun hash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun cachedFile(context: Context): List<File> =
        context.filesDir.listFiles { f -> f.name.startsWith("catalog_") && f.name.endsWith(".json") }
            ?.toList()
            .orEmpty()

    /** Last successfully fetched copy of [source], if any. */
    fun cached(context: Context, source: CatalogSource): Catalog? {
        if (source.builtin) return null
        val f = cacheFile(context, source)
        if (!f.exists()) return null
        return runCatching { parse(f.readText()) }.getOrNull()
    }

    /** What the UI should show right now: bundled, or the cached remote copy. */
    fun load(context: Context, source: CatalogSource): Catalog? =
        if (source.builtin) bundled(context).takeIf { it.games.isNotEmpty() }
        else cached(context, source)

    /** Fetch [source] and cache it on success. Returns null on any failure. */
    suspend fun refresh(context: Context, source: CatalogSource): Catalog? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (source.builtin) return@withContext bundled(context)
            runCatching {
                val conn = SwfResolver.open(source.url, "https://github.com/")
                SwfResolver.requireOk(conn)
                val text = conn.inputStream.use { SwfResolver.readAll(it) }
                    .toString(Charsets.UTF_8)
                val parsed = parse(text) ?: return@runCatching null
                if (parsed.games.isEmpty()) return@runCatching null
                cacheFile(context, source).writeText(text)
                parsed
            }.getOrNull()
        }

    /** How many bytes the cached indexes take, for the settings screen. */
    fun cacheSize(context: Context): Long = cachedFile(context).sumOf { it.length() }

    fun clearCache(context: Context) {
        cachedFile(context).forEach { it.delete() }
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
                    remotes = parseRemotes(o.optJSONArray("remotes")),
                )
            )
        }
        Catalog(games)
    }.getOrNull()

    /**
     * Parses the optional `remotes` list. Entries may be objects
     * `{"url": "...", "file": "x.swf"}` or bare URL strings.
     */
    private fun parseRemotes(arr: JSONArray?): List<RemoteRef> {
        if (arr == null) return emptyList()
        val out = ArrayList<RemoteRef>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            val url = (o?.optString("url") ?: arr.optString(i)).trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val file = o?.optString("file").orEmpty().trim()
                .ifBlank { url.substringAfterLast('/') }
            out += RemoteRef(url, file)
        }
        return out
    }
}
