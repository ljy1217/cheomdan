package kr.cheomdan.ai

/** JVM host fixtures; no real model, network, user data or external actions. */
object CollaborationToolsTest {
    private var passed = 0
    private val failed = ArrayList<String>()
    private fun test(name: String, f: () -> Unit) {
        try { f(); passed++ } catch (e: Throwable) { failed += "$name: ${e.message}" }
    }

    @JvmStatic fun main(args: Array<String>) {
        test("11 isolated roles and a real supervisor callback") {
            val systems = ArrayList<String>()
            val prompts = ArrayList<String>()
            val caps = ArrayList<Int>()
            val question = "휴대폰 자료를 안전하게 분류하는 방법"
            val report = CollaborationTools.run(question, { s, p, n ->
                systems += s
                prompts += p
                caps += n
                if (systems.size < 12) "ROLE_SENTINEL_${systems.size.toString().padStart(2, '0')}"
                else "SUPERVISOR_SENTINEL"
            }, { false })
            val names = listOf("보안", "프로그램", "반도체", "양자", "영상", "디자인", "음악", "블록체인", "AI·알고리즘", "데이터·자료", "기술 연구")
            check(systems.size == 12 && systems.toSet().size == 12)
            check(prompts.take(11).distinct() == listOf("[사용자가 요청한 과제]\n$question\n[과제 끝]"))
            check(prompts.take(11).none { "ROLE_SENTINEL" in it })
            for (i in names.indices) {
                check("${(i + 1).toString().padStart(2, '0')} ${names[i]}" in systems[i])
                val marker = "ROLE_SENTINEL_${(i + 1).toString().padStart(2, '0')}"
                check(marker in prompts.last() && marker in report)
                check(caps[i] == CollaborationTools.SPECIALIST_TOKENS)
            }
            check("00 총사령관" in systems.last() && question in prompts.last())
            check(caps.last() == CollaborationTools.SUPERVISOR_TOKENS)
            check("SUPERVISOR_SENTINEL" in report && "실제 모델 호출: 12/12" in report && "유효 전문 의견: 11/11" in report)
            check("응답 수집 완료" in report && "검증된 사실이 아닙니다" in report)
            check("외부 검색·독립 실험·프로그램 실행·자료 열람은 수행하지 않았습니다" in report)
        }
        test("generator failure stops and preserves only accepted earlier answers") {
            var calls = 0
            val report = CollaborationTools.run("테스트", { _, _, _ ->
                calls++
                if (calls == 5) throw IllegalStateException("PRIVATE_ERROR_SENTINEL")
                "ANSWER_${calls}"
            }, { false })
            check(calls == 5 && "실제 모델 호출: 5/12" in report && "유효 전문 의견: 4/11" in report)
            check("부분 결과" in report && "05 영상 모델 응답 오류" in report)
            check("ANSWER_4" in report && "ANSWER_5" !in report && "PRIVATE_ERROR_SENTINEL" !in report)
            check("00 총사령관 —" !in report)
        }
        test("initial cancellation runs nothing") {
            var calls = 0
            val report = CollaborationTools.run("테스트", { _, _, _ -> calls++; "의견" }, { true })
            check(calls == 0 && "실제 모델 호출: 0/12" in report && "사용자 취소" in report)
        }
        test("cancellation during generation discards unconfirmed text") {
            var calls = 0
            var cancelled = false
            val report = CollaborationTools.run("테스트", { _, _, _ ->
                calls++
                if (calls == 3) cancelled = true
                "CANCEL_${calls}"
            }, { cancelled })
            check(calls == 3 && "유효 전문 의견: 2/11" in report && "사용자 취소" in report)
            check("CANCEL_2" in report && "CANCEL_3" !in report)
        }
        test("cancellation after specialists and before supervisor") {
            var calls = 0
            var checks = 0
            val report = CollaborationTools.run("테스트", { _, _, _ -> calls++; "의견" }, { ++checks == 23 })
            check(calls == 11 && "유효 전문 의견: 11/11" in report && "총사령관 검토를 시작하지 않았습니다" in report)
        }
        test("supervisor generation failure honestly reports partial") {
            var calls = 0
            val report = CollaborationTools.run("테스트", { _, _, _ ->
                calls++
                if (calls == 12) throw IllegalStateException("PRIVATE_ERROR")
                "의견"
            }, { false })
            check(calls == 12 && "유효 전문 의견: 11/11" in report && "총사령관 모델 응답 오류" in report)
            check("부분 결과" in report && "PRIVATE_ERROR" !in report && "00 총사령관 —" !in report)
        }
        test("blank specialist, blank supervisor and missing data never counted as completion") {
            for (emptyAt in listOf(2, 12)) {
                var calls = 0
                val report = CollaborationTools.run("테스트", { _, _, _ ->
                    calls++
                    if (calls == emptyAt) "<think>HIDDEN</think> " else "의견"
                }, { false })
                check(calls == 12 && "부분 결과" in report && "HIDDEN" !in report)
                if (emptyAt == 2) check("유효 전문 의견: 10/11" in report && "유효 응답 없음" in report)
                else check("총사령관의 유효 응답이 없습니다" in report)
            }
        }
        test("all blank skips supervisor") {
            var calls = 0
            val report = CollaborationTools.run("테스트", { _, _, _ -> calls++; "" }, { false })
            check(calls == 11 && "유효 전문 의견: 0/11" in report && "검토를 건너뛰었습니다" in report)
        }
        test("input bounds reject without calling generator") {
            for (input in listOf(" ", "가".repeat(CollaborationTools.MAX_TASK_TOKENS), "a".repeat(CollaborationTools.MAX_TASK_CHARS + 1))) {
                var calls = 0
                val report = CollaborationTools.run(input, { _, _, _ -> calls++; "의견" }, { false })
                check(calls == 0 && "시작 거부" in report)
            }
        }
        test("worst-case context and output limits, hidden and control characters filtered") {
            // Maximum heuristic-token inputs, including mixed ASCII/Korean rounding and long raw responses.
            val tasks = listOf("가".repeat(236), "a".repeat(592), "가".repeat(100) + "x".repeat(342))
            for (task in tasks) {
                check(Prompt.tokens(task) == CollaborationTools.MAX_TASK_TOKENS)
                var calls = 0
                var largest = 0
                val report = CollaborationTools.run(task, { system, prompt, n ->
                    calls++
                    val budget = Prompt.tokens(system) + Prompt.tokens(prompt) + n + 100
                    largest = maxOf(budget, largest)
                    check(budget <= 1280) { "context budget exceeded: $budget" }
                    "<think>HIDDEN</think>\u202E" + (if (calls % 2 == 0) "가" else "x").repeat(8000) + "TAIL_MARKER"
                }, { false })
                check(calls == 12) { "generation stopped with budget $largest" }
                check(report.length < 3500 && "출력 한도로 일부만 표시" in report)
                check("HIDDEN" !in report && "TAIL_MARKER" !in report && '\u202E' !in report)
                println("최대 컨텍스트 시험 예산: $largest/1280")
            }
        }
        println("CollaborationTools 시험: $passed/${passed + failed.size} 통과")
        failed.forEach { println("FAIL — $it") }
        check(failed.isEmpty()) { "CollaborationTools 검증 실패 ${failed.size}건" }
    }
}
