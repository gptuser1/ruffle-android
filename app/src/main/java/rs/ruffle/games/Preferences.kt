package rs.ruffle.games

import android.content.Context
import android.content.SharedPreferences

/** Lightweight app settings, stored in SharedPreferences. */
object Preferences {
    private const val NAME = "ruffle_settings"
    private const val KEY_ORIENTATION = "orientation"
    private const val KEY_FULLSCREEN = "fullscreen"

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

    fun fullscreen(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FULLSCREEN, true)

    fun setFullscreen(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_FULLSCREEN, value).apply()
    }
}
