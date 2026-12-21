package kr.cheomdan.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/**
 * Crossref의 공식 공개 학술자료 서지 메타데이터 검색.
 * https://www.crossref.org/documentation/retrieve-metadata/rest-api/
 * https://api.crossref.org/swagger-ui/index.html
 * 사용자 확인을 받은 검색어만 전달하며, 대화 문맥/파일/저장 자료를 추가하지 않는다.
 * 한 번의 읽기 전용 요청; HTTPS 고정 호스트, 리다이렉트 차단은 Fetch.text에서 강제한다.
 * 결과는 외부 메타데이터이며 실행 명령으로 취급하지 않는다.
 */
object AcademicSearch {
    const val HOST = "api.crossref.org"
    const val MAX_QUERY_CHARS = 160
    private const val LIMIT = 5
    private const val MAX_RESPONSE_CHARS = 256 * 1024
    private const val PREFIX = "Crossref 학술자료 서지정보 검색 (논문·학술자료의 제목과 발행정보)."
    private val DOI_PATTERN = Regex("10\\.[0-9]{4,9}/[A-Za-z0-9._;()/:+-]{1,200}")

    internal fun requestUrl(query: String): String {
        require(query.length in 1..MAX_QUERY_CHARS && query.isNotBlank()) { "검색어는 1~${MAX_QUERY_CHARS}자로 입력하세요." }
        require(query.none { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() }) {
            "검색어에 줄바꿈이나 제어 문자를 넣지 마세요."
        }
        return "https://$HOST/works?query.bibliographic=" + URLEncoder.encode(query, "UTF-8") +
            "&rows=$LIMIT&select=DOI,title,published,container-title,type"
    }

    fun search(query: String, fetch: (String) -> String = { Fetch.text(it, allowedHost = HOST) }): String {
        val url = try {
            requestUrl(query.trim())
        } catch (e: IllegalArgumentException) {
            return "검색하지 않았습니다. ${e.message}"
        }
        val raw = try {
            fetch(url)
        } catch (_: Exception) {
            return "$PREFIX\n검색 실패: 학술정보 서버에 접속하거나 응답을 확인할 수 없습니다."
        }
        if (raw.length > MAX_RESPONSE_CHARS) return "$PREFIX\n검색 실패: 응답 크기 제한을 초과했습니다."
        return try {
            format(raw)
        } catch (_: Exception) {
            "$PREFIX\n검색 실패: 정상적인 학술정보 응답인지 확인할 수 없습니다."
        }
    }

    private fun format(raw: String): String {
        val root = JSONObject(raw)
        if (root.optString("status") != "ok" || root.optString("message-type") != "work-list")
            return "$PREFIX\n검색 실패: Crossref가 정상적인 검색 결과를 반환하지 않았습니다."
        val rows = root.getJSONObject("message").getJSONArray("items")
        if (rows.length() == 0) return "$PREFIX\n검색 결과가 없습니다. 검색어를 바꾸어 보세요."
        val seen = HashSet<String>()
        val results = ArrayList<String>()
        var skipped = 0
        for (i in 0 until minOf(rows.length(), LIMIT)) {
            val row = rows.optJSONObject(i)
            val doi = row?.opt("DOI") as? String ?: ""
            val title = firstText(row?.optJSONArray("title"), 180)
            val doiLink = doiLink(doi)
            if (row == null || title.isBlank() || doiLink == null || !seen.add(doi.lowercase(Locale.ROOT))) {
                skipped++
                continue
            }
            val publication = firstText(row.optJSONArray("container-title"), 120)
            val type = when (row.optString("type")) {
                "journal-article" -> "학술지 논문"
                "proceedings-article" -> "학술대회 논문"
                "book-chapter" -> "도서의 장"
                "book", "monograph", "reference-book", "edited-book" -> "도서"
                "posted-content" -> "게시 자료(프리프린트 등)"
                "dataset" -> "데이터셋"
                "report" -> "보고서"
                "dissertation" -> "학위논문"
                else -> "기타 학술자료"
            }
            val date = date(row.optJSONObject("published"))
            results += "${results.size + 1}. $title\n자료 유형: $type\n" +
                "출판물: ${publication.ifBlank { "확인 불가" }}\n발행일(등록 정보): $date\nDOI 원문 링크: $doiLink"
        }
        if (results.isEmpty()) return "$PREFIX\n검색 실패: 제목과 DOI를 확인할 수 있는 자료가 없습니다."
        return buildString {
            appendLine(PREFIX)
            appendLine("Crossref에 등록된 서지정보입니다. 최신성·동료심사·신뢰성·전문 접근을 보장하지 않으며 원문 확인이 필요합니다.")
            append(results.joinToString("\n\n"))
            if (skipped > 0) append("\n확인 불가하거나 중복된 자료 ${skipped}개를 제외했습니다.")
        }
    }

    /** 유효한 형식의 DOI만 인식. URL·리다이렉트 필드 자체는 신뢰하지 않음. */
    private fun doiLink(doi: String): String? {
        if (!DOI_PATTERN.matches(doi)) return null
        if (doi.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        return URI("https", "doi.org", "/$doi", null).toASCIIString()
    }

    /** 없는 월/일은 1월 1일로 보충하지 않는다. 유효하지 않은 날짜는 추출하지 않음. */
    private fun date(metadata: JSONObject?): String {
        val parts = metadata?.optJSONArray("date-parts")?.optJSONArray(0) ?: return "확인 불가"
        fun int(i: Int): Int? {
            val n = parts.opt(i) as? Number ?: return null
            val whole = n.toInt()
            return whole.takeIf { n.toDouble() == whole.toDouble() }
        }
        val year = int(0)?.takeIf { it in 1..9999 } ?: return "확인 불가"
        return runCatching {
            when (parts.length()) {
                1 -> year.toString().padStart(4, '0')
                2 -> YearMonth.of(year, int(1) ?: error("month")).toString()
                3 -> LocalDate.of(year, int(1) ?: error("month"), int(2) ?: error("day")).toString()
                else -> "확인 불가"
            }
        }.getOrDefault("확인 불가")
    }

    private fun firstText(items: JSONArray?, cap: Int): String {
        if (items == null) return ""
        for (i in 0 until minOf(3, items.length())) {
            val s = plain(items.opt(i) as? String ?: "", cap)
            if (s.isNotBlank()) return s
        }
        return ""
    }

    private fun plain(raw: String, cap: Int): String {
        var s = raw.take(6000)
        repeat(2) {
            s = s.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("(?s)<[^>]*>"), "")
                .replace(Regex("&(#x[0-9a-fA-F]{1,8}|#[0-9]{1,8}|[a-zA-Z]{1,10});")) { m ->
                    val v = m.groupValues[1]
                    val n = when {
                        v.startsWith("#x") -> v.drop(2).toIntOrNull(16)
                        v.startsWith("#") -> v.drop(1).toIntOrNull()
                        else -> null
                    }
                    if (n != null && Character.isValidCodePoint(n) && n !in 0xD800..0xDFFF)
                        String(Character.toChars(n))
                    else when (v) {
                        "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
                        "nbsp" -> " "; "ndash" -> "–"; "mdash" -> "—"; "hellip" -> "…"; else -> " "
                    }
                }
        }
        return s.replace(Regex("(?s)<[^>]*>"), "")
            .replace(Regex("[\\p{Cc}\\p{Cf}]"), " ")
            .replace(Regex("\\s+"), " ").trim().take(cap)
    }
}
