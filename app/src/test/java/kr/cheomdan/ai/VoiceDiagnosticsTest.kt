package kr.cheomdan.ai

object VoiceDiagnosticsTest {
    @JvmStatic fun main(args: Array<String>) {
        val state = VoiceSession()
        var passed = 0
        fun test(name: String, body: () -> Unit) { body(); passed++; println("PASS: $name") }
        test("foreground only") { check(state.beginListen() == null); check(state.beginSpeak() == null); state.enter(); check(state.foreground) }
        test("mic sessions and explicit cancellation") {
            val token = state.beginListen()!!; check(state.listening(token)); state.stopListen(); check(!state.listening(token))
            val next = state.beginListen()!!; check(next != token && !state.listening(token))
        }
        test("TTS and microphone mutually exclusive") {
            val l = state.listen!!; val s=state.beginSpeak()!!; check(!state.listening(l) && state.speaking(s))
            val l2=state.beginListen()!!; check(!state.speaking(s) && state.listening(l2))
        }
        test("pause invalidates pending callbacks") {
            val l = state.listen!!; state.leave(); check(!state.listening(l) && state.beginListen()==null)
            state.enter(); val l2=state.beginListen()!!; check(l2 != l)
            val s=state.beginSpeak()!!; state.leave(); check(!state.speaking(s)); state.enter(); check(!state.speaking(s))
        }
        test("repeating same text must not allow old completion") {
            val first=state.beginSpeak()!!; val second=state.beginSpeak()!!
            check(first!=second && !state.speaking(first) && state.speaking(second))
        }
        test("closed activity cannot reactivate") { state.close(); state.enter(); check(state.closed && !state.foreground && state.beginSpeak()==null) }
        test("inactivity and absolute timeout") {
            check(!VoiceDiagnostics.timedOut(0,0,89_999))
            check(VoiceDiagnostics.timedOut(0,0,90_000))
            check(!VoiceDiagnostics.timedOut(0,599_000,599_999))
            check(VoiceDiagnostics.timedOut(0,599_000,600_000))
        }
        test("bounded retry errors") {
            check(VoiceDiagnostics.retryDelay(0)==350L)
            check(VoiceDiagnostics.retryDelay(1)==700L)
            check(VoiceDiagnostics.retryDelay(4)==4_000L)
            check(VoiceDiagnostics.retryDelay(5)==null)
            check(VoiceDiagnostics.recognitionError(6)==null)
            check(VoiceDiagnostics.recognitionError(7)==null)
            check(VoiceDiagnostics.recognitionError(9)!!.contains("권한"))
            check(VoiceDiagnostics.recognitionError(13)!!.contains("한국어"))
        }
        test("diagnostic reports blockers and does not claim hardware verified") {
            val d=VoiceDiagnostics.report(false,"사용 불가",false,false,false,"미시험","미시험")
            check("마이크 권한: 미허용" in d && "기기 내 음성 인식 서비스: 사용 불가" in d)
            check("직접 기기 시험 전에는 보장하지 않습니다" in d)
            check("마이크를 켜거나 음성을 재생하지 않습니다" in d)
        }
        test("chunk boundaries preserve Hangul and surrogate pairs") {
            val s="한글😀좋아요🚀다시"; val chunks=VoiceDiagnostics.chunks(s,3)
            check(chunks.joinToString("")==s)
            check(chunks.all { it.length<=3 && !Character.isHighSurrogate(it.last()) && !Character.isLowSurrogate(it.first()) })
        }
        test("dictation keeps final replacement and partial content on timeout") {
            val d=Dictation(); d.partial("한국"); d.partial("한국어 테스트"); d.commit("한국어 시험")
            check(d.text=="한국어 시험")
            d.partial("다음"); d.commit(""); check(d.text=="한국어 시험 다음")
            d.partial(" "); check(d.text=="한국어 시험 다음")
        }
        test("intentional repeated phrase remains intact") {
            val d=Dictation(); d.commit("테스트 문장입니다"); d.commit("테스트 문장입니다")
            check(d.text=="테스트 문장입니다 테스트 문장입니다")
        }
        println("VoiceDiagnosticsTest PASS $passed/12")
    }
}
