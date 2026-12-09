package rs.ruffle.games

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Downloads a Flash game and installs it into the library.
 *
 * [download] takes a page URL and resolves it first; [install] takes a known
 * SWF URL and is used by the catalog, where the resolution work was done ahead
 * of time. Both share the same fetch, validate and install path.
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
            install(
                context = context,
                swfUrl = resolved.swfUrl,
                referer = resolved.referer,
                name = resolved.name,
                coverUrl = resolved.coverUrl,
                onStage = onStage,
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun install(
        context: Context,
        swfUrl: String,
        referer: String,
        name: String,
        coverUrl: String?,
        declaredRemotes: List<CatalogRepository.RemoteRef> = emptyList(),
        onStage: (Stage) -> Unit = {},
    ): Result<GamePackage> = withContext(Dispatchers.IO) {
        try {
            onStage(Stage("正在下载 $name", 0.1f))
            val bytes = fetchSwf(swfUrl, referer) { frac ->
                onStage(Stage("正在下载 $name", 0.1f + frac * 0.6f))
            }
            if (!isSwf(bytes)) throw IllegalStateException("下载到的不是有效的 SWF 文件")

            onStage(Stage("正在安装", 0.75f))
            val pkg = GameRepository.importBytes(context, bytes, name, swfUrl)
                ?: throw IllegalStateException("写入游戏目录失败")

            // Loader-style games keep their assets in sibling SWFs and pull them
            // at runtime with loadMovie("game.swf"). Fetch those too, otherwise
            // the game installs and then plays nothing.
            val deps = fetchDependencies(swfUrl, referer, bytes) { done, total ->
                onStage(Stage("正在下载依赖 $done/$total", 0.75f + 0.18f * (done.toFloat() / total)))
            }
            deps.forEach { GameRepository.writeExtra(context, pkg.id, it.path, it.bytes) }

            // Some loaders pull files from absolute URLs at runtime — 4399's ad
            // shell being the usual one. Mirror those too, otherwise the movie
            // sits on its loading frame forever once it has no network.
            val remotes = mirrorRemotes(context, pkg.id, referer, bytes, declaredRemotes) { done, total ->
                onStage(Stage("正在下载远程依赖 $done/$total", 0.93f + 0.05f * (done.toFloat() / total)))
            }
            GameRepository.writeRemotes(context, pkg.id, remotes)

            coverUrl?.let { cover ->
                runCatching {
                    val data = fetchBytes(cover, referer)
                    if (data.isNotEmpty()) GameRepository.saveCoverBytes(context, pkg.id, data)
                }
            }

            onStage(Stage("完成", 1f))
            Result.success(GameRepository.get(context, pkg.id) ?: pkg)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchSwf(swfUrl: String, referer: String, onProgress: (Float) -> Unit): ByteArray {
        val conn = SwfResolver.open(swfUrl, referer)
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

    /** Same as [fetchBytes] but a missing file is expected, not an error. */
    private fun fetchOptional(url: String, referer: String): ByteArray? = try {
        val conn = SwfResolver.open(url, referer)
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            null
        } else {
            conn.inputStream.use { SwfResolver.readAll(it) }
        }
    } catch (e: Exception) {
        null
    }

    private data class Dependency(val path: String, val bytes: ByteArray)

    /**
     * Download the files the movie asks for by absolute URL, so it keeps working
     * with no network. Sources are the index's optional `remotes` list first and
     * the movie's own string table second; anything that fails is remembered as
     * a null path instead of disappearing, so the config screen can say so.
     */
    private fun mirrorRemotes(
        context: Context,
        gameId: String,
        referer: String,
        main: ByteArray,
        declared: List<CatalogRepository.RemoteRef>,
        onProgress: (Int, Int) -> Unit,
    ): List<RemoteMirror> {
        val candidates = LinkedHashMap<String, String>()
        declared.forEach { ref -> candidates[ref.url] = ref.file }
        movieBody(main)?.let { body ->
            for (url in absoluteSwfUrls(body)) {
                if (candidates.size >= MAX_REMOTES) break
                candidates.putIfAbsent(url, url.substringAfterLast('/'))
            }
        }
        if (candidates.isEmpty()) return emptyList()

        val out = ArrayList<RemoteMirror>(candidates.size)
        val used = mutableSetOf<String>()
        candidates.entries.take(MAX_REMOTES).forEachIndexed { index, (url, hint) ->
            onProgress(index, minOf(candidates.size, MAX_REMOTES))
            val name = unusedName(hint.ifBlank { url.substringAfterLast('/') }, url, used)
            val relative = "remotes/$name"
            val data = fetchOptional(url, referer)
            val stored = data != null &&
                data.size <= MAX_REMOTE_BYTES &&
                isSwf(data) &&
                GameRepository.writeExtra(context, gameId, relative, data)
            out += RemoteMirror(url, if (stored) relative else null)
        }
        onProgress(out.size, out.size.coerceAtLeast(1))
        return out
    }

    /** `https://host/path/x.swf` strings an AS3/AS2 movie loads at runtime. */
    private fun absoluteSwfUrls(body: ByteArray): List<String> {
        val out = LinkedHashSet<String>()
        var i = 0
        while (i <= body.size - 13) {
            if (!startsWithHttp(body, i)) {
                i++
                continue
            }
            var end = i
            val limit = minOf(body.size, i + 512)
            while (end < limit && isUrlByte(body[end])) end++
            val text = String(body, i, end - i, Charsets.ISO_8859_1)
            if (text.length > 12 && text.endsWith(".swf", ignoreCase = true)) out += text
            i = if (end > i) end else i + 1
        }
        return out.toList()
    }

    private fun startsWithHttp(body: ByteArray, at: Int): Boolean {
        if (body[at].lowerChar() != 'h') return false
        val rest = if (body[at + 4].lowerChar() == 's') 5 else 4
        return matches(body, at, "http", 4) &&
            at + rest + 3 <= body.size &&
            body[at + rest].toInt().toChar() == ':' &&
            body[at + rest + 1].toInt().toChar() == '/' &&
            body[at + rest + 2].toInt().toChar() == '/'
    }

    private fun matches(body: ByteArray, at: Int, ascii: String, length: Int): Boolean {
        for (k in 0 until length) {
            if (body[at + k].lowerChar() != ascii[k]) return false
        }
        return true
    }

    private fun Byte.lowerChar(): Char = (toInt() and 0xFF).toChar().lowercaseChar()

    /** Characters allowed inside the URL, mirroring [ABSOLUTE_SWF]. */
    private fun isUrlByte(b: Byte): Boolean {
        val c = b.lowerChar()
        return c.isLetterOrDigit() || c in "._~:/?#@!&*+,;=%[]-"
    }

    /** Keep the suggested name, disambiguating with a URL hash on collision. */
    private fun unusedName(hint: String, url: String, used: MutableSet<String>): String {
        val base = safeName(hint)?.substringAfterLast('/')?.takeIf { it.endsWith(".swf", true) }
            ?: "asset.swf"
        if (used.add(base.lowercase())) return base
        val digest = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        val tagged = digest.take(4).joinToString("") { "%02x".format(it) } + "-" + base
        used.add(tagged.lowercase())
        return tagged
    }

    private fun movieBody(swf: ByteArray): ByteArray? {
        if (swf.size < 9) return null
        return when (swf[0].toInt().toChar()) {
            'F' -> swf.copyOfRange(8, swf.size)
            'C' -> inflateTolerant(swf, 8)
            else -> null
        }
    }

    /**
     * Inflate a CWS body, keeping whatever came out.
     *
     * 4399's larger files end without the zlib terminator, which makes
     * `InflaterInputStream.readBytes()` throw and loses the whole body — that is
     * why the ad-shell URL inside 拳王wing could not be found. Inflating by hand
     * keeps the partial output, which is all the string scan needs.
     */
    private fun inflateTolerant(data: ByteArray, offset: Int): ByteArray? {
        val inflater = java.util.zip.Inflater()
        inflater.setInput(data, offset, data.size - offset)
        val out = java.io.ByteArrayOutputStream(data.size)
        val buf = ByteArray(64 * 1024)
        try {
            while (true) {
                val n = try {
                    inflater.inflate(buf)
                } catch (e: java.util.zip.DataFormatException) {
                    break
                }
                if (n > 0) {
                    out.write(buf, 0, n)
                    continue
                }
                // No progress: the stream ended without a terminator, or it
                // needs input we do not have.
                break
            }
        } finally {
            inflater.end()
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /**
     * Find the SWF files a loader movie will ask for and download them next to
     * the main SWF. Names come from the movie's own string table first, then
     * from a short list of conventional names when the movie keeps them out of
     * plain sight (compressed or built at runtime).
     */
    private fun fetchDependencies(
        swfUrl: String,
        referer: String,
        main: ByteArray,
        onProgress: (Int, Int) -> Unit,
    ): List<Dependency> {
        val queue = ArrayDeque<String>()
        val seen = mutableSetOf<String>()

        fun enqueue(ref: String) {
            // Absolute URLs are a different problem: they are not siblings of
            // the main SWF, so they go through the remote mirror instead.
            if (ref.startsWith("//") || ref.contains("://")) return
            val name = safeName(ref) ?: return
            if (name.equals("main.swf", ignoreCase = true)) return
            if (seen.add(name.lowercase())) queue.addLast(ref)
        }

        swfReferences(main).take(MAX_DEPENDENCIES).forEach { enqueue(it) }
        // Some games build the asset name at runtime, so scan nothing and probe
        // the conventional names instead. `as3.swf` is common enough to always try.
        if (queue.isEmpty()) COMMON_DEPENDENCIES.forEach { enqueue(it) }
        enqueue("as3.swf")

        val out = mutableListOf<Dependency>()
        while (queue.isNotEmpty() && out.size < MAX_DEPENDENCIES) {
            onProgress(out.size, MAX_DEPENDENCIES)
            val ref = queue.removeFirst()
            val path = safeName(ref) ?: continue
            val url = runCatching { java.net.URI(swfUrl).resolve(ref).toString() }.getOrNull() ?: continue
            val data = fetchOptional(url, referer) ?: continue
            if (!isSwf(data) || data.size > MAX_DEPENDENCY_BYTES) continue
            out += Dependency(path, data)
            // A dependency can be a loader itself (game.swf -> as3.swf).
            swfReferences(data).take(4).forEach { enqueue(it) }
        }
        onProgress(out.size, MAX_DEPENDENCIES)
        return out
    }

    /**
     * Pull `.swf` file names out of the movie body. CWS is inflated first; ZWS
     * (LZMA) is skipped and falls back to the conventional name list. Scans
     * bytes instead of building a string, because the inflated body can be
     * several times the size of the file.
     */
    private fun swfReferences(swf: ByteArray): List<String> {
        val body = movieBody(swf) ?: return emptyList()
        val out = LinkedHashSet<String>()
        var i = 0
        while (i <= body.size - 4) {
            val isSwf = body[i].toInt().toChar() == '.' &&
                body[i + 1].lowerChar() == 's' &&
                body[i + 2].lowerChar() == 'w' &&
                body[i + 3].lowerChar() == 'f'
            if (!isSwf) {
                i++
                continue
            }
            var start = i
            while (start > 0 && i - start < 64 && isRefByte(body[start - 1])) start--
            if (i > start) {
                out += String(body, start, i + 4 - start, Charsets.ISO_8859_1)
            }
            i += 4
        }
        return out.toList()
    }

    private fun isRefByte(b: Byte): Boolean {
        val c = b.lowerChar()
        return c.isLetterOrDigit() || c in "_\\-./"
    }

    /** Keep the reference as a relative path, dropping anything path-unsafe. */
    private fun safeName(ref: String): String? {
        val clean = ref.replace('\\', '/').trimStart('/')
            .split('/')
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/")
        return clean.takeIf { it.isNotEmpty() && it.length <= 120 }
    }

    private val COMMON_DEPENDENCIES = listOf(
        "game.swf", "as3.swf", "mainload.swf", "loader.swf",
        "load.swf", "index.swf", "start.swf", "preloader.swf",
    )

    private const val MAX_DEPENDENCIES = 8
    private const val MAX_DEPENDENCY_BYTES = 32 * 1024 * 1024

    /** Remote files are small (ad shells, shared skins); a big one is a mistake. */
    private const val MAX_REMOTES = 4
    private const val MAX_REMOTE_BYTES = 8 * 1024 * 1024

    /** SWF files start with FWS (plain), CWS (zlib) or ZWS (LZMA). */
    private fun isSwf(b: ByteArray): Boolean {
        if (b.size < 8) return false
        val magic = b[0].toInt().toChar()
        return (magic == 'F' || magic == 'C' || magic == 'Z') &&
            b[1] == 'W'.code.toByte() && b[2] == 'S'.code.toByte()
    }
}
