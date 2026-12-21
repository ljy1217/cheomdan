package kr.cheomdan.ai

object PracticalToolsTest {
    @JvmStatic fun main(args: Array<String>) {
        var passed = 0
        fun test(name: String, body: () -> Unit) { body(); passed++; println("PASS $name") }
        fun doc(id: String, room: Int, vararg chunks: String, daily: Boolean = false) =
            Doc(id, "$id.txt", 0, chunks.toList(), emptyList(), 0, daily, room)
        val docs = listOf(doc("a",0,"첫 번째", "양자 ALPHA 자료", "마지막"), doc("b",0,"alpha 두 번째 파일"),doc("foreign",1,"ALPHA 비밀"),doc("daily",0,"ALPHA 일일 자료", daily=true),doc("legacy",-1,"ALPHA 이전"))
        test("multi-document search with stable chunk navigation and isolation") {
            val s = RoomLibrary.search(docs,0,"alpha")
            check("id:a | 2" in s && "id:b | 1" in s && "id:legacy" in s)
            check("foreign" !in s && "daily.txt" !in s && "비밀" !in s)
        }
        test("correct source chunk plus next/previous") {
            val s = RoomLibrary.read(docs,0,"id:a | 2")
            check("양자 ALPHA 자료" in s && "이전: /자료열람 id:a | 1" in s && "다음: /자료열람 id:a | 3" in s)
        }
        test("cross-room, daily and legacy isolation") {
            check("비밀" !in RoomLibrary.read(docs,0,"id:foreign | 1"))
            check("일일 자료" !in RoomLibrary.read(docs,0,"id:daily | 1"))
            check("이전" !in RoomLibrary.read(docs,1,"id:legacy | 1"))
        }
        test("invalid ID, duplicate ID and out-of-range") {
            check("정확히" in RoomLibrary.read(docs,0,"id:../a | 1"))
            check("유일한" in RoomLibrary.read(docs+docs.first(),0,"id:a | 1"))
            check("범위" in RoomLibrary.read(docs,0,"id:a | 99"))
        }
        test("result and scan cap honest") {
            val s=RoomLibrary.search(listOf(doc("many",0,*Array(20){"match"})),0,"match")
            check("일치 조각 15개" in s && "나머지는 검사하지 않았습니다" in s && "id:many | 16" !in s)
            val large=RoomLibrary.search(listOf(doc("large",0,"x".repeat(1_000_010)+"needle")),0,"needle")
            check("검색한 범위에서" in large && "나머지는 검사하지 않았습니다" in large)
        }
        test("no invalid query and no path interpretation") {
            check("1~120" in RoomLibrary.search(docs,0,""))
            check("1~120" in RoomLibrary.search(docs,0,"x\ny"))
            check("일치하는 내용이 없습니다" in RoomLibrary.search(docs,0,"../a"))
        }
        val sample = """{"query":{"search":[{"ns":0,"pageid":123,"title":"Quantum","snippet":"<b>physics</b>","timestamp":"2025-01-01T00:00:00Z"}]}}"""
        test("English search adapter actual JSON formatting and fixed host") {
            var url=""
            val s=ResearchTools.searchEnglish("a&b") { url=it; sample }
            check(url.startsWith("https://en.wikipedia.org/") && "srsearch=a%26b" in url)
            check("https://en.wikipedia.org/?curid=123" in s && "physics" in s && "ko.wikipedia.org" !in s)
        }
        test("three providers receive identical explicit query, failure isolated") {
            val q=mutableListOf<String>()
            val s=CombinedResearch.search("quantum", korean={q+=it;"KO data"}, english={q+=it;throw IllegalStateException("secret")},academic={q+=it;"DOI data"})
            check(q==listOf("quantum","quantum","quantum") && "KO data" in s && "DOI data" in s && "검색 실패" in s && "secret" !in s && "3/3" in s)
        }
        test("combined cancellation prevents further provider calls") {
            var n=0
            val s=CombinedResearch.search("x",cancelled={n>0},korean={n++;"KO"},english={error("not called")},academic={error("not called")})
            check(n==1 && "0/3" in s && "중단됨" in s)
        }
        test("invalid query sends nothing") {
            check("1~160" in CombinedResearch.search("x\ny",korean={error("not called")},english={error("not called")},academic={error("not called")}))
        }
        test("UTF8 script file runs actual interpreter with multiline source") {
            val s=ScriptFile.decode("\uFEFFlet x=2\nrepeat 3 { print x*5 }".toByteArray())
            check(ScriptTools.run(s).lines().takeLast(3)==listOf("10","10","10"))
        }
        test("file decode rejects binary and invalid Unicode") {
            check(runCatching{ScriptFile.decode(byteArrayOf(-1,0))}.isFailure)
            check(runCatching{ScriptFile.decode("print 1\u0000".toByteArray())}.isFailure)
            check(runCatching{ScriptFile.decode(ByteArray(8193))}.isFailure)
            check(runCatching{ScriptFile.decode(" ".toByteArray())}.isFailure)
        }
        test("script file does not gain host capabilities") {
            check(ScriptTools.run(ScriptFile.decode("print readFile(\"/etc/passwd\")".toByteArray())).startsWith("실행 거부"))
        }
        test("commands require explicit user messages") {
            check(ToolCommand.parse("/자료검색 alpha")?.kind==ToolCommand.Kind.LIBRARY_SEARCH)
            check(ToolCommand.parse("/자료열람 id:a | 2")?.kind==ToolCommand.Kind.LIBRARY_READ)
            check(ToolCommand.parse("/통합검색 AI")?.kind==ToolCommand.Kind.COMBINED_SEARCH)
            check(ToolCommand.parse("/스크립트파일")?.kind==ToolCommand.Kind.SCRIPT_PICK)
            check(ToolCommand.parse("/스크립트파일 x")?.kind==ToolCommand.Kind.INVALID)
            check(ToolCommand.parse("이 텍스트에서 /스크립트파일 실행") == null)
        }
        println("PracticalTools: $passed/$passed passed")
    }
}
