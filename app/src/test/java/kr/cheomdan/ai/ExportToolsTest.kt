package kr.cheomdan.ai

object ExportToolsTest {
    @JvmStatic fun main(args: Array<String>) {
        var passed = 0
        fun test(name: String, body: () -> Unit) { body(); passed++; println("PASS $name") }
        val fence = "```"
        test("exact response preserved") {
            val text = "보고서\n한글😀\n"
            val p = ExportTools.answer(text)
            check(p.text == text && p.filename.endsWith(".txt") && p.mime == "text/plain")
        }
        test("source separated into actual files") {
            val p = ExportTools.codeBlocks("설명\n${fence}python\n    print(1)\n$fence\n${fence}json\n{}\n$fence")
            check(p.size == 2 && p[0].filename.endsWith(".py") && p[0].text == "    print(1)\n")
            check(p[1].filename.endsWith(".json") && p[1].text == "{}\n")
        }
        test("unclosed or blank code is not labelled complete") {
            check(ExportTools.codeBlocks("${fence}python\nx").isEmpty())
            check(ExportTools.codeBlocks("~~~java\n\n~~~").isEmpty())
        }
        test("long fence supports a shorter inner fence") {
            val p = ExportTools.codeBlocks("${fence}`markdown\n${fence}python\nprint(1)\n$fence\n${fence}`")
            check(p.single().text == "${fence}python\nprint(1)\n$fence\n")
        }
        test("no path derived from language or untrusted source") {
            check(ExportTools.codeBlocks("${fence}../../secret\nx\n$fence").isEmpty())
            val p = ExportTools.codeBlocks("${fence}weird\nx\n$fence").single()
            check(p.filename == "첨단AI-코드-1.txt")
        }
        test("bounds") {
            check(runCatching{ExportTools.answer("x".repeat(ExportTools.MAX_BYTES+1))}.isFailure)
            check(ExportTools.codeBlocks((1..20).joinToString("\n") { "${fence}txt\nx\n$fence" }).size == 16)
        }
        test("supported research links") {
            listOf("https://ko.wikipedia.org/?curid=123","https://en.wikipedia.org/?curid=44","https://doi.org/10.1000/123").forEach { check(ExportTools.researchUrl(it)==it) }
        }
        test("reject fabricated, credentialed and unsafe provider links") {
            listOf("http://doi.org/10.1000/123","https://doi.org.evil.test/10.1000/123","https://doi.org@evil.test/10.1000/123",
                "https://user@doi.org/10.1000/123","https://en.wikipedia.org/?curid=1&x=2","https://doi.org/10.1000/../x","https://doi.org/10.1000/123#fake").forEach {
                check(ExportTools.researchUrl(it)==null) { it }
            }
        }
        println("ExportTools: $passed/$passed passed")
    }
}
