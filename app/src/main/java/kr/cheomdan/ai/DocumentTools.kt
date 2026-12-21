package kr.cheomdan.ai

/**
 * Read-only access to already imported, private documents. Deliberately has no
 * Android, filesystem, network, or model dependency. The picker is a separate
 * user-mediated action; a selector here is metadata, not a device path.
 */
object DocumentTools {
    const val MAX_LIST_ITEMS = 32
    const val MAX_RESULT_CHARS = 6000
    private const val MAX_NAME_CHARS = 120
    private const val MAX_SELECTOR_CHARS = 160
    private val validId = Regex("[A-Za-z0-9-]{1,64}")
    private const val NOT_FOUND = "현재 전문 분야에서 일치하는 자료를 찾지 못했습니다. 파일 목록을 확인해 주세요."

    // Follow the existing room contract for imported documents. Legacy room -1
    // belongs to room 0. The composite daily-news document is not a file tool
    // input: it has its own per-topic access policy and review surface.
    private fun visible(d: Doc, room: Int): Boolean =
        room in 0..11 && !d.daily && (d.room == room || (d.room == -1 && room == 0))

    private fun cut(s: String, max: Int): String {
        if (max <= 0) return ""
        if (s.length <= max) return s
        // Do not terminate with half of a Unicode surrogate pair.
        val end = if (Character.isHighSurrogate(s[max - 1])) max - 1 else max
        return s.substring(0, end)
    }

    // Filenames are untrusted display metadata. Avoid forged list lines and
    // directional format characters; original document text is not rewritten.
    private fun label(d: Doc): String = cut(
        d.name.map { c ->
            if (c.isISOControl() || Character.getType(c) == Character.FORMAT.toInt() ||
                Character.getType(c) == Character.LINE_SEPARATOR.toInt() ||
                Character.getType(c) == Character.PARAGRAPH_SEPARATOR.toInt()
            ) ' ' else c
        }.joinToString(""), MAX_NAME_CHARS
    ).ifBlank { "(이름 없음)" }

    private fun idLabel(d: Doc): String =
        if (validId.matches(d.id)) d.id else "(잘못된 식별자)"

    fun list(docs: List<Doc>, room: Int): String {
        val accessible = docs.filter { visible(it, room) }
        if (accessible.isEmpty()) return "현재 전문 분야에 가져온 파일이 없습니다. 파일을 먼저 선택해 주세요."
        val footer = "… 나머지는 자료와 공부 화면에서 확인해 주세요."
        val out = StringBuilder("현재 전문 분야의 파일 목록 (${accessible.size}개)\n")
        var shown = 0
        for (d in accessible) {
            if (shown == MAX_LIST_ITEMS) break
            val line = "- ${label(d)} | id:${idLabel(d)}\n"
            if (out.length + line.length + footer.length > MAX_RESULT_CHARS) break
            out.append(line)
            shown++
        }
        if (shown < accessible.size) out.append(footer)
        return out.toString().trimEnd()
    }

    fun read(docs: List<Doc>, room: Int, selector: String): String {
        // Reject path-shaped selectors, even though this class has no filesystem access.
        if (selector.length !in 1..MAX_SELECTOR_CHARS ||
            selector.isBlank() || selector.any { it.isISOControl() || it == '/' || it == '\\' })
            return "파일 이름이나 id:식별자를 정확히 입력해 주세요. 기기 경로는 읽을 수 없습니다."

        val accessible = docs.filter { visible(it, room) }
        val matches = if (selector.startsWith("id:")) {
            val id = selector.removePrefix("id:")
            if (!validId.matches(id)) return NOT_FOUND
            accessible.filter { it.id == id }
        } else accessible.filter { it.name == selector || it.id == selector }

        if (matches.isEmpty()) return NOT_FOUND
        if (matches.size != 1) return "같은 이름 또는 식별자가 여러 자료에 있습니다. 파일 목록에서 정확한 id:식별자를 복사해 입력해 주세요."
        val d = matches.single()
        val head = "파일: ${label(d)}\n"
        val tail = "\n… 긴 자료입니다. 앞부분만 표시했습니다."
        val out = StringBuilder(head)
        var clipped = false
        // Only append a bounded amount; do not join the entire collection into
        // a new string. Chunks are as stored, with separators for readability.
        for ((i, chunk) in d.chunks.withIndex()) {
            val sep = if (i == 0) "" else "\n\n"
            val remaining = MAX_RESULT_CHARS - out.length - tail.length - sep.length
            if (remaining < 0) {
                clipped = true
                break
            }
            out.append(sep)
            if (chunk.length > remaining) {
                out.append(cut(chunk, remaining))
                clipped = true
                break
            }
            out.append(chunk)
        }
        if (clipped) out.append(tail)
        if (d.chunks.isEmpty()) out.append("(저장된 본문 없음)")
        return out.toString()
    }
}
