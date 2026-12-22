package kr.cheomdan.ai

import org.json.JSONObject

/**
 * 대화 도구가 매일 공부의 실제 상태만 읽는다. 기존 수집기와 예약기는 이곳에서
 * 실행하지 않는다. PHI/비밀 정보와 원문은 요약에 포함하지 않는다.
 */
object DailyTools {
    /** 설정 가능한 분야의 정확한 이름만 허용한다. 일부라도 틀리면 변경하지 않는다. */
    fun topics(value: String): List<String> {
        require(value.length <= 512) { "연구 분야 목록이 너무 깁니다." }
        val requested = value.split(',', '，', '\n', '\r').map(String::trim).filter(String::isNotEmpty)
        require(requested.isNotEmpty()) { "연구 분야를 한 개 이상 골라 주세요." }
        require(requested.all { it in Feeds.topics }) {
            "등록되지 않은 분야가 있습니다. 가능한 분야: ${Feeds.topics.joinToString(", ")}"
        }
        return requested.distinct()
    }

    private fun count(o: JSONObject, key: String): String? =
        (o.opt(key) as? Number)?.toLong()?.takeIf { it >= 0 }?.toString()

    private fun label(o: JSONObject, key: String): String? = (o.opt(key) as? String)
        ?.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ")?.trim()?.takeIf(String::isNotEmpty)?.take(100)

    fun collectionStatus(report: JSONObject): String = buildString {
        appendLine("공개 연구 자료 수집 기록 (AI 분석 없음)")
        appendLine("날짜: ${label(report,"date") ?: "미확인"}")
        appendLine("새로 저장한 자료: ${count(report,"items") ?: "미확인"}건")
        if (report.optBoolean("stopped")) appendLine("사용자 중단 — 일부 출처만 처리했습니다.")
        val sources = report.optJSONArray("sources")
        if (sources == null || sources.length() == 0) appendLine("처리된 출처 없음")
        else for (i in 0 until minOf(sources.length(), 30)) {
            val src = sources.optJSONObject(i) ?: continue
            appendLine("- ${label(src,"name") ?: "미확인"}: " +
                if (src.has("error")) "실패 — ${label(src,"error") ?: "미확인"}" else "새 자료 ${count(src,"count") ?: "미확인"}건")
        }
        append("저장된 자료는 매일 공부 화면에서 확인하세요. 수집만으로 학습·검증 완료를 의미하지 않습니다.")
    }

    /**
     * [state]는 CheomdanAi.state()의 스냅샷. 자동 연구 설정과 앱의 공용 상태,
     * 마지막 저장 보고서를 구분한다. 설정 켜짐 자체로 수집 성공을 주장하지 않는다.
     */
    fun status(state: JSONObject): String = buildString {
        appendLine("매일 공부 상태")
        val auto = when (state.opt("dailyOn")) { true -> "켜짐"; false -> "꺼짐"; else -> "확인할 수 없음" }
        appendLine("자동 연구 설정: $auto")
        val selected = state.optJSONArray("topics")?.let { arr ->
            (0 until minOf(arr.length(), Feeds.topics.size * 2)).mapNotNull { arr.opt(it) as? String }
                .filter { it in Feeds.topics }.distinct()
        }.orEmpty()
        appendLine("선택한 분야: ${selected.joinToString(", ").ifEmpty { "확인할 수 없음" }}")
        val current = label(state, "status")
        val status = when (current) {
            "ready" -> "준비됨"; "studying" -> "공부 중"; "answering" -> "대답 중"
            "testing" -> "시험 중"; "copying" -> "파일 복사 중"; "opening" -> "모델 준비 중"
            "fetching" -> "다운로드 중"; "none" -> "모델 없음"; "failed" -> "모델 오류"
            "asleep" -> "쉬는 중"; else -> "확인할 수 없음"
        }
        appendLine("앱 공용 작업 상태: $status")
        if (current == "studying") label(state, "detail")?.let { appendLine("작업 상세: $it") }

        state.optJSONObject("collectionReport")?.let { appendLine(collectionStatus(it)); appendLine() }
        val report = state.optJSONObject("report")
        if (report == null || report.length() == 0) {
            append("저장된 연구 보고서가 없습니다. 아직 결과가 확인되지 않았습니다.")
            return@buildString
        }
        appendLine("마지막 저장 보고서 (${label(report, "date") ?: "날짜 미확인"})")
        appendLine("보고서 자료 수: ${count(report, "items") ?: "미확인"}")
        appendLine("작성 노트 수: ${count(report, "made") ?: "미확인"}")
        appendLine("제외 노트 수: ${count(report, "dropped") ?: "미확인"}")
        appendLine("남은 공부 자료 수: ${count(report, "left") ?: "미확인"}")
        val sources = report.optJSONArray("sources")
        if (sources == null || sources.length() == 0) {
            append("출처별 수집 기록 없음 — 성공 여부를 확인할 수 없습니다.")
            return@buildString
        }
        appendLine("출처별 기록 (${sources.length()}건; 보고서에 기록된 항목만 표시)")
        for (i in 0 until minOf(sources.length(), 50)) {
            val source = sources.optJSONObject(i)
            if (source == null) { appendLine("- 확인할 수 없는 출처 기록"); continue }
            val name = label(source, "name") ?: "출처 미확인"
            val topic = label(source, "topic")?.takeIf { it in Feeds.topics }?.let { "[$it] " }.orEmpty()
            val failure = source.has("error") && !source.isNull("error")
            val result = if (failure) "수집 실패: ${label(source, "error") ?: "오류 내용 미확인"}"
                else count(source, "count")?.let { "새 자료 ${it}건" } ?: "수집 결과 미확인"
            appendLine("- $topic$name — $result")
        }
        if (sources.length() > 50) appendLine("나머지 기록은 앱의 매일 공부 보고서에서 확인하세요.")
        append("현재 저장된 보고서의 실제 기록입니다. 다음 수집 성공을 보장하지 않습니다.")
    }
}
