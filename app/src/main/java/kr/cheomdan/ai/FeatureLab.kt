package kr.cheomdan.ai

/** The test screen accepts structured, user-entered values; it never executes model output. */
object FeatureLab {
    private fun line(raw: String, max: Int): String {
        val v = raw.trim()
        require(v.length in 1..max && v.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) { "입력 내용을 확인해 주세요." }
        return v
    }
    private fun doc(id: String): String {
        require(id.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "현재 분야의 자료를 선택하세요." }
        return "id:$id"
    }
    fun command(action: String, value: String = "", extra: String = ""): String {
        val q = when (action) {
            "files" -> "/파일목록"
            "read" -> "/파일읽기 ${doc(value)}"
            "analysis" -> "/파일분석 ${doc(value)}" + if (extra.isBlank()) "" else " | ${line(extra,120)}"
            "script" -> {
                require(value.toByteArray(Charsets.UTF_8).size in 1..4096 && value.length <= 3900 && value.isNotBlank()) { "프로그램은 3900자·4096바이트 이하로 작성하세요." }
                "/스크립트 ${value.trim()}"
            }
            "search" -> "/통합검색 ${line(value,160)}"
            "remind" -> {
                val time = line(value,16)
                require(time.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}"))) { "예약 날짜와 시간을 선택하세요." }
                "/예약 $time | ${line(extra,200)}"
            }
            "reminders" -> "/예약목록"
            "cancel" -> "/예약취소 ${line(value,64)}"
            "collect" -> "/자료수집"
            "daily" -> "/공부시작"
            "dailyStatus" -> "/공부상태"
            "autoOn" -> "/자동공부 켜기"
            "autoOff" -> "/자동공부 끄기"
            else -> throw IllegalArgumentException("지원하지 않는 기능입니다.")
        }
        check(ToolCommand.parse(q)?.kind !in setOf(null, ToolCommand.Kind.INVALID))
        return q
    }
}
