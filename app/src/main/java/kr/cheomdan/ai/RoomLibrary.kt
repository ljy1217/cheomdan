package kr.cheomdan.ai

/** Search stored extracted text in the active room, and revisit exact stored chunks.
 * No file paths, cross-room lookup or external requests. */
object RoomLibrary {
    private const val MAX_DOCS = 256
    private const val MAX_CHUNKS = 4096
    private const val MAX_SCAN = 1_000_000
    private const val MAX_HITS = 15
    private const val MAX_PAGE = 4500
    private val idPattern = Regex("[A-Za-z0-9-]{1,64}")
    private fun visible(d: Doc, room: Int) = room in 0..11 && !d.daily && (d.room == room || (room == 0 && d.room == -1))
    private fun cut(s: String, cap: Int): String {
        if (s.length <= cap) return s
        return s.substring(0, if (Character.isHighSurrogate(s[cap-1])) cap-1 else cap)
    }
    private fun name(d: Doc) = cut(d.name.replace(Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]"), " "), 100)
    fun search(docs: List<Doc>, room: Int, query: String): String {
        val q = query.trim()
        if (q.length !in 1..120 || q.any { it.isISOControl() }) return "검색어는 1~120자로 입력하세요."
        val eligible = docs.asSequence().filter { visible(it, room) && idPattern.matches(it.id) }
        val out = StringBuilder("현재 분야 저장 자료 검색 — 저장된 텍스트 기준\n")
        var documents = 0; var chunks = 0; var chars = 0; var hits = 0; var limited = false
        outer@ for (d in eligible) {
            if (documents >= MAX_DOCS) { limited = true; break }
            documents++
            for ((i, chunk) in d.chunks.withIndex()) {
                if (chunks >= MAX_CHUNKS || chars >= MAX_SCAN || hits >= MAX_HITS) { limited = true; break@outer }
                val scanned = cut(chunk, minOf(chunk.length, MAX_SCAN - chars).coerceAtLeast(1))
                chunks++; chars += scanned.length
                val pos = scanned.indexOf(q, ignoreCase = true)
                if (pos >= 0) {
                    hits++
                    var start = (pos - 60).coerceAtLeast(0)
                    if (start > 0 && Character.isLowSurrogate(scanned[start])) start--
                    val excerpt = cut(scanned.substring(start), 240).replace(Regex("[\\p{Cc}\\p{Cf}]"), " ")
                    out.appendLine("$hits. ${name(d)} · 조각 ${i+1}")
                    out.appendLine("발췌: $excerpt")
                    out.appendLine("열람: /자료열람 id:${d.id} | ${i+1}")
                }
                if (scanned.length < chunk.length) { limited = true; break@outer }
            }
        }
        if (hits == 0) out.appendLine("검색한 범위에서 일치하는 내용이 없습니다.")
        out.appendLine("검사 범위: 자료 ${documents}개, 저장 조각 ${chunks}개, 문자 ${chars}개 / 일치 조각 ${hits}개")
        if (limited) out.appendLine("검색 상한에 도달하여 나머지는 검사하지 않았습니다. 검색어를 좁혀 주세요.")
        out.append("저장 조각은 원본 페이지 번호와 다를 수 있습니다.")
        return out.toString()
    }

    fun read(docs: List<Doc>, room: Int, spec: String): String {
        val pieces = spec.split('|')
        if (pieces.size != 2) return "사용법: /자료열람 id:식별자 | 조각번호"
        val selector = pieces[0].trim()
        val index = pieces[1].trim().toIntOrNull()?.takeIf { it > 0 }
            ?: return "조각번호는 1 이상의 정수로 입력하세요."
        if (!selector.startsWith("id:") || !idPattern.matches(selector.removePrefix("id:"))) return "파일 ID를 정확히 입력하세요."
        val result = docs.filter { visible(it, room) && it.id == selector.removePrefix("id:") }
        if (result.size != 1) return "현재 분야에서 유일한 자료를 찾지 못했습니다."
        val d = result.single()
        if (index > d.chunks.size) return "조각번호 범위: 1~${d.chunks.size}"
        val chunk = d.chunks[index - 1]
        return buildString {
            appendLine("${name(d)} · 저장 조각 $index/${d.chunks.size}")
            appendLine(cut(chunk, MAX_PAGE))
            if (chunk.length > MAX_PAGE) appendLine("이 조각은 표시 한도를 초과하여 일부만 표시했습니다.")
            if (index > 1) appendLine("이전: /자료열람 id:${d.id} | ${index-1}")
            if (index < d.chunks.size) appendLine("다음: /자료열람 id:${d.id} | ${index+1}")
        }.trimEnd()
    }
}
