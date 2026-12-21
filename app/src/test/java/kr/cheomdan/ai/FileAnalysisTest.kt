package kr.cheomdan.ai

object FileAnalysisTest {
    private fun doc(id: String, name: String, room: Int, vararg chunks: String, daily: Boolean = false) =
        Doc(id, name, 0L, chunks.toList(), emptyList(), 0, daily = daily, room = room)

    @JvmStatic fun main(args: Array<String>) {
        val a = doc("a", "연구.txt", 2, "AI 연구\n자료 AI", "AI 결과")
        val hidden = doc("b", "비밀.txt", 3, "다른 방 암호")
        val hiddenDupe = doc("c", "연구.txt", 3, "비밀")
        val archived = doc("d", "옛 파일.txt", -1, "이전 자료")
        val daily = doc("daily", "뉴스.txt", 2, "뉴스 결과", daily = true)
        val docs = listOf(a, hidden, hiddenDupe, archived, daily)
        val summary = FileAnalysis.analyze(docs, 2, "연구.txt")
        check("UTF-16 문자 단위: 16개" in summary)
        check("내용 있는 줄: 3개" in summary && "공백 기준 낱말: 6개" in summary)
        check("대표 본문 발췌" in summary && "조각 2: AI 결과" in summary)
        check(summary == FileAnalysis.analyze(docs, 2, "id:a"))
        val search = FileAnalysis.analyze(docs, 2, "id:a | ai")
        check("일치: 3회" in search && "조각 1, 문자 위치 1" in search &&
            "조각 1, 문자 위치 10" in search && "조각 2, 문자 위치 1" in search)
        check("일치: 0회" in FileAnalysis.analyze(docs, 2, "id:a | 없음"))
        val missing = FileAnalysis.analyze(docs, 2, "없는 자료")
        check(FileAnalysis.analyze(docs, 2, "id:b") == missing)
        check(FileAnalysis.analyze(docs, 2, "비밀.txt") == missing)
        check(FileAnalysis.analyze(docs, 2, "id:daily") == missing)
        check(FileAnalysis.analyze(docs, 2, "id:d") == missing)
        check(FileAnalysis.analyze(docs, -1, "id:d") == missing)
        check("이전 자료" in FileAnalysis.analyze(docs, 0, "id:d"))
        check("여러 자료" in FileAnalysis.analyze(docs + doc("same", "연구.txt", 2, "동일 이름"), 2, "연구.txt"))
        check("기기 경로" in FileAnalysis.analyze(docs, 2, "../비밀.txt"))
        check("검색어는" in FileAnalysis.analyze(docs, 2, "id:a | "))

        val huge = doc("huge", "긴 파일.txt", 2, "😀a".repeat(100_000))
        val largeResult = FileAnalysis.analyze(listOf(huge), 2, "id:huge | a")
        check("부분 통계" in largeResult && "추가 일치" in largeResult)
        check("처음 12개 발췌" in largeResult)
        check(largeResult.length <= FileAnalysis.MAX_RESULT_CHARS)
        check(largeResult.indices.all { idx ->
            !Character.isHighSurrogate(largeResult[idx]) ||
                idx + 1 < largeResult.length && Character.isLowSurrogate(largeResult[idx + 1])
        })

        val csv = doc("csv", "표.csv", 2, "이름,비고\n홍길동,\"쉼표,포함\"\n김길동,\"줄\n바꿈\"")
        val csvOut = FileAnalysis.analyze(listOf(csv), 2, "csv")
        check("기록 행: 3개" in csvOut && "열 범위: 2~2개" in csvOut)
        check("열 수 불일치" in FileAnalysis.analyze(listOf(doc("csv", "표.csv", 2, "a,b\nc")), 2, "csv"))
        check("해석하지 못했습니다" in FileAnalysis.analyze(listOf(doc("csv", "표.csv", 2, "a,\"b")), 2, "csv"))
        check("검사하지 않았습니다" in FileAnalysis.analyze(listOf(doc("csv", "표.csv", 2, "a,b", "c,d")), 2, "csv"))

        val json = doc("json", "목록.json", 2, "{\"count\":2,\"items\":[1,true,null],\"escaped\":\"\\u1234\"}")
        val jsonOut = FileAnalysis.analyze(listOf(json), 2, "json")
        check("최상위 값: 객체" in jsonOut && "속성(중복 키 포함): 3개" in jsonOut)
        check("최상위 항목: 2개" in FileAnalysis.analyze(listOf(doc("json", "목록.json", 2, "[-1.2e+3, {}]")), 2, "json"))
        check("해석하지 못했습니다" in FileAnalysis.analyze(listOf(doc("json", "목록.json", 2, "[1,]")), 2, "json"))
        check("해석하지 못했습니다" in FileAnalysis.analyze(listOf(doc("json", "목록.json", 2, "{\"a\":01}")), 2, "json"))
        check("자원 한도" in FileAnalysis.analyze(listOf(doc("json", "목록.json", 2, "[".repeat(22) + "1" + "]".repeat(22))), 2, "json"))
        println("FileAnalysis: deterministic stored-text statistics, keyword positions, room isolation, bounds, CSV and strict JSON shape tests passed")
    }
}
