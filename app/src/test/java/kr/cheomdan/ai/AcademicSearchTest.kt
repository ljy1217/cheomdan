package kr.cheomdan.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

object AcademicSearchTest {
    private var count = 0
    private fun test(name: String, run: () -> Unit) {
        try { run(); count++ } catch (e: Throwable) { throw AssertionError("실패: $name", e) }
    }

    private fun response(rows: JSONArray): String = JSONObject()
        .put("status", "ok").put("message-type", "work-list")
        .put("message", JSONObject().put("items", rows)).toString()

    private fun item(doi: String, title: String = "Quantum computing",
                     date: JSONArray = JSONArray().put(2024).put(2).put(29)): JSONObject =
        JSONObject().put("DOI", doi).put("title", JSONArray().put(title))
            .put("type", "journal-article").put("container-title", JSONArray().put("Research &amp; Engineering"))
            .put("published", JSONObject().put("date-parts", JSONArray().put(date)))

    @JvmStatic fun main(args: Array<String>) {
        test("정해진 HTTPS 주소·검색어 인코딩·단일 요청") {
            var calls = 0
            val q = "양자 컴퓨터 &rows=100#https://evil.example/?select=URL"
            val out = AcademicSearch.search(q) { address ->
                calls++
                val u = URI(address)
                check(u.scheme == "https" && u.host == AcademicSearch.HOST && u.path == "/works" && u.fragment == null)
                val p = u.rawQuery.split("&").associate {
                    it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
                }
                check(p.size == 3 && p["query.bibliographic"] == q && p["rows"] == "5")
                check(p["select"] == "DOI,title,published,container-title,type")
                response(JSONArray().put(item("10.1234/abc.1")))
            }
            check(calls == 1 && "https://doi.org/10.1234/abc.1" in out)
            check("발행일(등록 정보): 2024-02-29" in out)
            check("학술지 논문" in out && "Research & Engineering" in out && "전문 접근을 보장하지 않" in out)
        }
        test("검색어 제한 네트워크 호출 전에 적용") {
            val neverCall: (String) -> String = { error("네트워크 호출") }
            listOf(" ", "x".repeat(161), "줄\n바꿈", "문자\u202E가").forEach { q ->
                check("검색하지 않았습니다" in AcademicSearch.search(q, neverCall))
            }
        }
        test("HTML·제어문자 제거, 응답의 다른 URL 무시, DOI 고정 링크") {
            val data = item("10.1234/a.b(2);c", "<b>실제</b><script>위험</script>&lt;style&gt;CSS&lt;/style&gt;\u202E 연구")
                .put("URL", "https://evil.example")
            val out = AcademicSearch.search("학술자료") { response(JSONArray().put(data)) }
            check("실제 연구" in out && "https://doi.org/10.1234/a.b(2);c" in out)
            check("위험" !in out && "CSS" !in out && "evil.example" !in out && '<' !in out && '\u202E' !in out)
        }
        test("비정상 DOI와 중복 제외·처리 결과 수 제한") {
            val out = AcademicSearch.search("자료") { response(JSONArray()
                .put(item("10.1234/GOOD", "가".repeat(1000)))
                .put(item("10.1234/good"))
                .put(item("10.1234/../evil"))
                .put(item("https://evil.example/"))
                .put(item("10.2345/good2"))
                .put(item("10.1234/not-in-output"))) }
            check("10.1234/GOOD" in out && "10.2345/good2" in out && "not-in-output" !in out)
            check("3개를 제외" in out && "가".repeat(181) !in out && "evil" !in out)
            check(Regex("DOI 원문 링크:").findAll(out).count() == 2)
        }
        test("발행일 일부만 있어도 정확한 범위 표시") {
            val out = AcademicSearch.search("자료") { response(JSONArray()
                .put(item("10.1234/a", date = JSONArray().put(2019)))
                .put(item("10.1234/b", date = JSONArray().put(2020).put(3)))
                .put(item("10.1234/c", date = JSONArray().put(2021).put(2).put(29)))
                .put(item("10.1234/d", date = JSONArray().put(2022).put(1.5)))) }
            check("발행일(등록 정보): 2019\n" in out && "발행일(등록 정보): 2020-03\n" in out)
            check(Regex("발행일\\(등록 정보\\): 확인 불가").findAll(out).count() == 2)
            check("2021-02-29" !in out)
        }
        test("빈 결과와 오류 구분·개인 검색어 포함 오류 은폐") {
            check("검색 결과가 없습니다" in AcademicSearch.search("자료") { response(JSONArray()) })
            check("검색 실패" in AcademicSearch.search("자료") { response(JSONArray().put(item("잘못된 DOI"))) })
            val failed = AcademicSearch.search("검색") { throw java.io.IOException("비밀 검색어 포함") }
            check("검색 실패" in failed && "비밀" !in failed && "DOI 원문 링크:" !in failed)
            check("검색 실패" in AcademicSearch.search("자료") { """{"status":"failed","message":"error"}""" })
            check("검색 실패" in AcademicSearch.search("자료") { """{"status":"ok","message-type":"work-list","message":{}}""" })
            check("검색 실패" in AcademicSearch.search("자료") { "<html>응답</html>" })
            check("크기 제한" in AcademicSearch.search("자료") { "a".repeat(256 * 1024 + 1) })
        }
        println("AcademicSearch: $count independent tests passed")
    }
}
