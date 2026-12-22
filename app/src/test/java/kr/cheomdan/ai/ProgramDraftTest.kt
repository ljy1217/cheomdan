package kr.cheomdan.ai

object ProgramDraftTest {
    @JvmStatic fun main(args: Array<String>) {
        val root = kotlin.io.path.createTempDirectory("cheomdan-draft").toFile()
        try {
            val store = Store(root)
            check(store.programDraft(0) == "")
            val code = "const 값 = [1, 2, 3];\nprint(값.map(x => x * 2).join(','));"
            store.saveProgramDraft(0, code)
            store.saveProgramDraft(1, "print(99)")
            check(Store(root).programDraft(0) == code)
            check(Store(root).programDraft(1) == "print(99)")
            check(Store(root).programDraft(11) == "")
            check(runCatching { store.saveProgramDraft(12, code) }.isFailure)
            check(runCatching { store.saveProgramDraft(0, "가".repeat(2731)) }.isFailure)
            check(store.programDraft(0) == code)
            check(JavaScriptEngine.run(store.programDraft(0)) == "JavaScript 실행 완료\n2,4,6")
            store.saveProgramDraft(0, "")
            check(store.programDraft(0) == "")
            check(store.programDraft(1) == "print(99)")
            check(ToolCommand.parse("/개발실")?.kind == ToolCommand.Kind.WORKBENCH)
            check(ToolCommand.parse("/개발실실행")?.kind == ToolCommand.Kind.WORKBENCH_RUN)
            check(ToolCommand.parse("/개발실실행 print(1)")?.kind == ToolCommand.Kind.INVALID)
            println("PASS draft persistence, isolation, limits, actual JS execution, command validation")
        } finally { root.deleteRecursively() }
    }
}
