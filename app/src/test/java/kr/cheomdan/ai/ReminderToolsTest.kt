package kr.cheomdan.ai

import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Standalone JVM acceptance test; doesn't pretend to test Android's real notification timing. */
object ReminderToolsTest {
    private var tests = 0
    private fun checkCase(name: String, body: () -> Unit) {
        body()
        tests++
        println("PASS: $name")
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val dir = Files.createTempDirectory("cheomdan-reminder-test").toFile()
        try {
            val file = File(dir, "reminders.json")
            var now = Instant.parse("2026-12-22T01:00:00Z").toEpochMilli()
            val zone = ZoneId.of("Asia/Seoul")
            fun tools(path: File = file) = ReminderTools(path, { now }, { zone })
            fun id(result: String): String =
                Regex("ID: ([a-f0-9]{12})").find(result)?.groupValues?.get(1) ?: error("ID missing: $result")

            var meeting = ""
            var korean = ""
            checkCase("strict local-time save, durable ID and timezone") {
                val result = tools().add("2026-12-22 10:30 | 회의")
                check(result.startsWith("예약 저장 완료"))
                meeting = id(result)
                check(tools().nextDue() == Instant.parse("2026-12-22T01:30:00Z").toEpochMilli())
                check(tools().list().contains("2026-12-22 10:30 (Asia/Seoul)"))
                check(tools().list().contains(meeting))
            }
            checkCase("ISO and explicit Korean date input") {
                val result = tools().add("2026-12-22T11:00 | 코드 확인")
                check(result.startsWith("예약 저장 완료"))
                val result2 = tools().add("2026년 12월 22일 11시 30분 | 결과 보고")
                check(result2.startsWith("예약 저장 완료"))
                korean = id(result2)
            }
            checkCase("duplicate same title and instant does not create a second record") {
                val before = file.readText()
                val duplicate = tools().add("2026-12-22T10:30 | 회의")
                check(duplicate.startsWith("이미 등록"))
                check(id(duplicate) == meeting)
                check(file.readText() == before)
            }
            checkCase("past, invalid leap date, malformed and oversized title rejected atomically") {
                val before = file.readText()
                listOf(
                    "2026-12-22 10:00 | 지난 시간",
                    "2027-02-29 10:00 | 존재하지 않는 날짜",
                    "오늘 2시 | 모호한 시간",
                    "2026-12-22 25:00 | 잘못된 시간",
                    "2030-12-22 12:00 | 한도 초과",
                    "2026-12-22 11:00 |",
                    "2026-12-22 11:00 | " + "x".repeat(201),
                    "2026-12-22 11:00 | x\n제목"
                ).forEach { check(!tools().add(it).startsWith("예약 저장 완료")) }
                check(file.readText() == before)
            }
            checkCase("cancellation requires exact ID and persists across new tool instance") {
                val before = file.readText()
                check(tools().cancel(korean.take(4)).startsWith("예약 취소 실패"))
                check(file.readText() == before)
                check(tools().cancel(korean).startsWith("예약 취소 완료"))
                check(tools().list().contains("취소 | 결과 보고"))
                check(tools().cancel(korean).startsWith("이미 취소"))
            }
            checkCase("due claim only when arrived; no duplicate claims after reopen") {
                check(tools().claimDue().isEmpty())
                now = Instant.parse("2026-12-22T01:30:00Z").toEpochMilli()
                val due = tools().claimDue()
                check(due.size == 1 && due.single().id == meeting)
                check(tools().claimDue().isEmpty())
                check(tools().list().contains("알림 게시 여부 미확인"))
                check(tools().cancel(meeting).startsWith("이미 도래"))
            }
            checkCase("notification not allowed/failure preserved in due history") {
                tools().finishDelivery(meeting, false)
                check(tools().list().contains("알림 미게시 | 회의"))
                tools().finishDelivery(meeting, true)
                check(tools().list().contains("알림 미게시 | 회의")) // already finished state cannot be silently changed
            }
            checkCase("parallel callers claim same due work exactly once, nextDue skips arrived and cancelled") {
                now = Instant.parse("2026-12-22T03:00:00Z").toEpochMilli()
                val exec = Executors.newFixedThreadPool(6)
                try {
                    val claimed = exec.invokeAll((1..12).map { Callable { tools().claimDue() } })
                        .flatMap { it.get() }
                    check(claimed.size == 1)
                    check(claimed.single().title == "코드 확인")
                    tools().finishDelivery(claimed.single().id, true)
                    check(tools().list().contains("알림 게시 요청 완료 | 코드 확인"))
                    check(tools().nextDue() == null)
                } finally {
                    exec.shutdownNow()
                }
            }
            checkCase("daylight-saving gap and repeated local time rejected") {
                val dst = ReminderTools(File(dir, "dst.json"), { Instant.parse("2026-01-01T00:00:00Z").toEpochMilli() },
                    { ZoneId.of("America/New_York") })
                check(dst.add("2026-03-08 02:30 | 없는 시각").contains("없거나 두 번"))
                check(dst.add("2026-11-01 01:30 | 겹치는 시각").contains("없거나 두 번"))
                check(dst.nextDue() == null)
            }
            checkCase("damaged file remains byte-for-byte unchanged") {
                val broken = File(dir, "broken.json").apply { writeText("not-json") }
                val before = broken.readBytes()
                check(tools(broken).list().startsWith("예약 목록 오류"))
                check(tools(broken).add("2026-12-22 13:00 | 추가").startsWith("예약 저장 실패"))
                check(tools(broken).cancel("123456abcdef").startsWith("예약 취소 실패"))
                check(runCatching { tools(broken).claimDue() }.isFailure)
                check(before.contentEquals(broken.readBytes()))
            }
            checkCase("in-app history shows job lateness before actual claim") {
                val late = tools(File(dir, "late.json"))
                check(late.add("2026-12-22 12:30 | 별도 예약").startsWith("예약 저장 완료"))
                now = Instant.parse("2026-12-22T04:00:00Z").toEpochMilli()
                check(late.list().contains("도래 · OS 실행 대기"))
                check(late.claimDue().single().title == "별도 예약")
            }
            checkCase("active limit is explicit and old records preserved") {
                val limitedFile = File(dir, "limited.json")
                val limited = tools(limitedFile)
                for (i in 1..30) check(limited.add("2026-12-22 14:00 | 요청 $i").startsWith("예약 저장 완료"))
                val before = limitedFile.readBytes()
                check(limited.add("2026-12-22 14:00 | 초과").contains("너무 많습니다"))
                check(before.contentEquals(limitedFile.readBytes()))
            }
            println("ReminderToolsTest PASS $tests/12 (JVM; Android notification delivery not tested)")
            check(tests == 12)
        } finally {
            dir.deleteRecursively()
        }
    }
}
