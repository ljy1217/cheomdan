package kr.cheomdan.ai
import org.json.JSONObject
import java.io.File
/** 화면 시험용: 한 줄에 명령 하나. */
fun main(a: Array<String>) {
    val d = File(a[0]); val b = FakeBrain(); b.delay = 25
    b.script = { p -> when {
        "____" in p -> if ("[자료]" in p) listOf(Regex("CVE-[0-9-]+|12단|2026\\.[0-9]").find(p)?.value ?: "모름") else listOf("모름")
        "[할 일]" in p -> p.lines().filter { it.length in 20..200 && "자료" !in it }.take(3).map { "- $it\n" }
        "[자료]" in p -> "하이브리드 본딩은 **구리 패드를 직접 붙이는** 적층 기술입니다. [1]\n\n- 범프가 없어 간격이 좁아집니다. [1]\n- 열 저항이 낮아집니다.\n\n| 방식 | 간격 |\n|---|---|\n| 범프 | 40µm |\n| 하이브리드 | 10µm 이하 |\n\n```js\nconst x = \"<img src=x onerror=alert(1)>\";\n```\n<script>window.hacked=1</script>".split(Regex("(?<= )"))
        else -> "안녕하세요. 무엇이든 편하게 말씀해 주세요. <img src=x onerror='window.hacked=1'>".split(Regex("(?<= )")) } }
    val j = CheomdanAi(d, b) { println(it); System.out.flush() }; j.boot()
    while (true) { val l = readLine() ?: break; val o = JSONObject(l); val x = o.getJSONObject("a")
        when (o.getString("n")) { "hello" -> j.refresh(); "ask" -> j.ask(x.getString("text"), x.optString("doc").ifEmpty { null }); "stop" -> j.stop(); "again" -> j.again(); "newChat" -> j.newChat(); "openChat" -> j.openChat(x.getString("id")); "deleteChat" -> j.deleteChat(x.getString("id")); "remember" -> j.addMemory(x.getString("text")); "forget" -> j.deleteMemory(x.getString("id")); "fix" -> j.fix(x.getString("question"), x.getString("right")); "source" -> j.source(x.getString("doc"), x.getInt("chunk")); "notes" -> j.notes(x.getString("id")); "study" -> j.study(); "exam" -> j.exam(); "daily" -> j.daily(true, web = { u -> if ("knvd" in u) a[2].let { File(it).readText() } else if ("cisa" in u) throw java.io.IOException("거절 403") else if ("samsung" in u) File(a[3]).readText() else "<rss/>" }); "set" -> j.setOption(x.getString("key"), x.getString("value"))
            "fetchModel" -> j.fetchModel(1L shl 40, Fetch(a[1], false))
            "pickModel" -> j.importModel("gemma-4-E2B-it.litertlm", 2, 1L shl 40) { "ok".byteInputStream() }
            "pickDoc" -> j.addDoc("HBM 적층 기술 정리.pdf", "하이브리드 본딩은 구리 패드를 직접 붙여 범프 없이 적층하는 기술이다.\n\n열압착 본딩은 열과 압력으로 범프를 붙이는 방식이다.\n\n" + (1..40).joinToString("\n\n") { "공정 ${it}단계에서는 웨이퍼를 ${it * 5}도로 데운 뒤 표면을 평탄하게 연마한다." }) } }
}
