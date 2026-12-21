package kr.cheomdan.ai

/** Pure foreground/operation guard. Old callbacks can never reactivate stopped voice work. */
internal class VoiceSession {
    private var serial = 0L
    var foreground = false
        private set
    var closed = false
        private set
    var listen: Long? = null
        private set
    var speak: Long? = null
        private set
    fun enter() { if (!closed) foreground = true }
    fun leave() { foreground = false; listen = null; speak = null }
    fun close() { leave(); closed = true }
    fun beginListen(): Long? = if (!foreground || closed) null else (++serial).also { listen = it; speak = null }
    fun beginSpeak(): Long? = if (!foreground || closed) null else (++serial).also { speak = it; listen = null }
    fun listening(token: Long) = foreground && !closed && listen == token
    fun speaking(token: Long) = foreground && !closed && speak == token
    fun stopListen() { listen = null }
    fun stopSpeak() { speak = null }
}

/** Diagnostics deliberately record statuses only, not dictated or spoken content. */
internal object VoiceDiagnostics {
    const val IDLE_MS = 90_000L
    const val MAX_SESSION_MS = 600_000L
    const val MAX_ERRORS = 4
    fun timedOut(startedAt: Long, heardAt: Long, now: Long) = now - heardAt >= IDLE_MS || now - startedAt >= MAX_SESSION_MS
    fun retryDelay(errors: Int): Long? = if (errors > MAX_ERRORS) null else (350L * (1L shl errors.coerceIn(0, MAX_ERRORS))).coerceAtMost(4_000L)
    // Stable public Android SpeechRecognizer error constants (see SpeechRecognizer API docs).
    fun recognitionError(code: Int): String? = when (code) {
        3 -> "마이크 입력 오류입니다. 다른 앱의 녹음을 멈추고 다시 시도해 주세요."
        9 -> "마이크 권한이 없습니다. 허용 후 마이크를 다시 눌러 주세요."
        12 -> "이 기기의 오프라인 한국어 음성 인식이 지원되지 않습니다."
        13 -> "오프라인 한국어 음성 인식 모델을 사용할 수 없습니다. 휴대폰 설정에서 지원되는지 확인해 주세요."
        8, 10 -> "음성 인식 서비스가 사용 중이거나 요청이 너무 많습니다. 잠시 뒤 다시 시도해 주세요."
        // Timeout, no match, client/server/network failures can be retried in the current explicit session.
        1, 2, 4, 5, 6, 7, 11 -> null
        else -> "음성 인식 오류($code)입니다. 마이크를 다시 눌러 주세요."
    }
    fun report(permission: Boolean, availability: String, foreground: Boolean, listening: Boolean, speaking: Boolean, lastListen: String, lastSpeak: String): String =
        """첨단 AI 음성 점검 (현재 앱 세션)
마이크 권한: ${if (permission) "허용" else "미허용"}
기기 내 음성 인식 서비스: $availability
앱 사용 상태: ${if (foreground) "화면에서 사용 중" else "화면 밖"}
마이크 요청: ${if (listening) "진행 중" else "없음"}
읽어 주기 요청: ${if (speaking) "진행 중" else "없음"}
최근 듣기 상태: $lastListen
최근 읽기 상태: $lastSpeak
이 점검은 마이크를 켜거나 음성을 재생하지 않습니다. 서비스가 있어도 한국어 모델, 실제 마이크 입력, 스피커의 소리와 음성 인식 정확도는 직접 기기 시험 전에는 보장하지 않습니다. 앱은 온라인 인식과 온라인 음성으로 자동 전환하지 않습니다."""
    /** Android TTS accepts a bounded UTF-16 length; never split a surrogate pair. */
    fun chunks(text: String, max: Int): List<String> {
        require(max >= 2)
        val out = mutableListOf<String>()
        var from = 0
        while (from < text.length) {
            var to = minOf(from + max, text.length)
            if (to < text.length && Character.isHighSurrogate(text[to-1]) && Character.isLowSurrogate(text[to])) to--
            out += text.substring(from, to)
            from = to
        }
        return out
    }
}
