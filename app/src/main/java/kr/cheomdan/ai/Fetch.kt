package kr.cheomdan.ai

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 두뇌 파일 받기. 앱에서 인터넷을 쓰는 곳은 여기뿐이고, 정해진 주소에서 받기만 한다.
 * 끊기면 받은 데부터 이어서 받는다.
 */
class Fetch(private val address: String, private val https: Boolean = true) {
    class Info(val total: Long, val sha256: String?)

    private fun connect(start: Long): Pair<HttpURLConnection, Info> {
        var url = URL(address); var size = -1L; var sha: String? = null
        repeat(6) {
            if (https && url.protocol != "https") throw IOException("안전하지 않은 주소입니다.")
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 20_000; c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "CheomdanAi"); c.setRequestProperty("Accept-Encoding", "identity")
            if (start > 0) c.setRequestProperty("Range", "bytes=$start-")
            val code = c.responseCode
            c.getHeaderField("X-Linked-Size")?.toLongOrNull()?.let { size = it }
            c.getHeaderField("X-Linked-Etag")?.trim('"')?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }?.let { sha = it }
            if (code in 300..399) { url = URL(url, c.getHeaderField("Location") ?: throw IOException("받는 주소가 바뀌었습니다.")); c.disconnect(); return@repeat }
            if (code != 200 && code != 206) { c.disconnect(); throw IOException("받는 곳에서 거절했습니다($code).") }
            val total = if (code == 206) {
                val range = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(c.getHeaderField("Content-Range").orEmpty())
                val first = range?.groupValues?.get(1)?.toLongOrNull()
                val last = range?.groupValues?.get(2)?.toLongOrNull()
                val full = range?.groupValues?.get(3)?.toLongOrNull()
                if (first == null || last == null || full == null || first != start || last < first || last >= full || (size > 0 && size != full) || (c.contentLengthLong >= 0 && c.contentLengthLong != last - first + 1)) {
                    c.disconnect(); throw IOException("이어받기 범위가 맞지 않습니다.")
                }
                full
            } else c.contentLengthLong
            return c to Info(if (total > 0) total else size, sha)
        }
        throw IOException("받는 주소를 찾지 못했습니다.")
    }

    /** 다 받으면 true, 멈추면 false. 잠깐 끊긴 것은 스스로 다시 잇는다. */
    fun run(part: File, onInfo: (Info) -> Unit, onProgress: (Long, Long) -> Unit, say: (String) -> Unit, stopped: () -> Boolean, wait: (Int) -> Unit = { Thread.sleep(minOf(30, 2 shl it) * 1000L) }): Boolean {
        var fails = 0
        while (true) {
            if (stopped()) return false
            val before = part.length()
            try {
                say(if (fails == 0) "받는 곳에 연결하는 중" else "다시 연결하는 중 (${fails}번째)")
                val (c, info) = connect(before)
                say("받는 중")
                try {
                    if (info.total <= 0) throw IOException("파일 크기를 알 수 없습니다.")
                    onInfo(info)
                    // 이어받기를 안 해 주는 곳이면 처음부터 다시 쓴다.
                    val resume = c.responseCode == 206
                    c.inputStream.use { i -> FileOutputStream(part, resume).use { o ->
                        var sum = if (resume) before else 0L; val buf = ByteArray(1 shl 18)
                        while (true) {
                            if (stopped()) return false
                            val n = i.read(buf); if (n < 0) break
                            if (n.toLong() > info.total - sum) throw IOException("파일 크기가 맞지 않습니다.")
                            o.write(buf, 0, n); sum += n; onProgress(sum, info.total)
                        }
                        o.fd.sync()
                    } }
                    if (part.length() == info.total) return true
                    if (part.length() > info.total) { part.delete(); throw IOException("받은 파일이 맞지 않습니다.") }
                    throw IOException("받는 도중 연결이 닫힘")
                } finally { c.disconnect() }
            } catch (e: IOException) {
                if (stopped()) return false
                if (part.length() > before) fails = 0
                say("끊김: ${e.javaClass.simpleName} ${e.message?.take(100).orEmpty()}")
                if (++fails > 6) throw e
            }
            if (part.length() > before) fails = 0 else if (fails == 0) fails = 1
            wait(fails)
        }
    }

    companion object {
        /** 글 한 쪽 받기. https만, 3MB까지만. */
        fun text(address: String, https: Boolean = true, allowedHost: String? = null): String {
            var url = URL(address)
            repeat(6) {
                if (https && url.protocol != "https") throw IOException("안전하지 않은 주소")
                if (allowedHost != null && (url.protocol != "https" || !url.host.equals(allowedHost, ignoreCase = true) || url.userInfo != null || url.port !in setOf(-1,443))) throw IOException("허용되지 않은 검색 주소")
                val c = url.openConnection() as HttpURLConnection
                try {
                    c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 20_000
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) CheomdanAi/1"); c.setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*")
                    val code = c.responseCode
                    if (code in 300..399) { if (allowedHost != null) throw IOException("검색 주소 변경을 거부했습니다."); url = URL(url, c.getHeaderField("Location") ?: throw IOException("주소 바뀜")); return@repeat }
                    if (code != 200) throw IOException("거절 $code")
                    val b = c.inputStream.use { it.readLimited(3 * 1024 * 1024, "너무 큼") }
                    val head = String(b, 0, minOf(200, b.size), Charsets.ISO_8859_1) + c.contentType.orEmpty()
                    val name = Regex("(?:encoding=[\"']|charset=)([A-Za-z0-9_-]+)").find(head)?.groupValues?.get(1)
                    return String(b, runCatching { java.nio.charset.Charset.forName(name ?: "UTF-8") }.getOrDefault(Charsets.UTF_8))
                } finally { c.disconnect() }
            }
            throw IOException("주소를 찾지 못함")
        }

        fun sha256(f: File): String {
            val d = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(1 shl 20)
            f.inputStream().use { i -> while (true) { val n = i.read(buf); if (n < 0) break; d.update(buf, 0, n) } }
            return d.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
