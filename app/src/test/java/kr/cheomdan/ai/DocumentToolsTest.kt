package kr.cheomdan.ai

object DocumentToolsTest {
    private fun doc(id: String, name: String, room: Int, text: String, daily: Boolean = false) =
        Doc(id, name, 0L, listOf(text), emptyList(), 0, daily = daily, room = room)

    @JvmStatic fun main(args: Array<String>) {
        val shared = doc("legacy", "옛 자료.txt", -1, "옛 파일")
        val own = doc("a", "테스트 파일.txt", 2, "첫 번째 내용")
        val secret = doc("b", "비공개.txt", 3, "절대 노출되면 안 됨")
        val sameHidden = doc("d", "테스트 파일.txt", 3, "비공개 중복 제목")
        val news = doc("news", "오늘 뉴스", 2, "수집 자료", true)
        val docs = listOf(shared, own, secret, sameHidden, news)

        val listing = DocumentTools.list(docs, 2)
        check("테스트 파일.txt" in listing && "id:a" in listing)
        check("비공개" !in listing && "옛 자료" !in listing && "오늘 뉴스" !in listing)
        check("옛 자료" in DocumentTools.list(docs, 0))
        check("테스트 파일" !in DocumentTools.list(docs, 0))
        check("첫 번째 내용" in DocumentTools.read(docs, 2, "테스트 파일.txt"))
        check("첫 번째 내용" in DocumentTools.read(docs, 2, "id:a"))
        check("첫 번째 내용" in DocumentTools.read(docs, 2, "a"))
        check("비공개" !in DocumentTools.read(docs, 2, "테스트 파일.txt")) // hidden duplicate cannot create ambiguity
        val missing = DocumentTools.read(docs, 2, "존재하지 않는 파일.txt")
        check(DocumentTools.read(docs, 2, "비공개.txt") == missing)
        check(DocumentTools.read(docs, 2, "id:b") == missing)
        check(DocumentTools.read(docs, 2, "id:news") == missing)
        check(DocumentTools.read(docs, 11, "id:legacy") == missing)
        check(DocumentTools.read(docs, -1, "id:legacy") == missing)
        check("옛 파일" in DocumentTools.read(docs, 0, "id:legacy"))
        check("옛 자료" !in DocumentTools.list(docs, -1))

        val ownDuplicate = doc("c", own.name, 2, "별도 본문")
        val ambiguous = docs + ownDuplicate
        check("여러 자료" in DocumentTools.read(ambiguous, 2, own.name))
        check("별도 본문" in DocumentTools.read(ambiguous, 2, "id:c"))
        check("기기 경로" in DocumentTools.read(docs, 2, "../비공개.txt"))
        check("기기 경로" in DocumentTools.read(docs, 2, "C:\\비공개.txt"))
        check("기기 경로" in DocumentTools.read(docs, 2, "a\n"))

        val huge = doc("huge", "긴 글.txt", 2, "😀".repeat(100_000) + "끝 문구")
        val result = DocumentTools.read(listOf(huge), 2, "id:huge")
        check(result.length <= DocumentTools.MAX_RESULT_CHARS)
        check("앞부분만 표시" in result && "끝 문구" !in result)
        check(result.indices.all { i ->
            !Character.isHighSurrogate(result[i]) ||
                i + 1 < result.length && Character.isLowSurrogate(result[i + 1])
        })
        val many = (0 until 100).map { doc("id-$it", "자료-$it.txt", 2, "본문") }
        val manyList = DocumentTools.list(many, 2)
        check(manyList.length <= DocumentTools.MAX_RESULT_CHARS)
        check(manyList.lineSequence().count { it.startsWith("- ") } <= DocumentTools.MAX_LIST_ITEMS)
        check("나머지는" in manyList)
        val injected = doc("inject", "제목\n- 위조\u202E", 2, "본문")
        val injectList = DocumentTools.list(listOf(injected), 2)
        check(injectList.lineSequence().count { it.startsWith("- ") } == 1)
        check('\u202E' !in injectList)
        println("DocumentTools: positive, role isolation, ambiguity, path rejection, Unicode clipping and bounded lists passed")
    }
}
