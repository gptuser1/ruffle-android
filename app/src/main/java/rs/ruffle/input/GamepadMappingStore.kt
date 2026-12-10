package rs.ruffle.input

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Stores one [GamepadMapping] per game, keyed by a stable hash of the game's
 * identity (SWF URI or local path). Files live under `filesDir/gamepad/`.
 */
object GamepadMappingStore {

    private fun dir(context: Context): File =
        File(context.filesDir, "gamepad").apply { if (!exists()) mkdirs() }

    /** Stable, filesystem-safe key for a game identity string. */
    private fun keyOf(gameKey: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(gameKey.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun fileFor(context: Context, gameKey: String): File =
        File(dir(context), "${keyOf(gameKey)}.json")

    fun load(context: Context, gameKey: String): GamepadMapping {
        val f = fileFor(context, gameKey)
        if (!f.exists()) return GamepadMapping.DEFAULT
        return try {
            GamepadMapping.fromJson(JSONObject(f.readText()))
        } catch (e: Exception) {
            GamepadMapping.DEFAULT
        }
    }

    fun save(context: Context, gameKey: String, mapping: GamepadMapping) {
        try {
            fileFor(context, gameKey).writeText(mapping.toJson().toString(2))
        } catch (e: Exception) {
            // Best-effort; a failed save just falls back to defaults next launch.
        }
    }
}
