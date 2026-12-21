package kr.cheomdan.ai

import org.json.JSONArray
import org.json.JSONObject

/** 독립 호스트 테스트. 실제 사용자 데이터와 네트워크를 사용하지 않는다. */
object DailyToolsTest {
    private var passed = 0
    private val failed = ArrayList<String>()
    private fun test(name: String, f: () -> Unit) {
        try { f(); passed++ } catch (t: Throwable) { failed += "$name: ${t.message}" }
    }
    private fun fresh() = JSONObject().put("dailyOn", false)
        .put("topics", JSONArray(listOf("보안", "프로그램"))).put("status", "ready")
        .put("report", JSONObject.NULL)

    @JvmStatic fun main(args: Array<String>) {
        test("설정 분야 검증·중복 제거 순서 보존") {
            check(DailyTools.topics("보안, 프로그램，보안\nAI·알고리즘\n기술 연구") ==
                listOf("보안", "프로그램", "AI·알고리즘", "기술 연구"))
            check(DailyTools.topics(Feeds.topics.joinToString(",")) == Feeds.topics)
        }
        test("공백·미등록 분야·혼합 목록은 전체 거부") {
            for (input in listOf("", "  , \n", "비등록", "보안, 비등록", "보안".repeat(300))) {
                check(runCatching { DailyTools.topics(input) }.exceptionOrNull() is IllegalArgumentException)
            }
        }
        test("새 설치 상태에서 결과를 만들어내지 않음") {
            val result = DailyTools.status(fresh())
            check("자동 연구 설정: 꺼짐" in result)
            check("선택한 분야: 보안, 프로그램" in result)
            check("저장된 연구 보고서가 없습니다" in result)
            check("작성 노트 수: 0" !in result)
        }
        test("연구 중이면 공용 상태와 상세만 표시") {
            val result = DailyTools.status(fresh().put("dailyOn", true).put("status", "studying")
                .put("detail", "새 소식을 받는 중"))
            check("자동 연구 설정: 켜짐" in result)
            check("앱 공용 작업 상태: 공부 중" in result && "새 소식을 받는 중" in result)
            check("저장된 연구 보고서가 없습니다" in result)
        }
        test("보고서에 저장된 실제 건수와 실패 출처 구분") {
            val report = JSONObject().put("date", "2026-12-15").put("items", 7)
                .put("made", 3).put("dropped", 1).put("left", 4)
                .put("sources", JSONArray().put(JSONObject().put("name", "KISA 공지").put("topic", "보안").put("count", 2))
                    .put(JSONObject().put("name", "개발자 블로그").put("topic", "프로그램").put("error", "연결 지연")))
                .put("notes", JSONArray().put(JSONObject().put("text", "PRIVATE_SENTINEL")))
            val result = DailyTools.status(fresh().put("report", report))
            check("보고서 자료 수: 7" in result && "작성 노트 수: 3" in result)
            check("제외 노트 수: 1" in result && "남은 공부 자료 수: 4" in result)
            check("[보안] KISA 공지 — 새 자료 2건" in result)
            check("[프로그램] 개발자 블로그 — 수집 실패: 연결 지연" in result)
            check("2026-12-15" in result && "PRIVATE_SENTINEL" !in result)
        }
        test("비정상·미기록 항목을 성공이나 0으로 바꾸지 않음") {
            val r = JSONObject().put("sources", JSONArray().put(JSONObject.NULL)
                .put(JSONObject().put("name", "X").put("count", -3))
                .put(JSONObject().put("name", "Y").put("count", "8"))
                .put(JSONObject().put("name", "Z").put("error", 12)))
            val result = DailyTools.status(JSONObject().put("report", r))
            check("자동 연구 설정: 확인할 수 없음" in result)
            check("보고서 자료 수: 미확인" in result)
            check("X — 수집 결과 미확인" in result && "Y — 수집 결과 미확인" in result)
            check("Z — 수집 실패: 오류 내용 미확인" in result && "새 자료 8건" !in result)
        }
        test("빈 출처 목록은 성공으로 표시하지 않음") {
            val result = DailyTools.status(fresh().put("report", JSONObject().put("date", "2026-12-15").put("sources", JSONArray())))
            check("출처별 수집 기록 없음" in result && "성공 여부를 확인할 수 없습니다" in result)
        }
        println("DailyTools 시험: ${passed}/${passed + failed.size} 통과")
        failed.forEach { println("FAIL — $it") }
        check(failed.isEmpty()) { "DailyTools 검증 실패 ${failed.size}건" }
    }
}
