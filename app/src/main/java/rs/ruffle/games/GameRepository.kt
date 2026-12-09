package rs.ruffle.games

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * Owns the on-disk game library under `<storage>/games/`.
 *
 * Storage is either app-private internal storage or the app-specific external
 * directory (`Android/data/<package>/files`). Both are plain filesystem paths,
 * which matters because games are launched as `file://` so relative movie loads
 * resolve; a SAF tree cannot provide that.
 *
 * Layout per game:
 *   games/<id>/meta.json    - [GamePackage] metadata
 *   games/<id>/main.swf     - the movie to launch
 *   games/<id>/cover.jpg    - optional cover image
 *   games/<id>/saves/       - per-game SharedObject storage
 *   games/<id>/remotes/     - runtime dependencies mirrored from absolute URLs
 *   games/<id>/remotes.txt  - `url<TAB>relative path` map read by the native
 *                             navigator; a `-` path means the fetch failed
 */
object GameRepository {

    private const val ROOT = "games"
    private const val META = "meta.json"
    private const val SWF = "main.swf"
    private const val COVER = "cover.jpg"
    private const val REMOTES = "remotes.txt"

    /** Base directory for the current storage choice, never null. */
    fun baseDir(context: Context): File {
        val external = context.getExternalFilesDir(null)
        return if (Preferences.storage(context) == Preferences.STORAGE_EXTERNAL && external != null) {
            external
        } else {
            context.filesDir
        }
    }

    fun root(context: Context): File =
        File(baseDir(context), ROOT).apply { if (!exists()) mkdirs() }

    /** True when games live outside the private data directory. */
    fun isExternal(context: Context): Boolean =
        baseDir(context) != context.filesDir

    /**
     * Builds before the external-storage default kept the library in private
     * storage. On the first run after upgrading, copy it across and drop the old
     * copy. Runs once: after a choice is recorded this returns immediately.
     */
    fun migrateLegacy(context: Context) {
        if (Preferences.hasStorageChoice(context)) return
        val externalBase = context.getExternalFilesDir(null)
        val internalRoot = File(context.filesDir, ROOT)
        if (externalBase == null) {
            Preferences.setStorage(context, Preferences.STORAGE_INTERNAL)
            return
        }
        if (!internalRoot.exists() || internalRoot.listFiles().isNullOrEmpty()) {
            Preferences.setStorage(context, Preferences.STORAGE_EXTERNAL)
            return
        }
        runCatching {
            val target = File(externalBase, ROOT)
            target.mkdirs()
            internalRoot.listFiles().orEmpty().forEach { child ->
                val dest = File(target, child.name)
                if (dest.exists()) dest.deleteRecursively()
                if (!child.copyRecursively(dest, overwrite = true)) {
                    throw IllegalStateException("复制 ${child.name} 失败")
                }
            }
            // Only drop the private copy after every game made it across.
            internalRoot.deleteRecursively()
            Preferences.setStorage(context, Preferences.STORAGE_EXTERNAL)
        }.onFailure {
            Preferences.setStorage(context, Preferences.STORAGE_INTERNAL)
        }
    }

    /**
     * Move the whole library to the other storage location. Copies first and
     * only deletes the source once every game is in place, so a failure leaves
     * the library where it was.
     */
    fun relocate(context: Context, target: Int): Result<Unit> = runCatching {
        val from = File(if (target == Preferences.STORAGE_EXTERNAL) context.filesDir
        else context.getExternalFilesDir(null) ?: context.filesDir, ROOT)
        val toBase = if (target == Preferences.STORAGE_EXTERNAL) {
            context.getExternalFilesDir(null) ?: throw IllegalStateException("外部存储不可用")
        } else {
            context.filesDir
        }
        val to = File(toBase, ROOT)
        if (from.absolutePath == to.absolutePath) {
            Preferences.setStorage(context, target)
            return@runCatching
        }
        if (from.exists()) {
            to.mkdirs()
            from.listFiles().orEmpty().forEach { child ->
                val dest = File(to, child.name)
                if (dest.exists()) dest.deleteRecursively()
                if (!child.copyRecursively(dest, overwrite = true)) {
                    throw IllegalStateException("复制 ${child.name} 失败")
                }
            }
            // Everything is copied; drop the old copy only now.
            from.deleteRecursively()
        } else {
            to.mkdirs()
        }
        Preferences.setStorage(context, target)
    }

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

    /**
     * Record which absolute URLs the game's movie asks for at runtime together
     * with the local file that answers them. The native navigator reads this to
     * serve them from disk instead of the network.
     */
    fun writeRemotes(context: Context, id: String, remotes: List<RemoteMirror>) {
        if (remotes.isEmpty()) return
        val text = buildString {
            remotes.forEach { append(it.url).append('\t').append(it.path ?: "-").append('\n') }
        }
        runCatching { File(dir(context, id), REMOTES).writeText(text) }
    }

    fun readRemotes(context: Context, id: String): List<RemoteMirror> {
        val f = File(dir(context, id), REMOTES)
        if (!f.exists()) return emptyList()
        return runCatching {
            f.readLines().mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@mapNotNull null
                val url = line.substring(0, tab).trim()
                val path = line.substring(tab + 1).trim()
                if (url.isEmpty()) null else RemoteMirror(url, path.takeIf { it.isNotEmpty() && it != "-" })
            }
        }.getOrElse { emptyList() }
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
