package kr.cheomdan.ai

import java.net.URI
import java.nio.charset.StandardCharsets

/** Prepare plain-data exports only. No filesystem paths or automatic execution.
 * Only an explicit native document picker writes the selected immutable payload. */
object ExportTools {
    const val MAX_BYTES = 128 * 1024
    private const val MAX_BLOCKS = 16
    data class Payload(val filename: String, val mime: String, val text: String)
    private val open = Regex("^ {0,3}(`{3,}|~{3,})[ \\t]*([A-Za-z0-9_+.-]{0,24})[ \\t]*$")
    private val ext = mapOf("python" to "py","py" to "py","java" to "java","kotlin" to "kt","kt" to "kt",
        "javascript" to "js","js" to "js","typescript" to "ts","ts" to "ts","html" to "html","css" to "css",
        "json" to "json","csv" to "csv","xml" to "xml","sql" to "sql","c" to "c","cpp" to "cpp",
        "rust" to "rs","go" to "go","bash" to "sh","sh" to "sh","cheomdan" to "txt","txt" to "txt")
    fun answer(text: String): Payload {
        require(text.isNotBlank() && text.toByteArray(StandardCharsets.UTF_8).size <= MAX_BYTES) { "저장할 답변은 128KB까지 가능합니다." }
        return Payload("첨단AI-답변.txt", "text/plain", text)
    }
    fun codeBlocks(text: String): List<Payload> {
        answer(text)
        val lines = text.replace("\r\n","\n").replace('\r','\n').split('\n')
        val out = ArrayList<Payload>()
        var i = 0
        while (i < lines.size && out.size < MAX_BLOCKS) {
            val m = open.matchEntire(lines[i++]) ?: continue
            val fence = m.groupValues[1]; val lang = m.groupValues[2].lowercase(java.util.Locale.ROOT)
            val closing = Regex("^ {0,3}" + Regex.escape(fence[0].toString()) + "{" + fence.length + ",}[ \\t]*$")
            val chunk = ArrayList<String>()
            while (i < lines.size && !closing.matches(lines[i])) chunk += lines[i++]
            if (i >= lines.size) break // incomplete code is not offered as a complete file
            i++
            val code = chunk.joinToString("\n") + "\n"
            if (code.isBlank()) continue
            val suffix = ext[lang] ?: "txt"
            out += Payload("첨단AI-코드-${out.size+1}.$suffix", "application/octet-stream", code)
        }
        return out
    }
    /** The user may follow only the known provider links returned by search. */
    fun researchUrl(raw: String): String? = runCatching {
        val u = URI(raw)
        require(raw.length <= 512 && u.scheme == "https" && u.userInfo == null && u.port == -1 && u.fragment == null)
        when (u.host) {
            "ko.wikipedia.org", "en.wikipedia.org" -> require(u.rawPath == "/" && u.rawQuery?.matches(Regex("curid=[1-9][0-9]{0,18}")) == true)
            "doi.org" -> require(u.rawQuery == null && u.rawPath.matches(Regex("/10\\.[0-9]{4,9}/[A-Za-z0-9._;()/:+%-]{1,400}")) &&
                u.rawPath.none { it == '\\' } && u.rawPath.split('/').none { it == "." || it == ".." })
            else -> error("등록되지 않은 출처")
        }
        raw
    }.getOrNull()
}
