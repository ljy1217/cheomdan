package kr.cheomdan.ai

import android.app.Activity
import android.content.Intent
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
import java.util.Locale

/** 말 듣기와 읽어 주기. 둘 다 기기 안에서 되는 것만 쓴다. 모두 화면 줄기(main)에서 부른다. */
class Voice(private val a: Activity, private val emit: (JSONObject) -> Unit) {
    private var ear: SpeechRecognizer? = null
    private var mouth: TextToSpeech? = null
    private var mouthReady = false
    private var saying = ""

    private var words = Dictation()
    private var trouble = 0
    private var heardAt = 0L
    private val later = Handler(Looper.getMainLooper())
    private val useKeyboard = "이 휴대폰에서는 인터넷 없이 한국어 듣기가 되지 않습니다. 키보드에 있는 마이크를 써 주세요."

    /** 듣기가 저절로 끝났다고 알린다. 지금까지 들은 글자는 화면에 남는다. */
    private fun end(t: String) { stopListening(); emit(JSONObject().put("type", "listenEnd").put("text", t)) }

    /** 멈추라고 할 때까지 듣는다. 말이 끊겨도 보내지 않고, 인식기가 끝내면 곧바로 이어서 듣는다. */
    fun listen() {
        say("")
        stopListening()
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(a)) { end(useKeyboard); return }
        words = Dictation(); trouble = 0; heardAt = SystemClock.elapsedRealtime(); a.window.decorView.keepScreenOn = true
        open()
    }

    private fun open() {
        val want = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR").putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 60_000)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 60_000)
        // 안드로이드 13부터는 쉬어도 끝내지 않고 토막토막 이어 주는 방식이 있다. 안 받아 주는 기기면 쓰지 않는다.
        if (Build.VERSION.SDK_INT >= 33 && trouble < 2) want.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
        try {
            val s = SpeechRecognizer.createOnDeviceSpeechRecognizer(a); ear = s
            s.setRecognitionListener(object : RecognitionListener {
                private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                private fun tell() { trouble = 0; heardAt = SystemClock.elapsedRealtime(); emit(JSONObject().put("type", "heard").put("text", words.text)) }
                private fun again(wait: Long) {
                    if (ear !== s) return
                    // 마이크를 켜 둔 걸 잊었을 때를 위해 1분 반 동안 아무 말이 없으면 멈춘다.
                    if (SystemClock.elapsedRealtime() - heardAt > 90_000) { end("말이 없어서 듣기를 멈췄습니다."); return }
                    if (wait == 0L) try { s.startListening(want); return } catch (_: Exception) { }
                    later.postDelayed({ if (ear === s) { runCatching { s.destroy() }; open() } }, maxOf(wait, 150))
                }
                override fun onPartialResults(b: Bundle?) { if (ear === s) { val t = best(b); if (t.isNotBlank()) { words.partial(t); tell() } } }
                override fun onSegmentResults(b: Bundle) { if (ear === s) { words.commit(best(b)); tell() } }
                override fun onEndOfSegmentedSession() { if (ear === s) { words.commit(""); again(0) } }
                override fun onResults(b: Bundle?) { if (ear === s) { words.commit(best(b)); if (words.text.isNotEmpty()) tell(); again(0) } }
                override fun onError(e: Int) {
                    if (ear !== s) return
                    words.commit("")
                    when (e) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> again(0)
                        12, 13 -> { // 한국어 꾸러미가 없음
                            if (Build.VERSION.SDK_INT >= 33) { runCatching { s.triggerModelDownload(want) }; end("한국어 듣기 꾸러미가 아직 없습니다. 휴대폰이 받기를 시작했으면 잠시 뒤 다시 눌러 주세요. 안 되면 키보드의 마이크를 써 주세요.") } else end(useKeyboard)
                        }
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> end("마이크를 쓸 수 있게 허용해 주세요.")
                        else -> if (++trouble > 5) end("듣기가 자꾸 끊깁니다($e). 들은 데까지는 남겨 두었습니다.") else again(300)
                    }
                }
                override fun onReadyForSpeech(b: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            s.startListening(want)
        } catch (_: Exception) { end(useKeyboard) }
    }

    /** 앱을 벗어날 때. 들은 글자를 화면에 남기고 멈춘다. */
    fun leave() { if (ear != null) end("") }
    fun stopListening() { val s = ear; ear = null; later.removeCallbacksAndMessages(null); a.window.decorView.keepScreenOn = false; runCatching { s?.cancel(); s?.destroy() } }

    private fun mark(t: String) { saying = t; emit(JSONObject().put("type", "speaking").put("text", t)) }
    private fun fail(t: String) { mark(""); emit(JSONObject().put("type", "toast").put("text", t)) }

    /** 빈 글이면 멈춘다. */
    fun say(text: String) {
        if (text.isBlank()) { mouth?.stop(); if (saying.isNotEmpty()) mark(""); return }
        mark(text)
        val m = mouth
        if (m == null) mouth = TextToSpeech(a.applicationContext) { ok -> a.runOnUiThread { if (ok == TextToSpeech.SUCCESS) { mouthReady = true; speak() } else { mouth = null; fail("읽어 주기를 쓸 수 없습니다.") } } }
        else if (mouthReady) speak()
    }

    private fun speak() {
        val m = mouth ?: return; val text = saying; if (text.isEmpty()) return
        val v = runCatching { m.voices }.getOrNull()?.filter { it.locale.language == "ko" && !it.isNetworkConnectionRequired && "notInstalled" !in it.features }?.maxByOrNull { it.quality }
        // Do not fall back to an online voice when private text is being read.
        if (v == null || m.setVoice(v) != TextToSpeech.SUCCESS || m.voice?.isNetworkConnectionRequired != false) {
            fail("기기 안에서 작동하는 한국어 목소리가 없습니다. 휴대폰 설정에서 오프라인 한국어 목소리를 설치해 주세요."); return
        }
        m.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { if (id == "end") a.runOnUiThread { if (saying == text) mark("") } }
            @Deprecated("안드로이드 구버전 호환") override fun onError(id: String?) { a.runOnUiThread { if (saying == text) mark("") } }
        })
        val parts = plain(text).chunked(1500)
        m.stop()
        parts.forEachIndexed { i, p -> m.speak(p, TextToSpeech.QUEUE_ADD, null, if (i == parts.lastIndex) "end" else "p$i") }
    }

    private fun plain(t: String) = t.replace(Regex("(?s)```.*?```"), " 코드는 화면에서 봐 주세요. ").replace(Regex("\\[\\d{1,2}\\]"), "").replace(Regex("[*#`|_]+"), " ").replace(Regex("-{3,}"), " ").ifBlank { " " }

    fun close() { stopListening(); mouth?.stop(); mouth?.shutdown(); mouth = null }
}
