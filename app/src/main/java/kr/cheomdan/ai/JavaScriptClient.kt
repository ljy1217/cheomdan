package kr.cheomdan.ai

import android.content.*
import android.os.*
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** No app objects, files or tokens cross the service boundary. Only requested
 * source and bounded text results. Every invocation uses a new isolated instance. */
object JavaScriptClient {
    fun run(context: Context, source: String, cancelled: () -> Boolean): String {
        if (source.isBlank() || source.toByteArray(Charsets.UTF_8).size > JavaScriptEngine.MAX_SOURCE_BYTES)
            return "JavaScript 실행 거부: 코드는 1~8192바이트까지 가능합니다."
        check(Looper.myLooper() != Looper.getMainLooper()) { "실행은 백그라운드에서만 가능합니다." }
        val app = context.applicationContext
        val result = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        fun finish(text: String) {
            if (result.compareAndSet(null,text)) latch.countDown()
        }
        val reply = Messenger(Handler(Looper.getMainLooper()) { m ->
            if (m.what == JavaScriptService.RESULT) {
                val text = m.data.getString("result")
                if (text != null && text.length <= 9000 && text.toByteArray(Charsets.UTF_8).size <= 9000) finish(text)
                else finish("JavaScript 실행 실패: 결과 형식이 올바르지 않습니다.")
            }
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (result.get() != null) return
                try {
                    Messenger(binder).send(Message.obtain(null,JavaScriptService.RUN).apply {
                        replyTo = reply; data = Bundle().apply { putString("source",source) }
                    })
                } catch (_: Exception) { finish("JavaScript 실행 실패: 격리 실행기와 연결하지 못했습니다.") }
            }
            override fun onServiceDisconnected(name: ComponentName) { finish("JavaScript 실행 중단: 격리 실행기가 종료되었습니다.") }
            override fun onBindingDied(name: ComponentName) { finish("JavaScript 실행 중단: 격리 실행기 연결이 종료되었습니다.") }
            override fun onNullBinding(name: ComponentName) { finish("JavaScript 실행 실패: 격리 실행기가 응답하지 않았습니다.") }
        }
        var bound = false
        return try {
            if (cancelled()) return "JavaScript 실행 취소"
            bound = app.bindIsolatedService(Intent(app,JavaScriptService::class.java), Context.BIND_AUTO_CREATE,
                "js" + UUID.randomUUID().toString().replace("-",""), app.mainExecutor, connection)
            if (!bound) return "JavaScript 실행 실패: 격리 실행기 시작에 실패했습니다."
            val start = SystemClock.elapsedRealtime()
            while (result.get() == null && SystemClock.elapsedRealtime() - start < 8000L && !cancelled()) latch.await(100,TimeUnit.MILLISECONDS)
            if (cancelled()) "JavaScript 실행 취소"
            else result.get() ?: "JavaScript 실행 중단: 제한 시간 내 응답이 없습니다."
        } catch (_: Exception) {
            "JavaScript 실행 실패: 격리 실행기를 사용할 수 없습니다."
        } finally {
            if (bound) runCatching { app.unbindService(connection) }
        }
    }
}
