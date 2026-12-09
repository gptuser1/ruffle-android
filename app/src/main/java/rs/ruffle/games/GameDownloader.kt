package rs.ruffle.games

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Downloads a Flash game from a page URL and installs it into the library.
 *
 * Two network steps: resolve the page to a real SWF, then fetch that SWF with
 * the page as Referer (4399's CDN rejects requests without it). The optional
 * cover is best-effort: a failure there must not fail the install.
 */
object GameDownloader {

    data class Stage(val label: String, val progress: Float)

    suspend fun download(
        context: Context,
        url: String,
        onStage: (Stage) -> Unit = {},
    ): Result<GamePackage> = withContext(Dispatchers.IO) {
        try {
            onStage(Stage("正在解析页面", 0.05f))
            val resolved = SwfResolver.resolve(url).getOrThrow()

            onStage(Stage("正在下载 ${resolved.name}", 0.1f))
            val bytes = fetchSwf(resolved) { frac ->
                onStage(Stage("正在下载 ${resolved.name}", 0.1f + frac * 0.75f))
            }
            if (!isSwf(bytes)) throw IllegalStateException("下载到的不是有效的 SWF 文件")

            onStage(Stage("正在安装", 0.9f))
            val pkg = GameRepository.importBytes(context, bytes, resolved.name, resolved.swfUrl)
                ?: throw IllegalStateException("写入游戏目录失败")

            resolved.coverUrl?.let { cover ->
                runCatching {
                    val data = fetchBytes(cover, resolved.referer)
                    if (data.isNotEmpty()) GameRepository.saveCoverBytes(context, pkg.id, data)
                }
            }

            onStage(Stage("完成", 1f))
            Result.success(GameRepository.get(context, pkg.id) ?: pkg)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchSwf(resolved: ResolvedSwf, onProgress: (Float) -> Unit): ByteArray {
        val conn = SwfResolver.open(resolved.swfUrl, resolved.referer)
        SwfResolver.requireOk(conn)
        return conn.inputStream.use { input ->
            val total = conn.contentLengthLong
            if (total <= 0) {
                onProgress(0f)
                SwfResolver.readAll(input)
            } else {
                val out = java.io.ByteArrayOutputStream(total.toInt().coerceAtMost(64 * 1024 * 1024))
                val buf = ByteArray(32 * 1024)
                var read = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    read += n
                    onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                }
                out.toByteArray()
            }
        }
    }

    private fun fetchBytes(url: String, referer: String): ByteArray {
        val conn = SwfResolver.open(url, referer)
        return conn.inputStream.use { SwfResolver.readAll(it) }
    }

    /** SWF files start with FWS (plain), CWS (zlib) or ZWS (LZMA). */
    private fun isSwf(b: ByteArray): Boolean {
        if (b.size < 8) return false
        val magic = b[0].toInt().toChar()
        return (magic == 'F' || magic == 'C' || magic == 'Z') &&
            b[1] == 'W'.code.toByte() && b[2] == 'S'.code.toByte()
    }
}
