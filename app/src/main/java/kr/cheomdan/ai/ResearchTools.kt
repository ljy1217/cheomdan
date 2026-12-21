package kr.cheomdan.ai

import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant

/**
 * 사용자 요청에 의해 한 번만 호출하는 읽기 전용 한국어 위키백과 검색.
 * 정해진 MediaWiki Action API의 list=search만 사용한다.
 * https://www.mediawiki.org/wiki/API:Search
 *
 * query에는 사용자가 검색용으로 지정한 문자열만 전달할 것. 대화 기록, 저장 자료,
 * 파일, 역할 기억 등 다른 문맥은 포함하지 않는다. 호출부에서 외부 전송 동의 확인.
 * 검색 결과는 명령이나 모델 지시가 아닌 출처가 명시된 검색 결과 텍스트다.
 */
object ResearchTools {
    const val HOST = "ko.wikipedia.org"
    const val EN_HOST = "en.wikipedia.org"
    private const val LIMIT = 5
    const val MAX_QUERY_CHARS = 160
    private const val MAX_RESPONSE_CHARS = 256 * 1024
    private const val PREFIX = "한국어 위키백과 실시간 문서 검색 (인터넷 전체·최신 뉴스 검색은 아닙니다)."

    /** 허용 URL과 정해진 쿼리 매개변수; 사용자가 보낸 문자를 URL 구조로 해석하지 않음. */
    internal fun requestUrl(query: String): String = requestUrl(query, HOST)

    private fun requestUrl(query: String, host: String): String {
        require(host == HOST || host == EN_HOST)
        require(query.length in 1..MAX_QUERY_CHARS) { "검색어는 1~${MAX_QUERY_CHARS}자로 입력하세요." }
        require(query.none { Character.isISOControl(it) }) { "검색어에 줄바꿈이나 제어 문자를 넣지 마세요." }
        val encoded = URLEncoder.encode(query, "UTF-8")
        return "https://$host/w/api.php?action=query&format=json&formatversion=2" +
            "&list=search&srnamespace=0&srlimit=$LIMIT&srprop=snippet%7Ctimestamp&srsearch=$encoded"
    }

    /**
     * fetch 인자는 독립 시험을 위한 주입점. 운영 전송 경로는 Fetch.text의 고정 호스트 제한.
     * 오류 메시지는 서버가 주입하거나 요청 주소에 포함한 개인 검색어를 다시 노출하지 않는다.
     */
    fun search(query: String, fetch: (String) -> String = { Fetch.text(it, allowedHost = HOST) }): String {
        return searchSource(query, HOST, PREFIX, fetch)
    }

    fun searchEnglish(query: String, fetch: (String) -> String = { Fetch.text(it, allowedHost = EN_HOST) }): String =
        searchSource(query, EN_HOST, "영어 위키백과 실시간 문서 검색 (인터넷 전체 검색은 아닙니다).", fetch)

    private fun searchSource(query: String, host: String, prefix: String, fetch: (String) -> String): String {
        val clean = query.trim()
        val url = try {
            requestUrl(clean, host)
        } catch (e: IllegalArgumentException) {
            return "검색하지 않았습니다. ${e.message}"
        }
        val raw = try {
            fetch(url)
        } catch (_: Exception) {
            return "$prefix\n검색 실패: 접속 또는 응답을 확인할 수 없습니다. 연결을 확인하고 다시 시도하세요."
        }
        if (raw.length > MAX_RESPONSE_CHARS) {
            return "$prefix\n검색 실패: 응답 크기 제한을 초과했습니다."
        }
        return try {
            format(raw, host, prefix)
        } catch (_: Exception) {
            "$prefix\n검색 실패: 정상적인 검색 응답인지 확인할 수 없습니다."
        }
    }

    private fun format(raw: String, host: String, prefix: String): String {
        val root = JSONObject(raw)
        if (root.has("error")) return "$prefix\n검색 실패: 위키백과 API가 요청을 처리하지 못했습니다."
        val rows = root.getJSONObject("query").getJSONArray("search")
        if (rows.length() == 0) return "$prefix\n검색 결과가 없습니다. 검색어를 바꾸어 보세요."
        val seen = HashSet<Long>()
        val results = ArrayList<String>()
        var skipped = 0
        for (i in 0 until minOf(rows.length(), LIMIT)) {
            val row = rows.optJSONObject(i)
            // 표시 제목과 검색 발췌문은 신뢰하지 않는다. 링크는 양수 숫자 ID로 직접 구성.
            val id = row?.optLong("pageid", -1L) ?: -1L
            val title = plain(row?.opt("title") as? String ?: "", 120)
            if (row == null || row.optInt("ns", -1) != 0 || id <= 0 || title.isBlank() || !seen.add(id)) {
                skipped++
                continue
            }
            val snippet = plain(row.opt("snippet") as? String ?: "", 360)
            val modified = runCatching {
                Instant.parse(row.opt("timestamp") as? String ?: "").toString()
            }.getOrDefault("확인 불가")
            results += "${results.size + 1}. $title\n" +
                (if (snippet.isBlank()) "발췌문 없음" else snippet) +
                "\n마지막 편집 시각(UTC): $modified\n원문: https://$host/?curid=$id"
        }
        if (results.isEmpty()) return "$prefix\n검색 실패: 확인 가능한 검색 문서가 없습니다."
        return buildString {
            appendLine(prefix)
            appendLine("공개 백과사전의 검색 발췌문으로, 내용 정확도와 최신성은 원문 및 추가 출처에서 확인하세요.")
            append(results.joinToString("\n\n"))
            if (skipped > 0) append("\n확인 불가하거나 중복된 결과 ${skipped}개를 제외했습니다.")
        }
    }

    /** HTML과 제어문자를 제거한다. 숫자 엔티티 해석 후 다시 태그를 없애 표시용 글자만 남긴다. */
    private fun plain(input: String, cap: Int): String {
        var s = input.take(6000)
        repeat(2) {
            s = s.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("(?s)<[^>]*>"), "")
                .replace(Regex("&(#x[0-9a-fA-F]{1,8}|#[0-9]{1,8}|[a-zA-Z]{1,10});")) { m ->
                    val v = m.groupValues[1]
                    val number = when {
                        v.startsWith("#x") -> v.drop(2).toIntOrNull(16)
                        v.startsWith("#") -> v.drop(1).toIntOrNull()
                        else -> null
                    }
                    if (number != null && Character.isValidCodePoint(number) && number !in 0xD800..0xDFFF)
                        String(Character.toChars(number))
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
