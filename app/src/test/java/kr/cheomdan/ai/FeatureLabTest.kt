package kr.cheomdan.ai

import java.io.File
import org.json.JSONObject

object FeatureLabTest {
    @JvmStatic fun main(args: Array<String>) {
        try { test(); kotlin.system.exitProcess(0) } catch (t: Throwable) { t.printStackTrace(); kotlin.system.exitProcess(1) }
    }
    private fun test() {
        fun cmd(action: String, value: String = "", extra: String = "") =
            ToolCommand.parse(FeatureLab.command(action,value,extra))!!
        check(cmd("read","doc-1").argument == "id:doc-1")
        check(cmd("analysis","doc-1","양자").argument == "id:doc-1 | 양자")
        check(cmd("search","양자컴퓨터").kind == ToolCommand.Kind.COMBINED_SEARCH)
        check(cmd("remind","2027-01-01 09:00","시험").argument == "2027-01-01 09:00 | 시험")
        check(cmd("collect").kind == ToolCommand.Kind.DAILY_COLLECT)
        check(cmd("autoOn").argument == "켜기")
        check(ScriptTools.run(cmd("script","repeat 3 { print 2+3 }").argument).contains("5\n5\n5"))
        for (f in listOf<()->Any>({cmd("read","../secret")},{cmd("search","hello\n/예약")},{cmd("remind","tomorrow","x")},{cmd("unknown")},{cmd("script","a".repeat(4000))})) check(runCatching(f).isFailure)
        val root = kotlin.io.path.createTempDirectory("cheomdan-lab").toFile()
        try {
            val events = java.util.Collections.synchronizedList(ArrayList<JSONObject>())
            val ai = CheomdanAi(root,FakeBrain(),{"2026-12-15"}) { events += it }
            ai.boot(); ai.settle()
            check(ai.state().getString("status") == "none")
            val id = ai.addDoc("test.txt","양자 연구 자료\n정상 읽기")!!
            check(ai.documentRead("id:$id").contains("정상 읽기"))
            check(ai.documentAnalysis("id:$id | 양자").contains("양자"))
            // Real parser + durable daily store, fixture transport only.
            val xml = "<rss><channel><item><title>Fixture research</title><description>Test content</description><link>https://example.org/research</link></item></channel></rss>"
            val request = FeatureLab.command("collect")
            check(ai.collectOnly(request,0){xml}); ai.settle()
            val report = ai.state().getJSONObject("collectionReport")
            check(report.getInt("items") > 0)
            BackupValidation.check("daily.json",JSONObject().put("collectionReport",report).toString())
            check(runCatching { BackupValidation.check("daily.json",JSONObject().put("collectionReport",JSONObject().put("sources","bad")).toString()) }.isFailure)
            check(ai.state().isNull("report"))
            check(ai.state().getJSONArray("docs").objects().any { it.optBoolean("daily") })
            check(ai.collectOnly(request,0){xml}); ai.settle()
            check(ai.state().getJSONObject("collectionReport").getInt("items") == 0)
            check(DailyTools.status(ai.state()).contains("AI 분석 없음"))
            ai.setRoom(1)
            check(!ai.collectOnly(request,0){error("wrong room")})
            val restarted = CheomdanAi(root,FakeBrain(),{"2026-12-15"}){}
            check(restarted.state().getJSONObject("collectionReport").getInt("items") == 0)
            println("PASS feature lab validation, native script, file access, model-free collection, persistence, deduplication, room protection")
        } finally { root.deleteRecursively() }
    }
}
