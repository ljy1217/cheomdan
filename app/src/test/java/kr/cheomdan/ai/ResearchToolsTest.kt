package kr.cheomdan.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

object ResearchToolsTest {
    private var count = 0
    private fun test(name: String, f: () -> Unit) {
        try { f(); count++ } catch (e: Throwable) { throw AssertionError("실패: $name", e) }
    }

    private fun fixture(rows: JSONArray): String =
        JSONObject().put("query", JSONObject().put("search", rows)).toString()

    private fun row(id: Long, title: String = "반도체", snippet: String = "<span class=\"searchmatch\">반도체</span> 연구 &amp; 발전",
                    date: String = "2026-12-14T01:02:03Z"): JSONObject =
        JSONObject().put("ns", 0).put("pageid", id).put("title", title).put("snippet", snippet).put("timestamp", date)

    @JvmStatic
    fun main(args: Array<String>) {
        test("공식 API 주소와 UTF-8 인코딩, 매개변수 삽입 방지") {
            var requests = 0
            val q = "양자 컴퓨터&action=edit#fragment?url=https://evil.example/"
            val result = ResearchTools.search(q) { endpoint ->
                requests++
                val u = URI(endpoint)
                check(u.scheme == "https" && u.host == ResearchTools.HOST && u.path == "/w/api.php" && u.fragment == null)
                val fields = u.rawQuery.split("&").associate {
                    it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
                }
                check(fields["action"] == "query" && fields["list"] == "search")
                check(fields["srsearch"] == q && fields["srlimit"] == "5" && fields.size == 8)
                fixture(JSONArray().put(row(123)))
            }
            check(requests == 1)
            check("https://ko.wikipedia.org/?curid=123" in result)
            check("2026-12-14T01:02:03Z" in result && "최신 뉴스 검색은 아닙니다" in result)
            check("반도체 연구 & 발전" in result && "<span" !in result)
        }
        test("검색어 제한은 네트워크 호출 전 검증") {
            val mustNotCall: (String) -> String = { error("네트워크 호출") }
            check("검색하지 않았습니다" in ResearchTools.search(" ", mustNotCall))
            check("검색하지 않았습니다" in ResearchTools.search("가".repeat(161), mustNotCall))
            check("검색하지 않았습니다" in ResearchTools.search("가\n나", mustNotCall))
        }
        test("외부 입력의 HTML과 제어문자 제거 및 고정 링크") {
            val r = row(7, "&lt;b&gt;문서&lt;/b&gt;", "안전<script>위험</script>&lt;style&gt;CSS&lt;/style&gt;\u202E텍스트 &amp; 글",
                "잘못된 날짜").put("url", "https://evil.example")
            val out = ResearchTools.search("검색") { fixture(JSONArray().put(r)) }
            check("문서" in out && "안전 텍스트 & 글" in out)
            check("확인 불가" in out && "curid=7" in out)
            check("위험" !in out && "CSS" !in out && "<" !in out && "evil.example" !in out && '\u202E' !in out)
        }
        test("응답 결과 수, 길이, 중복, namespace 제한") {
            val items = JSONArray().put(row(1, "가".repeat(1000), "나".repeat(5000)))
                .put(row(1)).put(row(-10)).put(row(2).put("ns", 1))
                .put(row(3)).put(row(4))
            val out = ResearchTools.search("검색") { fixture(items) }
            check(out.count { it == '=' } == 2)
            check("curid=1" in out && "curid=3" in out && "curid=4" !in out)
            check("3개를 제외" in out && "나".repeat(361) !in out && "가".repeat(121) !in out)
        }
        test("빈 결과는 검색 실패와 구분") {
            val out = ResearchTools.search("검색") { fixture(JSONArray()) }
            check("검색 결과가 없습니다" in out && "검색 실패" !in out)
            check("검색 실패" in ResearchTools.search("검색") { fixture(JSONArray().put(row(0))) })
        }
        test("접속 실패 및 오류 응답이 결과인 척하지 않음") {
            val failed = ResearchTools.search("검색") { throw java.io.IOException("비밀 검색어가 들어간 오류 주소") }
            check("검색 실패" in failed && "비밀" !in failed && "원문:" !in failed)
            check("검색 실패" in ResearchTools.search("검색") { """{"error":{"code":"bad","info":"fake result"}}""" })
            check("검색 실패" in ResearchTools.search("검색") { """{"query":{}}""" })
            check("검색 실패" in ResearchTools.search("검색") { "<html>오류</html>" })
            check("크기 제한" in ResearchTools.search("검색") { "x".repeat(256*1024+1) })
        }
        println("ResearchTools: ${count} independent tests passed")
    }
}
