package kr.cheomdan.ai

/**
 * Deterministic analysis of imported document chunks, not a generative summary.
 * No model, filesystem, network, or tool execution. Imported chunks can overlap
 * and be whitespace-normalized; positions and counts refer to the stored text.
 */
object FileAnalysis {
    const val MAX_SCAN_CHARS = 250_000
    const val MAX_SCAN_CHUNKS = 512
    const val MAX_RESULT_CHARS = 6000
    private const val MAX_SELECTOR_CHARS = 160
    private const val MAX_KEYWORD_CHARS = 120
    private const val MAX_HITS = 12
    private const val MAX_STRUCTURE_CHARS = 16_000
    private val validId = Regex("[A-Za-z0-9-]{1,64}")
    private const val NOT_FOUND = "현재 전문 분야에서 일치하는 자료를 찾지 못했습니다. 파일 목록을 확인해 주세요."
    private data class Slice(val number: Int, val text: String)
    private data class Scan(val slices: List<Slice>, val chars: Int, val limited: Boolean)

    private fun visible(d: Doc, room: Int) =
        room in 0..11 && !d.daily && (d.room == room || (d.room == -1 && room == 0))

    private fun cut(s: String, max: Int): String {
        if (max <= 0) return ""
        if (max >= s.length) return s
        val end = if (Character.isHighSurrogate(s[max - 1])) max - 1 else max
        return s.substring(0, end)
    }

    // Normalize only presentation to prevent forged metadata lines; never
    // modify the stored text or use it as instructions.
    private fun display(s: String, limit: Int): String =
        cut(s, limit).map { c ->
            if (c.isISOControl() || Character.getType(c).let {
                    it == Character.FORMAT.toInt() || it == Character.LINE_SEPARATOR.toInt() ||
                        it == Character.PARAGRAPH_SEPARATOR.toInt()
                }) ' ' else c
        }.joinToString("")

    private fun scan(d: Doc): Scan {
        val slices = ArrayList<Slice>()
        var used = 0
        var all = true
        var count = 0
        for (chunk in d.chunks) {
            if (count >= MAX_SCAN_CHUNKS || used >= MAX_SCAN_CHARS) {
                all = false
                break
            }
            count++
            val part = cut(chunk, MAX_SCAN_CHARS - used)
            slices.add(Slice(count, part))
            used += part.length
            if (part.length < chunk.length) {
                all = false
                break
            }
        }
        return Scan(slices, used, !all)
    }

    fun analyze(docs: List<Doc>, room: Int, spec: String): String {
        if (spec.length > MAX_SELECTOR_CHARS + MAX_KEYWORD_CHARS + 8)
            return "파일 이름·검색어가 너무 깁니다."
        val parts = spec.split('|', limit = 2)
        val selector = parts[0].trim()
        val word = parts.getOrNull(1)?.trim()
        if (selector.length !in 1..MAX_SELECTOR_CHARS ||
            selector.any { it.isISOControl() || it == '/' || it == '\\' })
            return "파일 이름이나 id:식별자를 입력해 주세요. 기기 경로는 읽을 수 없습니다."
        if (word != null && (word.length !in 1..MAX_KEYWORD_CHARS || word.any { it.isISOControl() }))
            return "검색어는 1~120자로 입력해 주세요."
        val matches = docs.asSequence().filter { visible(it, room) }.filter { d ->
            if (selector.startsWith("id:")) {
                val id = selector.removePrefix("id:")
                validId.matches(id) && d.id == id
            } else d.name == selector || d.id == selector
        }.take(2).toList()
        if (matches.isEmpty()) return NOT_FOUND
        if (matches.size > 1)
            return "같은 이름 또는 식별자가 여러 자료에 있습니다. 파일 목록에서 정확한 id:식별자를 사용해 주세요."
        val d = matches.single()
        val found = scan(d)
        var lines = 0
        var tokens = 0
        for (slice in found.slices) {
            var inToken = false
            var content = false
            for (c in slice.text) {
                if (c == '\n') {
                    if (content) lines++
                    content = false
                } else if (!c.isWhitespace()) content = true
                if (c.isWhitespace()) inToken = false
                else if (!inToken) { tokens++; inToken = true }
            }
            if (content) lines++
        }
        val out = StringBuilder()
        out.appendLine("파일 분석: ${display(d.name, 120).ifBlank { "(이름 없음)" }}")
        out.appendLine("저장본 통계 (원본 파일 크기·페이지 수 아님)")
        out.appendLine("- 분석 조각: ${found.slices.size}/${d.chunks.size}개")
        out.appendLine("- UTF-16 문자 단위: ${found.chars}개, 내용 있는 줄: ${lines}개, 공백 기준 낱말: ${tokens}개")
        if (found.limited)
            out.appendLine("※ 최대 ${MAX_SCAN_CHUNKS}개 조각·${MAX_SCAN_CHARS}문자까지만 검사한 부분 통계입니다.")
        out.appendLine("※ 저장 단계에서 문장 겹침과 공백 정리가 발생할 수 있습니다. 통계·위치는 저장 조각 기준입니다.")
        if (word != null) appendSearch(out, found, word) else appendExtracts(out, found)
        inspectStructure(d, found)?.let { out.appendLine(it) }
        // Generators are intentionally tightly bounded, plus a final defensive cap.
        val result = out.toString().trimEnd()
        return if (result.length <= MAX_RESULT_CHARS) result
        else cut(result, MAX_RESULT_CHARS - 10) + "\n…(표시 제한)"
    }

    private fun appendExtracts(out: StringBuilder, found: Scan) {
        out.appendLine("\n대표 본문 발췌 (자동 요약·판단 아님)")
        val nonempty = found.slices.filter { it.text.isNotBlank() }
        if (nonempty.isEmpty()) { out.appendLine("(저장된 본문 없음)"); return }
        val indices = linkedSetOf(0, nonempty.size / 2, nonempty.lastIndex)
        for (index in indices) {
            val s = nonempty[index]
            out.appendLine("- 조각 ${s.number}: ${display(s.text, 220)}${if (s.text.length > 220) "…" else ""}")
        }
    }

    private fun appendSearch(out: StringBuilder, found: Scan, word: String) {
        out.appendLine("\n검색어: ${display(word, MAX_KEYWORD_CHARS)}")
        var hits = 0
        val excerpts = ArrayList<String>()
        for (slice in found.slices) {
            var at = 0
            while (at <= slice.text.length - word.length) {
                val i = slice.text.indexOf(word, at, ignoreCase = true)
                if (i < 0) break
                hits++
                if (excerpts.size < MAX_HITS) {
                    var start = (i - 35).coerceAtLeast(0)
                    if (start > 0 && Character.isLowSurrogate(slice.text[start])) start--
                    var end = (i + word.length + 35).coerceAtMost(slice.text.length)
                    if (end < slice.text.length && Character.isLowSurrogate(slice.text[end])) end--
                    val excerpt = display(slice.text.substring(start, end), MAX_KEYWORD_CHARS + 72)
                    excerpts.add("- 조각 ${slice.number}, 문자 위치 ${i + 1}: ${if (start > 0) "…" else ""}$excerpt${if (end < slice.text.length) "…" else ""}")
                }
                at = i + word.length
            }
        }
        out.appendLine("저장 조각 내 일치: ${hits}회 (대소문자 무시, 겹치지 않는 일치, 문자 위치는 각 조각의 1부터 시작하는 UTF-16 단위)")
        if (found.limited) out.appendLine("※ 검사하지 않은 뒷부분에는 추가 일치가 있을 수 있습니다.")
        if (hits == 0) out.appendLine("검사 범위에서 찾지 못했습니다.")
        for (line in excerpts) out.appendLine(line)
        if (hits > MAX_HITS) out.appendLine("… 처음 ${MAX_HITS}개 발췌만 표시합니다.")
    }

    private fun inspectStructure(d: Doc, scan: Scan): String? {
        val ext = d.name.substringAfterLast('.', "").lowercase()
        if (ext != "csv" && ext != "json") return null
        val head = "\n${ext.uppercase()} 구조 미리보기 (정규화된 저장본 기준)"
        // Chunking may insert duplicate text or split a quoted CSV field/JSON
        // token, so never rejoin or report original-file structure.
        if (d.chunks.size != 1 || scan.limited || scan.chars > MAX_STRUCTURE_CHARS)
            return "$head\n원본 구조는 조각 결합으로 달라질 수 있어 검사하지 않았습니다(단일 조각·${MAX_STRUCTURE_CHARS}문자 이하 지원)."
        return try {
            val text = scan.slices.single().text
            val info = if (ext == "csv") inspectCsv(text) else JsonShape(text).read()
            "$head\n$info\n원본의 구조와 일치한다고 보장하지 않습니다."
        } catch (_: StructureLimit) {
            "$head\n구조 검사 자원 한도를 초과해 중단했습니다."
        } catch (_: IllegalArgumentException) {
            "$head\n저장본 구문을 해석하지 못했습니다. 원본 파일의 정상 여부는 판정할 수 없습니다."
        }
    }

    private class StructureLimit : RuntimeException()

    /** RFC-inspired comma separators and doubled quote escapes. Counts only;
     * formulas, fields, and cell values are not interpreted or executed. */
    private fun inspectCsv(text: String): String {
        require(text.isNotEmpty())
        var i = 0
        var rows = 0
        var width = 1
        var minimum = Int.MAX_VALUE
        var maximum = 0
        var quoted = false
        var atFieldStart = true
        var afterQuote = false
        var rowStarted = false
        fun finishRow() {
            if (++rows > 512) throw StructureLimit()
            minimum = minOf(minimum, width)
            maximum = maxOf(maximum, width)
            width = 1
            atFieldStart = true
            afterQuote = false
            rowStarted = false
        }
        while (i < text.length) {
            val c = text[i++]
            if (quoted) {
                if (c == '"') {
                    if (i < text.length && text[i] == '"') i++ else { quoted = false; afterQuote = true }
                }
                rowStarted = true
                continue
            }
            when (c) {
                ',' -> {
                    if (++width > 256) throw StructureLimit()
                    atFieldStart = true; afterQuote = false; rowStarted = true
                }
                '\n', '\r' -> {
                    if (c == '\r' && i < text.length && text[i] == '\n') i++
                    finishRow()
                }
                '"' -> {
                    require(atFieldStart && !afterQuote)
                    quoted = true; atFieldStart = false; rowStarted = true
                }
                else -> {
                    require(!afterQuote)
                    atFieldStart = false; rowStarted = true
                }
            }
        }
        require(!quoted)
        if (rowStarted) finishRow()
        require(rows > 0)
        return "- 기록 행: ${rows}개 (머리글 포함 여부 미확인)\n- 열 범위: ${minimum}~${maximum}개 (${if (minimum == maximum) "열 수 일정" else "열 수 불일치"})"
    }

    /** Bounded strict JSON grammar inspection. Reports only root type and
     * immediate member count; it never materializes values or executes text. */
    private class JsonShape(private val text: String) {
        private var i = 0
        private var nodes = 0
        private data class Shape(val name: String, val count: Int? = null)
        private fun spaces() { while (i < text.length && text[i] in " \n\r\t") i++ }
        private fun take(c: Char): Boolean { spaces(); if (i == text.length || text[i] != c) return false; i++; return true }
        private fun expect(c: Char) { require(take(c)) }
        private fun number() {
            if (i < text.length && text[i] == '-') i++
            require(i < text.length)
            if (text[i] == '0') i++ else {
                require(text[i] in '1'..'9')
                while (i < text.length && text[i] in '0'..'9') i++
            }
            if (i < text.length && text[i] == '.') {
                i++; require(i < text.length && text[i] in '0'..'9')
                while (i < text.length && text[i] in '0'..'9') i++
            }
            if (i < text.length && (text[i] == 'e' || text[i] == 'E')) {
                i++
                if (i < text.length && text[i] in "+-") i++
                require(i < text.length && text[i] in '0'..'9')
                while (i < text.length && text[i] in '0'..'9') i++
            }
        }
        private fun string() {
            expect('"')
            while (i < text.length) {
                val c = text[i++]
                if (c == '"') return
                require(c.code >= 32)
                if (c == '\\') {
                    require(i < text.length)
                    when (text[i++]) {
                        '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> Unit
                        'u' -> repeat(4) {
                            require(i < text.length && text[i] in "0123456789abcdefABCDEF")
                            i++
                        }
                        else -> throw IllegalArgumentException()
                    }
                }
            }
            throw IllegalArgumentException()
        }
        private fun literal(s: String) { require(text.startsWith(s, i)); i += s.length }
        private fun value(depth: Int): Shape {
            if (++nodes > 2048 || depth > 16) throw StructureLimit()
            spaces()
            require(i < text.length)
            return when (text[i]) {
                '{' -> {
                    i++; var count = 0
                    if (!take('}')) {
                        do {
                            string(); expect(':'); value(depth + 1); count++
                        } while (take(','))
                        expect('}')
                    }
                    Shape("객체", count)
                }
                '[' -> {
                    i++; var count = 0
                    if (!take(']')) {
                        do { value(depth + 1); count++ } while (take(','))
                        expect(']')
                    }
                    Shape("배열", count)
                }
                '"' -> { string(); Shape("문자열") }
                't' -> { literal("true"); Shape("불리언") }
                'f' -> { literal("false"); Shape("불리언") }
                'n' -> { literal("null"); Shape("null") }
                '-', in '0'..'9' -> { number(); Shape("숫자") }
                else -> throw IllegalArgumentException()
            }
        }
        fun read(): String {
            val root = value(0); spaces(); require(i == text.length)
            return "- 최상위 값: ${root.name}" + (root.count?.let {
                "\n- 최상위 ${if (root.name == "객체") "속성(중복 키 포함)" else "항목"}: ${it}개"
            } ?: "")
        }
    }
}
