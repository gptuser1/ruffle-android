package rs.ruffle.games

import android.content.Context
import android.content.SharedPreferences

/** Lightweight app settings, stored in SharedPreferences. */
object Preferences {
    private const val NAME = "ruffle_settings"
    private const val KEY_ORIENTATION = "orientation"
    private const val KEY_SOURCES = "catalog_sources"
    private const val KEY_ACTIVE_SOURCE = "catalog_active_source"
    private const val KEY_STORAGE = "storage_location"

    /** 0 = app-private internal storage, 1 = app-specific external storage. */
    const val STORAGE_INTERNAL = 0
    const val STORAGE_EXTERNAL = 1

    /** 0 = follow system, 1 = landscape, 2 = portrait. */
    const val ORIENTATION_SYSTEM = 0
    const val ORIENTATION_LANDSCAPE = 1
    const val ORIENTATION_PORTRAIT = 2

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun orientation(context: Context): Int =
        prefs(context).getInt(KEY_ORIENTATION, ORIENTATION_SYSTEM)

    fun setOrientation(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_ORIENTATION, value).apply()
    }

    /** Raw JSON for the user's catalog sources; [CatalogSources] owns the shape. */
    fun sourcesJson(context: Context): String? = prefs(context).getString(KEY_SOURCES, null)

    fun setSourcesJson(context: Context, value: String) {
        prefs(context).edit().putString(KEY_SOURCES, value).apply()
    }

    fun activeSourceId(context: Context): String? =
        prefs(context).getString(KEY_ACTIVE_SOURCE, null)

    fun setActiveSourceId(context: Context, id: String) {
        prefs(context).edit().putString(KEY_ACTIVE_SOURCE, id).apply()
    }

    fun storage(context: Context): Int =
        prefs(context).getInt(KEY_STORAGE, STORAGE_INTERNAL)

    fun setStorage(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_STORAGE, value).apply()
    }
}
