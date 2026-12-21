package kr.cheomdan.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import java.util.UUID

/** A private, local one-shot reminder. No network access and no program execution. */
data class ReminderRecord(
    val id: String,
    val title: String,
    val dueAt: Long,
    val createdAt: Long,
    val zone: String,
    val state: String = "pending",
    val delivery: String = "none"
)

/**
 * Durable reminder history. Every operation reloads the latest file under a process-wide lock.
 * A due record is saved BEFORE requesting a notification, so a restart cannot repeat the same
 * alert. If the process dies before posting, the record remains visible with unknown delivery.
 * This intentionally gives at-most-once notification attempts, not guaranteed delivery.
 */
class ReminderTools(
    private val file: File,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val localZone: () -> ZoneId = { ZoneId.systemDefault() }
) {
    private fun read(): List<ReminderRecord> {
        if (!file.exists()) return emptyList()
        require(file.isFile && file.length() in 1..MAX_FILE_BYTES) { "예약 저장 파일 형식 또는 크기 오류" }
        val json = JSONObject(file.readText(Charsets.UTF_8))
        require(json.getInt("version") == 1) { "지원하지 않는 예약 파일 버전" }
        val rows = json.getJSONArray("reminders")
        require(rows.length() <= MAX_RECORDS) { "예약 기록 한도 초과" }
        val ids = HashSet<String>()
        return (0 until rows.length()).map { index ->
            val item = rows.getJSONObject(index)
            val record = ReminderRecord(
                id = item.getString("id"),
                title = item.getString("title"),
                dueAt = item.getLong("dueAt"),
                createdAt = item.getLong("createdAt"),
                zone = item.getString("zone"),
                state = item.getString("state"),
                delivery = item.getString("delivery")
            )
            require(record.id.matches(ID_FORMAT) && ids.add(record.id)) { "잘못된 예약 ID" }
            require(validTitle(record.title) && record.dueAt > record.createdAt && record.createdAt >= 0) { "잘못된 예약 내용" }
            ZoneId.of(record.zone)
            require(record.state in STATES && record.delivery in DELIVERIES) { "잘못된 예약 상태" }
            require(if (record.state == "due") record.delivery != "none" else record.delivery == "none") {
                "서로 맞지 않는 예약 상태"
            }
            record
        }
    }

    /** Never overwrite a damaged or unsupported file. Atomic replacement also preserves the old file on write failure. */
    private fun write(records: List<ReminderRecord>) {
        val parent = requireNotNull(file.absoluteFile.parentFile)
        require(parent.exists() || parent.mkdirs()) { "예약 폴더를 만들 수 없음" }
        val array = JSONArray()
        records.forEach {
            array.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("dueAt", it.dueAt).put("createdAt", it.createdAt).put("zone", it.zone)
                .put("state", it.state).put("delivery", it.delivery))
        }
        val bytes = JSONObject().put("version", 1).put("reminders", array).toString().toByteArray(Charsets.UTF_8)
        require(bytes.size.toLong() <= MAX_FILE_BYTES) { "예약 저장 공간 한도 초과" }
        val tmp = File.createTempFile("reminder-", ".tmp", parent)
        try {
            FileOutputStream(tmp).use { stream -> stream.write(bytes); stream.fd.sync() }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    /** Explicit syntax, no guessed dates. E.g. 2027-01-25 14:30 | 회의 */
    fun add(spec: String): String {
        if (spec.length > 500) return "예약 실패: 예약 입력이 너무 깁니다."
        val sep = spec.indexOf('|')
        if (sep < 0) return USAGE
        val time = spec.substring(0, sep).trim()
        val title = spec.substring(sep + 1).trim()
        if (!validTitle(title)) return "예약 실패: 제목은 1~200자의 한 줄 문장으로 입력하세요."
        val at = DATE_FORMATS.firstNotNullOfOrNull { formatter ->
            runCatching { LocalDateTime.parse(time, formatter) }.getOrNull()
        } ?: return USAGE
        val zone = localZone()
        val offsets = zone.rules.getValidOffsets(at)
        if (offsets.size != 1) return "예약 실패: 이 시각은 해당 시간대에서 없거나 두 번 존재합니다. 다른 시각을 지정하세요."
        val due = runCatching { at.toInstant(offsets.single()).toEpochMilli() }.getOrNull() ?: return USAGE
        return synchronized(LOCK) {
            val now = clock()
            if (due <= now || due - now > MAX_DELAY_MS || now < 0L) return@synchronized "예약 실패: 현재보다 이후이면서 2년 이내의 시각만 예약할 수 있습니다."
            try {
                val all = read()
                if (all.size >= MAX_RECORDS) return@synchronized "예약 실패: 저장된 예약 기록 한도에 도달했습니다."
                if (all.count { it.state == "pending" } >= MAX_ACTIVE) return@synchronized "예약 실패: 예약 대기 중인 항목이 너무 많습니다."
                val existing = all.firstOrNull { it.state == "pending" && it.title == title && it.dueAt == due && it.zone == zone.id }
                if (existing != null) return@synchronized "이미 등록된 예약입니다. ID: ${existing.id}"
                val id = generateSequence { UUID.randomUUID().toString().replace("-", "").take(12) }
                    .first { value -> all.none { it.id == value } }
                val item = ReminderRecord(id, title, due, now, zone.id)
                write(all + item)
                "예약 저장 완료 · ID: $id\n${format(item)} | $title\n알림은 OS와 권한에 따라 늦거나 표시되지 않을 수 있습니다."
            } catch (_: Exception) {
                "예약 저장 실패: 기존 예약 파일을 읽거나 안전하게 저장할 수 없습니다."
            }
        }
    }

    /** Show due history even if notification permission is not granted, or a job ran late. */
    fun list(): String = synchronized(LOCK) {
        try {
            val all = read().sortedBy { it.dueAt }
            if (all.isEmpty()) return@synchronized "저장된 예약이 없습니다."
            val now = clock()
            val pending = all.filter { it.state == "pending" }
            val history = all.filter { it.state != "pending" }.reversed().take(10)
            buildString {
                appendLine("예약 ${all.size}개 (대기 ${pending.size}개)")
                (pending + history).forEach { item ->
                    val status = when (item.state) {
                        "cancelled" -> "취소"
                        "due" -> when (item.delivery) {
                            "posted" -> "도래 · 알림 게시 요청 완료"
                            "not_posted" -> "도래 · 알림 미게시"
                            else -> "도래 · 알림 게시 여부 미확인"
                        }
                        else -> if (item.dueAt <= now) "도래 · OS 실행 대기" else "예약 대기"
                    }
                    appendLine("${item.id} | ${format(item)} | $status | ${item.title}")
                }
                if (all.size > pending.size + history.size) appendLine("최근 이력 10개만 표시합니다.")
            }.trimEnd()
        } catch (_: Exception) {
            "예약 목록 오류: 저장 파일을 읽을 수 없습니다. 기존 파일은 변경하지 않았습니다."
        }
    }

    /** Exact durable ID only; ambiguous titles or abbreviations cannot cancel a reservation. */
    fun cancel(id: String): String = synchronized(LOCK) {
        val clean = id.trim().lowercase(Locale.ROOT)
        if (!clean.matches(ID_FORMAT)) return@synchronized "예약 취소 실패: 예약 목록에 표시된 정확한 ID를 입력하세요."
        try {
            val all = read()
            val item = all.firstOrNull { it.id == clean }
                ?: return@synchronized "예약 취소 실패: 해당 ID가 없습니다."
            if (item.state == "cancelled") return@synchronized "이미 취소된 예약입니다. ID: $clean"
            if (item.state != "pending") return@synchronized "이미 도래 처리된 예약은 취소할 수 없습니다. ID: $clean"
            write(all.map { if (it.id == clean) it.copy(state = "cancelled") else it })
            "예약 취소 완료 · ID: $clean"
        } catch (_: Exception) {
            "예약 취소 실패: 기존 예약 파일을 읽거나 안전하게 저장할 수 없습니다."
        }
    }

    fun nextDue(): Long? = synchronized(LOCK) { read().filter { it.state == "pending" }.minOfOrNull { it.dueAt } }

    /** The first caller durably claims every arrived reminder. Further callers cannot claim those IDs again. */
    fun claimDue(): List<ReminderRecord> = synchronized(LOCK) {
        val all = read()
        val now = clock()
        val due = all.filter { it.state == "pending" && it.dueAt <= now }.sortedBy { it.dueAt }
            .map { it.copy(state = "due", delivery = "unknown") }
        if (due.isEmpty()) return@synchronized emptyList()
        val byId = due.associateBy { it.id }
        write(all.map { byId[it.id] ?: it })
        due
    }

    /** Persist what happened to the posting attempt without retrying a notification after process death. */
    fun finishDelivery(id: String, posted: Boolean) = synchronized(LOCK) {
        val all = read()
        val record = all.firstOrNull { it.id == id && it.state == "due" && it.delivery == "unknown" }
            ?: return@synchronized
        write(all.map { if (it.id == record.id) it.copy(delivery = if (posted) "posted" else "not_posted") else it })
    }

    private fun format(record: ReminderRecord): String = DISPLAY_FORMAT.withZone(ZoneId.of(record.zone))
        .format(Instant.ofEpochMilli(record.dueAt))

    companion object {
        private val LOCK = Any()
        private const val MAX_RECORDS = 300
        private const val MAX_ACTIVE = 30
        private const val MAX_FILE_BYTES = 512 * 1024L
        private const val MAX_DELAY_MS = 2L * 366 * 24 * 60 * 60 * 1000
        private val ID_FORMAT = Regex("[a-f0-9]{12}")
        private val STATES = setOf("pending", "cancelled", "due")
        private val DELIVERIES = setOf("none", "unknown", "posted", "not_posted")
        private val DATE_FORMATS = listOf("uuuu-MM-dd HH:mm", "uuuu-MM-dd'T'HH:mm", "uuuu년 M월 d일 H시 mm분")
            .map { DateTimeFormatter.ofPattern(it, Locale.KOREAN).withResolverStyle(ResolverStyle.STRICT) }
        private val DISPLAY_FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm (VV)", Locale.KOREAN)
        const val USAGE = "예약 형식: 2027-01-25 14:30 | 회의 (기기의 현재 시간대, 미래 날짜로 입력)"
        private fun validTitle(title: String) = title.isNotBlank() && title.length <= 200 && title.none { it.isISOControl() }
    }
}
