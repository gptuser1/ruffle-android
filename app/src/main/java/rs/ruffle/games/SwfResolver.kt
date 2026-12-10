package rs.ruffle.games

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** A page that has been resolved down to a concrete, downloadable SWF. */
data class ResolvedSwf(
    val name: String,
    val swfUrl: String,
    val referer: String,
    val coverUrl: String?,
)

/** Thrown when a page loads fine but is not a Flash game any more. */
class NotAFlashGameException(message: String) : Exception(message)

/**
 * Turns a game page URL into a direct SWF URL.
 *
 * Most Chinese game portals stopped serving `.swf` from their HTML years ago, but
 * the old Flash pages still carry the path in a JS variable. 4399 is the main
 * target: `_strGamePath="/upload_swf/ftp/.../x.swf"` is served from
 * `https://sda.4399.com/4399swf` and needs the page URL as Referer.
 *
 * The resolver is intentionally heuristic and ordered from most to least
 * specific, so a plain `.swf` link still works by matching the last rule.
 */
object SwfResolver {

    const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private const val SDA_PREFIX = "https://sda.4399.com/4399swf"

    private val GAME_PATH = Regex("""_strGamePath\s*=\s*["']([^"']+\.swf[^"']*)["']""", RegexOption.IGNORE_CASE)
    private val SDA_SRC = Regex("""["'](//sda\.4399\.com/[^"']+\.swf[^"']*)["']""", RegexOption.IGNORE_CASE)
    private val ABS_SWF = Regex("""(https?://[^"'\s<>]+\.swf)""", RegexOption.IGNORE_CASE)

    private val GAME_TITLE = Regex("""game_title\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val HTML_TITLE = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    // Content-Type 常是裸 "text/html"（无 charset），此时从页面自己的 meta 声明取编码：
    // 4399 写 <meta http-equiv=... content="text/html; charset=GB2312">，flash.homes 写
    // <meta charset="utf-8">。两种写法都要覆盖。
    private val META_CHARSET = Regex(
        """<meta[^>]*?(?:charset\s*=\s*["']?([A-Za-z0-9_\-]+)|content\s*=\s*["'][^"']*charset\s*=\s*([A-Za-z0-9_\-]+))""",
        RegexOption.IGNORE_CASE,
    )
    private val OG_IMAGE = Regex(
        """<meta[^>]+(?:property|name)=["']og:image["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val PAGE_IMG = Regex("""<img[^>]+src=["'](//[^"']*5054399[^"']*\.(?:jpg|jpeg|png))["']""", RegexOption.IGNORE_CASE)

    /** Resolve a URL the user pasted. Blocking; call from an IO dispatcher. */
    fun resolve(input: String): Result<ResolvedSwf> = try {
        val raw = input.trim()
        if (raw.isEmpty()) throw IllegalArgumentException("链接为空")
        val pageUrl = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"

        // A direct SWF link needs no page parsing.
        if (pageUrl.contains(".swf", ignoreCase = true) && !pageUrl.contains("4399.com/flash")) {
            return Result.success(
                ResolvedSwf(
                    name = nameFromUrl(pageUrl),
                    swfUrl = pageUrl,
                    referer = if (pageUrl.contains("4399.com")) "https://www.4399.com/" else pageUrl,
                    coverUrl = null,
                )
            )
        }

        val body = fetchText(pageUrl, pageUrl)
        val swfUrl = findSwf(body)
            ?: throw NotAFlashGameException(
                "这个页面里没有找到 Flash 文件，可能已经改成 HTML5 版本了。"
            )

        Result.success(
            ResolvedSwf(
                name = findName(body) ?: nameFromUrl(pageUrl),
                swfUrl = swfUrl,
                referer = pageUrl,
                coverUrl = findCover(body),
            )
        )
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun findSwf(html: String): String? {
        GAME_PATH.find(html)?.let { m ->
            val p = m.groupValues[1]
            return if (p.startsWith("http", true)) p else SDA_PREFIX + if (p.startsWith("/")) p else "/$p"
        }
        SDA_SRC.find(html)?.let { m ->
            return "https:" + m.groupValues[1]
        }
        ABS_SWF.find(html)?.let { m ->
            val u = m.groupValues[1]
            // Ignore player/runtime bundles that merely end in .swf-ish paths.
            if (!u.contains("ruffle", true) && !u.contains("jwplayer", true)) return u
        }
        return null
    }

    private fun findName(html: String): String? {
        GAME_TITLE.find(html)?.let { return cleanName(it.groupValues[1]) }
        HTML_TITLE.find(html)?.let { return cleanName(it.groupValues[1]) }
        return null
    }

    private fun cleanName(raw: String): String? {
        val s = raw.split("_")[0].split(",")[0].split("-")[0].trim()
        return s.takeIf { it.isNotEmpty() && it.length <= 60 }
    }

    private fun findCover(html: String): String? {
        OG_IMAGE.find(html)?.let { m -> return absolute(m.groupValues[1]) }
        PAGE_IMG.find(html)?.let { m -> return absolute(m.groupValues[1]) }
        return null
    }

    private fun absolute(u: String): String = when {
        u.startsWith("//") -> "https:$u"
        u.startsWith("/") -> "https://www.4399.com$u"
        else -> u
    }

    private fun nameFromUrl(url: String): String {
        val last = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
        return last.substringBeforeLast('.').ifBlank { "游戏" }.take(60)
    }

    private fun fetchText(url: String, referer: String): String {
        val conn = open(url, referer)
        requireOk(conn)
        conn.inputStream.use { input ->
            val stream: InputStream =
                if (conn.contentEncoding?.contains("gzip", true) == true) GZIPInputStream(input) else input
            val bytes = stream.use { it.readBytes() }
            // 优先 Content-Type 的 charset；没有则从页面 meta 声明探测；
            // 两者都没有才回退 GB18030（兼容老 4399 页），不再无条件用 GB18030
            // 去解 UTF-8 页面导致中文乱码。
            val name = charsetOf(conn.contentType)
                ?: metaCharsetOf(bytes)
                ?: "GB18030"
            return String(bytes, charset(name))
        }
    }

    private fun charsetOf(contentType: String?): String? =
        contentType?.split("charset=")?.takeIf { it.size > 1 }?.get(1)?.trim()
            ?.substringBefore(';')?.takeIf { it.isNotBlank() }

    /** 从 HTML 头部的 meta 标签里找 charset 声明；只在字节的前 8KB 找，够用且便宜。 */
    private fun metaCharsetOf(bytes: ByteArray): String? {
        val headLen = minOf(bytes.size, 8192)
        // meta 里的 charset 名都是 ASCII，用 ISO_8859_1 解码不会误判字节边界
        val head = String(bytes, 0, headLen, Charsets.ISO_8859_1)
        val m = META_CHARSET.find(head) ?: return null
        return m.groupValues[1].ifBlank { m.groupValues[2] }.takeIf { it.isNotBlank() }
    }

    private fun charset(name: String): java.nio.charset.Charset = try {
        java.nio.charset.Charset.forName(name)
    } catch (e: Exception) {
        Charsets.UTF_8
    }

    /** Open a connection that behaves like a desktop browser to survive Referer checks. */
    fun open(url: String, referer: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Referer", referer)
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        return conn
    }

    /** Fail early with a readable message instead of an opaque stream EOF. */
    fun requireOk(conn: HttpURLConnection) {
        val code = conn.responseCode
        if (code !in 200..299) throw java.io.IOException("服务器返回 HTTP $code")
    }

    fun readAll(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
