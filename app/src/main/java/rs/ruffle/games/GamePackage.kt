package rs.ruffle.games

import org.json.JSONObject

/**
 * Metadata for one installed game. Each game lives in its own directory under
 * `filesDir/games/<id>/` with a `meta.json`, the main SWF, an optional cover and
 * a private `saves/` directory.
 */
data class GamePackage(
    val id: String,
    val name: String,
    val sourceUrl: String?,
    val createdAt: Long,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("sourceUrl", sourceUrl ?: JSONObject.NULL)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject): GamePackage = GamePackage(
            id = o.optString("id"),
            name = o.optString("name"),
            sourceUrl = o.optString("sourceUrl").takeIf { it.isNotEmpty() && it != "null" },
            createdAt = o.optLong("createdAt"),
        )
    }
}
