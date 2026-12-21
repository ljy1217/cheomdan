package kr.cheomdan.ai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject

/** User-initiated foreground-only, on-device speech recognition and TTS. Main thread only. */
class Voice(private val a: Activity, private val emit: (JSONObject) -> Unit) {
    private val session = VoiceSession()
    private var ear: SpeechRecognizer? = null
    private var mouth: TextToSpeech? = null
    private var mouthReady = false
    private var mouthGeneration = 0L
    private var saying = ""
    private var words = Dictation()
    private var trouble = 0
    private var startedAt = 0L
    private var heardAt = 0L
    private var lastListen = "미시험"
    private var lastSpeak = "미시험"
    private val listenLater = Handler(Looper.getMainLooper())
    private val speakLater = Handler(Looper.getMainLooper())
    private val useKeyboard = "이 기기에서는 오프라인 음성 인식 서비스를 사용할 수 없습니다. 글자로 입력해 주세요."

    private fun send(type: String, text: String) = emit(JSONObject().put("type", type).put("text", text))
    private fun permission() = a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun service(): Boolean? = if (Build.VERSION.SDK_INT < 31) false
        else runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(a) }.getOrNull()

    /** Inspection only, never starts microphone, recognizer, TTS, model download, or network. */
    fun diagnostics(): String = VoiceDiagnostics.report(permission(), when (service()) {
        true -> "감지됨 (한국어 작동 미보장)"
        false -> "사용 불가 (Android 12 이상 및 지원 서비스 필요)"
        null -> "조회 실패"
    }, session.foreground, session.listen != null, session.speak != null, lastListen, lastSpeak)

    fun enter() { session.enter() }

    /** Stop capture and keep visible input in the WebView. */
    private fun end(t: String) {
        stopCapture()
        lastListen = t.ifBlank { "중단됨 (입력 내용 보존)" }
        send("listenEnd", t)
    }

    fun listen() {
        if (!session.foreground || session.closed || a.isFinishing || a.isDestroyed) { send("listenEnd", "앱 화면에서 마이크를 다시 눌러 주세요."); return }
        if (session.listen != null) { end(""); return }
        stopSpeech()
        if (!permission()) { end("마이크 권한을 허용한 뒤 다시 눌러 주세요."); return }
        if (service() != true) { end(useKeyboard); return }
        val token = session.beginListen() ?: return
        words = Dictation(); trouble = 0
        startedAt = SystemClock.elapsedRealtime(); heardAt = startedAt
        lastListen = "기기 내 인식 요청"
        // Independent watchdog: even if recognizer callbacks disappear capture ends.
        val watchdog = object : Runnable {
            override fun run() {
                if (!session.listening(token)) return
                if (!permission()) { end("마이크 권한이 변경되어 듣기를 멈췄습니다."); return }
                if (VoiceDiagnostics.timedOut(startedAt, heardAt, SystemClock.elapsedRealtime())) {
                    end("음성 입력 시간이 지나 듣기를 멈췄습니다. 필요하면 다시 눌러 주세요."); return
                }
                listenLater.postDelayed(this, 1_000L)
            }
        }
        listenLater.postDelayed(watchdog, 1_000L)
        open(token)
    }

    private fun releaseEar() {
        val s = ear; ear = null
        runCatching { s?.cancel() }
        runCatching { s?.destroy() }
    }

    private fun open(token: Long) {
        if (!session.listening(token)) return
        if (!permission() || service() != true) { end("음성 인식 권한 또는 서비스가 변경되었습니다."); return }
        if (Build.VERSION.SDK_INT < 31) { end(useKeyboard); return }
        val want = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        // Optional segmented mode on supported devices only. Drop it after the first failure.
        if (Build.VERSION.SDK_INT >= 33 && trouble == 0) {
            want.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 30_000L)
            want.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
        }
        try {
            val s = SpeechRecognizer.createOnDeviceSpeechRecognizer(a); ear = s
            s.setRecognitionListener(object : RecognitionListener {
                private fun active() = session.listening(token) && ear === s
                private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                private fun tell() {
                    heardAt = SystemClock.elapsedRealtime()
                    trouble = 0
                    lastListen = "음성 인식 결과 수신 (정확도 별도 확인)"
                    send("heard", words.text)
                }
                private fun again(wait: Long) {
                    if (!active()) return
                    releaseEar() // invalidate all callbacks from this recognizer before starting another
                    listenLater.postDelayed({ if (session.listening(token)) open(token) }, wait)
                }
                override fun onPartialResults(b: Bundle?) { if (active()) { val t = best(b); if (t.isNotBlank()) { words.partial(t); tell() } } }
                override fun onSegmentResults(b: Bundle) { if (active()) { val t = best(b); words.commit(t); if (t.isNotBlank()) tell() } }
                override fun onEndOfSegmentedSession() { if (active()) { words.commit(""); again(350L) } }
                override fun onResults(b: Bundle?) {
                    if (!active()) return
                    val t = best(b); words.commit(t); if (t.isNotBlank()) tell(); again(350L)
                }
                override fun onError(e: Int) {
                    if (!active()) return
                    words.commit("")
                    val terminal = VoiceDiagnostics.recognitionError(e)
                    if (terminal != null) { end(terminal); return }
                    // No automatic language model download and no online fallback.
                    val delay = if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 500L
                        else VoiceDiagnostics.retryDelay(++trouble)
                    if (delay == null) end("음성 인식 오류가 반복됩니다($e). 입력한 내용은 남겼습니다.")
                    else { lastListen = "음성 인식 재시도 ($e)"; again(delay) }
                }
                override fun onReadyForSpeech(b: Bundle?) { if (active()) lastListen = "인식 서비스 준비 응답 (음성 입력 미확인)" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            s.startListening(want)
        } catch (_: Exception) { end("기기 내 음성 인식을 시작하지 못했습니다. 권한과 한국어 음성 인식 설정을 확인해 주세요.") }
    }

    private fun stopCapture() {
        session.stopListen()
        listenLater.removeCallbacksAndMessages(null)
        releaseEar()
    }
    fun stopListening() {
        if (session.listen != null) lastListen = "사용자가 중지함 (입력 내용 보존)"
        stopCapture()
    }

    private fun mark(t: String) { saying = t; send("speaking", t) }
    private fun releaseMouth() {
        val m = mouth; mouth = null; mouthReady = false; mouthGeneration++
        runCatching { m?.stop() }
        runCatching { m?.shutdown() }
    }
    private fun stopSpeech() {
        val wasActive = session.speak != null
        session.stopSpeak()
        speakLater.removeCallbacksAndMessages(null)
        // Pending initialisation is invalidated and its allocated engine is shut down too.
        if (!mouthReady) releaseMouth() else runCatching { mouth?.stop() }
        if (wasActive) lastSpeak = "읽기 중단됨"
        if (saying.isNotEmpty()) mark("")
    }
    private fun fail(t: String) {
        stopSpeech(); lastSpeak = t; send("toast", t)
    }

    /** Blank text is an explicit stop; only foreground, explicit user requests may speak. */
    fun say(text: String) {
        if (text.isBlank()) { stopSpeech(); return }
        if (!session.foreground || session.closed || a.isFinishing || a.isDestroyed) return
        if (session.listen != null) end("")
        stopSpeech()
        val token = session.beginSpeak() ?: return
        mark(text); lastSpeak = "기기 내 읽기 준비 요청"
        if (mouthReady && mouth != null) { speak(token); return }
        val generation = ++mouthGeneration
        try {
            mouth = TextToSpeech(a.applicationContext) { status ->
                // Handler.post avoids synchronous callback before mouth assignment.
                speakLater.post {
                    if (generation != mouthGeneration || !session.speaking(token)) return@post
                    if (status == TextToSpeech.SUCCESS && mouth != null) {
                        mouthReady = true; speak(token)
                    } else { releaseMouth(); fail("한국어 읽기 서비스를 초기화하지 못했습니다.") }
                }
            }
            speakLater.postDelayed({
                if (generation == mouthGeneration && session.speaking(token) && !mouthReady) {
                    releaseMouth(); fail("읽기 서비스 준비 시간이 초과되었습니다.")
                }
            }, 12_000L)
        } catch (_: Exception) { releaseMouth(); fail("읽기 서비스를 시작하지 못했습니다.") }
    }

    private fun speak(token: Long) {
        if (!session.speaking(token)) return
        val m = mouth ?: return
        try {
            val v = m.voices?.filter { it.locale.language == "ko" && !it.isNetworkConnectionRequired &&
                "notInstalled" !in it.features }?.maxByOrNull { it.quality }
            if (v == null || m.setVoice(v) != TextToSpeech.SUCCESS ||
                m.voice?.isNetworkConnectionRequired != false || m.voice?.locale?.language != "ko") {
                fail("기기 내 한국어 목소리가 없습니다. 휴대폰 설정에서 오프라인 한국어 음성을 확인해 주세요."); return
            }
            val input = plain(saying)
            val parts = VoiceDiagnostics.chunks(input, TextToSpeech.getMaxSpeechInputLength().coerceIn(2, 1500))
            val prefix = "voice-$token-"
            val endId = prefix + (parts.size - 1)
            val progress = m.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id == endId) speakLater.post {
                        if (session.speaking(token)) {
                            stopSpeech()
                            lastSpeak = "읽기 완료 응답 수신 (실제 스피커 소리 별도 확인)"
                        }
                    }
                }
                @Deprecated("안드로이드 구버전 호환") override fun onError(id: String?) { errorFor(id) }
                override fun onError(id: String?, code: Int) { errorFor(id) }
                private fun errorFor(id: String?) {
                    if (id?.startsWith(prefix) == true) speakLater.post {
                        if (session.speaking(token)) fail("음성 재생 오류입니다. 한국어 음성 설정을 확인해 주세요.")
                    }
                }
            })
            if (progress != TextToSpeech.SUCCESS) { fail("음성 재생 상태를 확인할 수 없습니다."); return }
            parts.forEachIndexed { i, p ->
                if (m.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, prefix + i) != TextToSpeech.SUCCESS) {
                    fail("음성 재생 요청이 거절되었습니다."); return
                }
            }
            lastSpeak = "기기 내 한국어 읽기 요청 접수"
        } catch (_: Exception) { fail("한국어 음성 재생을 준비하지 못했습니다.") }
    }

    private fun plain(t: String) = t.replace(Regex("(?s)```.*?```"), " 코드는 화면에서 봐 주세요. ")
        .replace(Regex("\\[\\d{1,2}\\]"), "").replace(Regex("[*#`|_]+"), " ").replace(Regex("-{3,}"), " ").ifBlank { " " }

    fun leave() {
        if (session.listen != null) end("")
        stopSpeech()
        session.leave()
        releaseMouth()
    }
    fun close() {
        leave()
        session.close()
    }
}
