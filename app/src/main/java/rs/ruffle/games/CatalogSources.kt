package rs.ruffle.games

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * A catalog source: a display name plus the URL of a JSON index.
 *
 * The index format is documented in `docs/catalog-format.md`; any static host
 * works, so a self-hosted library only needs to publish one JSON file.
 */
data class CatalogSource(
    val id: String,
    val name: String,
    val url: String,
    val builtin: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("url", url)
        put("builtin", builtin)
    }

    companion object {
        fun fromJson(o: JSONObject): CatalogSource = CatalogSource(
            id = o.optString("id"),
            name = o.optString("name"),
            url = o.optString("url"),
            builtin = o.optBoolean("builtin"),
        )
    }
}

/** The list of catalog sources: one builtin, plus whatever the user adds. */
object CatalogSources {

    const val BUILTIN_ID = "builtin"

    /** Reads the index bundled in the APK, so a fresh install is never empty. */
    val BUILTIN = CatalogSource(id = BUILTIN_ID, name = "内置清单", url = "", builtin = true)

    private const val DEFAULT_NAME = "Ruffle 清单"

    fun list(context: Context): List<CatalogSource> = listOf(BUILTIN) + custom(context)

    private fun custom(context: Context): List<CatalogSource> {
        val raw = Preferences.sourcesJson(context)
            ?: return seedDefault()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let(CatalogSource::fromJson)
            }.filter { it.url.isNotBlank() }
        }.getOrElse { emptyList() }
    }

    /** First launch: offer the hosted list as a second source so switching works. */
    private fun seedDefault(): List<CatalogSource> {
        val source = CatalogSource(
            id = "src-default",
            name = DEFAULT_NAME,
            url = CatalogRepository.REMOTE,
        )
        return listOf(source)
    }

    fun add(context: Context, name: String, url: String): CatalogSource? {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return null
        val existing = custom(context)
        if (existing.any { it.url == trimmed }) return null
        val source = CatalogSource(
            id = "src-" + System.currentTimeMillis(),
            name = name.trim().ifBlank { trimmed },
            url = trimmed,
        )
        save(context, existing + source)
        return source
    }

    fun remove(context: Context, id: String) {
        save(context, custom(context).filterNot { it.id == id })
        if (Preferences.activeSourceId(context) == id) {
            Preferences.setActiveSourceId(context, BUILTIN_ID)
        }
    }

    /** Rename a source or point it at another index; its id stays stable. */
    fun update(context: Context, id: String, name: String, url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return false
        val sources = custom(context)
        val target = sources.firstOrNull { it.id == id } ?: return false
        if (sources.any { it.id != id && it.url == trimmed }) return false
        save(
            context,
            sources.map {
                if (it.id == id) target.copy(
                    name = name.trim().ifBlank { trimmed },
                    url = trimmed,
                ) else it
            },
        )
        return true
    }

    fun active(context: Context): CatalogSource {
        val id = Preferences.activeSourceId(context)
        return list(context).firstOrNull { it.id == id } ?: BUILTIN
    }

    fun setActive(context: Context, id: String) {
        Preferences.setActiveSourceId(context, id)
    }

    private fun save(context: Context, sources: List<CatalogSource>) {
        val arr = JSONArray()
        sources.forEach { arr.put(it.toJson()) }
        Preferences.setSourcesJson(context, arr.toString())
    }
}
