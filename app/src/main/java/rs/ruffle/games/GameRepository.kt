package rs.ruffle.games

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * Owns the on-disk game library under `filesDir/games/`.
 *
 * Layout per game:
 *   games/<id>/meta.json    - [GamePackage] metadata
 *   games/<id>/main.swf     - the movie to launch
 *   games/<id>/cover.jpg    - optional cover image
 *   games/<id>/saves/       - per-game SharedObject storage
 */
object GameRepository {

    private const val ROOT = "games"
    private const val META = "meta.json"
    private const val SWF = "main.swf"
    private const val COVER = "cover.jpg"

    private fun root(context: Context): File =
        File(context.filesDir, ROOT).apply { if (!exists()) mkdirs() }

    private fun dir(context: Context, id: String): File = File(root(context), id)

    fun swfFile(context: Context, id: String): File = File(dir(context, id), SWF)
    fun coverFile(context: Context, id: String): File = File(dir(context, id), COVER)

    /** Directory Ruffle uses for this game's SharedObjects. */
    fun savesDir(context: Context, id: String): File =
        File(dir(context, id), "saves").apply { if (!exists()) mkdirs() }

    /** All installed games, newest first. */
    fun list(context: Context): List<GamePackage> =
        root(context).listFiles { f -> f.isDirectory && File(f, META).exists() }
            .orEmpty()
            .mapNotNull { readMeta(it) }
            .sortedByDescending { it.createdAt }

    fun get(context: Context, id: String): GamePackage? {
        val f = File(dir(context, id), META)
        return if (f.exists()) readMeta(dir(context, id)) else null
    }

    private fun readMeta(dir: File): GamePackage? = try {
        GamePackage.fromJson(org.json.JSONObject(File(dir, META).readText()))
    } catch (e: Exception) {
        null
    }

    private fun writeMeta(context: Context, pkg: GamePackage) {
        File(dir(context, pkg.id), META).writeText(pkg.toJson().toString(2))
    }

    /**
     * Import a local SWF selected via content://. Copies bytes into a fresh
     * game package. `displayName` is derived by the caller from the picker.
     */
    fun importLocal(context: Context, uri: Uri, displayName: String): GamePackage? {
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } ?: return null

        val id = UUID.randomUUID().toString()
        val gameDir = dir(context, id)
        if (!gameDir.mkdirs()) return null
        return try {
            File(gameDir, SWF).writeBytes(bytes)
            val pkg = GamePackage(
                id = id,
                name = displayName.ifBlank { "Game $id" },
                sourceUrl = null,
                createdAt = System.currentTimeMillis(),
            )
            writeMeta(context, pkg)
            pkg
        } catch (e: Exception) {
            gameDir.deleteRecursively()
            null
        }
    }

    /** Create a package from an already-downloaded SWF (used by the downloader later). */
    fun importBytes(
        context: Context,
        bytes: ByteArray,
        displayName: String,
        sourceUrl: String? = null,
    ): GamePackage? {
        val id = UUID.randomUUID().toString()
        val gameDir = dir(context, id)
        if (!gameDir.mkdirs()) return null
        return try {
            File(gameDir, SWF).writeBytes(bytes)
            val pkg = GamePackage(
                id = id,
                name = displayName.ifBlank { "Game $id" },
                sourceUrl = sourceUrl,
                createdAt = System.currentTimeMillis(),
            )
            writeMeta(context, pkg)
            pkg
        } catch (e: Exception) {
            gameDir.deleteRecursively()
            null
        }
    }

    fun rename(context: Context, id: String, name: String) {
        get(context, id)?.let { writeMeta(context, it.copy(name = name)) }
    }

    fun setCover(context: Context, id: String, uri: Uri): Boolean = try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (bytes != null) {
            File(dir(context, id), COVER).writeBytes(bytes)
            true
        } else false
    } catch (e: Exception) {
        false
    }

    fun hasCover(context: Context, id: String): Boolean = coverFile(context, id).exists()

    /**
     * Write a sibling file inside the package, used for loader-style games that
     * pull their assets with `loadMovie("game.swf")`. Path is flattened to a
     * safe relative name; the main SWF itself can never be overwritten.
     */
    fun writeExtra(context: Context, id: String, relativeName: String, bytes: ByteArray): Boolean {
        val clean = relativeName.replace('\\', '/').trimStart('/')
            .split('/')
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/")
        if (clean.isEmpty() || clean.equals(SWF, ignoreCase = true)) return false
        return try {
            val f = File(dir(context, id), clean)
            f.parentFile?.mkdirs()
            f.writeBytes(bytes)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Files shipped next to the main SWF, for diagnostics and cleanup. */
    fun extraFiles(context: Context, id: String): List<String> {
        val base = dir(context, id)
        return base.listFiles()
            .orEmpty()
            .filter { it.isFile && it.name != SWF && it.name != META && it.name != COVER }
            .map { it.name }
    }

    /** Store cover bytes fetched by the downloader (no content:// involved). */
    fun saveCoverBytes(context: Context, id: String, bytes: ByteArray): Boolean = try {
        File(dir(context, id), COVER).writeBytes(bytes)
        true
    } catch (e: Exception) {
        false
    }

    fun delete(context: Context, id: String) {
        dir(context, id).deleteRecursively()
    }
}
