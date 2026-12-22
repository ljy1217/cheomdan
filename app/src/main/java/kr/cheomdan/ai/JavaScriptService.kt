package kr.cheomdan.ai

import android.app.Service
import android.content.Intent
import android.os.*
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean

/** Permissionless, non-exported isolated Android process; exactly one execution per
 * service instance. Watchdog runs independently of the interpreter thread. */
class JavaScriptService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val used = AtomicBoolean(false)
    private val finished = AtomicBoolean(false)
    private val watchdog = Runnable { if (!finished.get()) Process.killProcess(Process.myPid()) }
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (msg.what != RUN || !used.compareAndSet(false,true)) return@Handler true
        val reply = msg.replyTo ?: return@Handler true
        val code = msg.data.getString("source").orEmpty()
        main.postDelayed(watchdog, 5000L)
        Thread({
            try {
                val result = JavaScriptEngine.run(code)
                val message = Message.obtain(null, RESULT).apply { data = Bundle().apply { putString("result",result) } }
                reply.send(message)
            } catch (_: Throwable) {
                // Fail closed. Main process will report disconnect/timeout, never a fabricated result.
            } finally {
                finished.set(true)
                main.removeCallbacks(watchdog)
            }
        }, "cheomdan-js").start()
        true
    })
    override fun onBind(intent: Intent?): IBinder = inbox.binder
    override fun onDestroy() {
        main.removeCallbacks(watchdog)
        // This is an isolated service process, never the activity's process.
        if (!finished.get() && used.get()) Process.killProcess(Process.myPid())
        super.onDestroy()
    }
    companion object { const val RUN = 1; const val RESULT = 2 }
}
