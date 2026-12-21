package kr.cheomdan.ai

/** Explicit user-approved query only. Providers remain individually bounded
 * and failures remain visible; no model-generated or inferred search results. */
object CombinedResearch {
    fun search(
        query: String,
        cancelled: () -> Boolean = { false },
        korean: (String) -> String = { ResearchTools.search(it) },
        english: (String) -> String = { ResearchTools.searchEnglish(it) },
        academic: (String) -> String = { AcademicSearch.search(it) }
    ): String {
        val q = query.trim()
        if (q.length !in 1..160 || q.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() })
            return "검색어는 제어 문자 없이 1~160자로 입력하세요."
        val providers = listOf("한국어 백과사전" to korean, "영어 백과사전" to english, "국제 학술 서지정보" to academic)
        val out = StringBuilder("통합 검색 — 3개 공개 정보원. 웹 전체 및 사실 검증은 아닙니다.\n")
        var done = 0
        for ((name, provider) in providers) {
            if (cancelled()) break
            val result = try { provider(q) } catch (_: Exception) { "검색 실패: 정보원 응답을 확인하지 못했습니다." }
            if (cancelled()) break
            val bounded = if (result.length <= 3400) result else result.take(3399).let { if (Character.isHighSurrogate(it.last())) it.dropLast(1) else it } + "\n(일부 생략)"
            out.appendLine("\n[$name]")
            out.appendLine(bounded.ifBlank { "검색 실패: 빈 응답" })
            done++
        }
        out.appendLine("\n처리한 정보원: $done/3 (성공 건수 아님)")
        if (done != 3) out.appendLine("중단됨: 나머지 정보원을 확인하지 않았습니다.")
        return out.toString()
    }
}
