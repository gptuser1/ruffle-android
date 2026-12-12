package rs.ruffle.saves

import java.io.File
import java.io.IOException

/** A .sol file inside a game's save directory. */
class SaveEntry(
    val file: File,
    val relativePath: String,
    val size: Long,
    val modified: Long,
)

/**
 * Lists and edits the SharedObject files Ruffle keeps under a game's `saves/`
 * directory. Writes are atomic (temp file then rename) and the previous file
 * is kept next to it with a `.bak` suffix, so a bad edit can be undone.
 */
object SaveStore {

    private const val EXTENSION = ".sol"
    private const val BACKUP_SUFFIX = ".bak"

    /**
     * Ruffle does not drop movies' objects directly into the directory it is
     * given: it mirrors the movie URL as `<host>/<path>/<name>.sol`, so an
     * installed game ends up under
     * `localhost/storage/emulated/0/Android/data/<pkg>/files/games/<id>/main.swf/`.
     * The limit only guards against runaway trees.
     */
    private const val MAX_DEPTH = 32
    private const val MAX_BYTES = 4L * 1024 * 1024

    fun list(directory: File): List<SaveEntry> {
        val entries = ArrayList<SaveEntry>()

        fun walk(current: File, prefix: String, depth: Int) {
            if (depth > MAX_DEPTH) return
            current.listFiles().orEmpty().forEach { child ->
                val relative = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                if (child.isDirectory) {
                    walk(child, relative, depth + 1)
                } else if (child.name.endsWith(EXTENSION, ignoreCase = true)) {
                    entries.add(SaveEntry(child, relative, child.length(), child.lastModified()))
                }
            }
        }

        walk(directory, "", 0)
        return entries.sortedBy { it.relativePath.lowercase() }
    }

    /** Resolves a relative path from [list], rejecting anything outside [directory]. */
    fun resolve(directory: File, relativePath: String): File? = runCatching {
        val base = directory.canonicalFile
        val target = File(directory, relativePath).canonicalFile
        if (target.path == base.path || !target.path.startsWith(base.path + File.separator)) {
            null
        } else {
            target
        }
    }.getOrNull()

    fun read(file: File): ByteArray {
        if (file.length() > MAX_BYTES) throw IOException("存档超过 4 MB，暂不支持编辑")
        return file.readBytes()
    }

    fun backupFile(file: File): File = File(file.path + BACKUP_SUFFIX)

    fun hasBackup(file: File): Boolean = backupFile(file).isFile

    fun save(file: File, bytes: ByteArray): Result<Unit> = runCatching {
        val backup = backupFile(file)
        if (file.isFile) {
            val backupTemp = File(backup.path + ".tmp")
            file.copyTo(backupTemp, overwrite = true)
            if (!backupTemp.renameTo(backup)) throw IOException("无法备份原存档")
        }
        val temp = File(file.path + ".tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) throw IOException("无法写入存档")
    }

    fun restore(file: File): Result<Unit> = runCatching {
        val backup = backupFile(file)
        if (!backup.isFile) throw IOException("没有可恢复的备份")
        val temp = File(file.path + ".tmp")
        backup.copyTo(temp, overwrite = true)
        if (!temp.renameTo(file)) throw IOException("无法恢复存档")
    }
}
