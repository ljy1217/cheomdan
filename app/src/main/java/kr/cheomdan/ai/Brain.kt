package kr.cheomdan.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 두뇌. 나중에 다른 엔진으로 갈아 끼울 수 있게 앱의 나머지는 이 모양만 안다. */
interface Brain {
    val ready: Boolean
    /** context: 한 번에 볼 수 있는 토큰 수. null이면 모델 기본값. */
    fun open(model: File, gpu: Boolean, context: Int?)
    fun start(system: String, history: List<Msg>)
    /** 다 쓸 때까지 기다린다. 조각이 올 때마다 [onPiece]. */
    fun send(text: String, maxTokens: Int, onPiece: (String) -> Unit)
    fun cancel()
    fun tokens(): Int
    fun close()
}

/** Serializes native callbacks and bounds a missing terminal callback. */
internal class ReplyGate(private val onPiece: (String) -> Unit, private val idleMs: Long = 120_000, private val totalMs: Long = 600_000, private val cancelMs: Long = 15_000) {
    private val done = CountDownLatch(1)
    private val start = System.nanoTime()
    private val progress = AtomicLong(start)
    private val cancelAt = AtomicLong(0)
    private val cancelDone = CountDownLatch(1)
    private val lock = Any()
    private var closed = false
    private var failure: Throwable? = null
    fun piece(text: String) = synchronized(lock) {
        if (!closed && cancelAt.get() == 0L) { progress.set(System.nanoTime()); onPiece(text) }
    }
    fun finish(error: Throwable? = null) = synchronized(lock) {
        if (!closed) { failure = error; closed = true; done.countDown() }
    }
    fun requestCancel(): Boolean = synchronized(lock) { !closed && cancelAt.compareAndSet(0, System.nanoTime()) }
    fun cancelCompleted() { cancelDone.countDown() }
    fun cancellationRequested() = cancelAt.get() != 0L
    fun await() {
        while (!done.await(minOf(250, idleMs, totalMs, cancelMs), TimeUnit.MILLISECONDS)) {
            val now = System.nanoTime(); val c = cancelAt.get()
            val expired = (c != 0L && now - c >= TimeUnit.MILLISECONDS.toNanos(cancelMs)) ||
                now - progress.get() >= TimeUnit.MILLISECONDS.toNanos(idleMs) || now - start >= TimeUnit.MILLISECONDS.toNanos(totalMs)
            if (expired) finish(ReplyTimeout())
        }
        val cancellation = cancelAt.get()
        if (cancellation != 0L) {
            val left = TimeUnit.MILLISECONDS.toNanos(cancelMs) - (System.nanoTime() - cancellation)
            if (!cancelDone.await(left.coerceAtLeast(0), TimeUnit.NANOSECONDS)) throw ReplyTimeout()
        }
        synchronized(lock) { failure?.let { throw it } }
    }
}
internal class ReplyTimeout : IllegalStateException("두뇌의 응답이 멈췄습니다. 앱을 완전히 종료한 뒤 다시 열어 주세요.")

class LiteRtBrain(private val cacheDir: File) : Brain {
    private var engine: Engine? = null
    @Volatile private var talk: Conversation? = null
    @Volatile private var poisoned = false
    @Volatile private var active: ReplyGate? = null
    override val ready get() = engine != null && !poisoned

    override fun open(model: File, gpu: Boolean, context: Int?) {
        check(!poisoned) { "두뇌가 멈췄습니다. 앱을 완전히 종료한 후 다시 열어 주세요." }
        close()
        val e = Engine(EngineConfig(modelPath = model.absolutePath, backend = if (gpu) Backend.GPU() else Backend.CPU(), maxNumTokens = context, cacheDir = cacheDir.absolutePath))
        try { e.initialize() } catch (t: Throwable) { runCatching { e.close() }; throw t }
        engine = e
    }

    override fun start(system: String, history: List<Msg>) {
        check(!poisoned) { "앱을 완전히 종료한 후 다시 열어 주세요." }
        val e = checkNotNull(engine) { "모델이 열려 있지 않습니다." }
        val old = talk; talk = null
        old?.close()
        talk = e.createConversation(ConversationConfig(
            systemInstruction = Contents.of(system),
            initialMessages = history.map { if (it.role == "user") Message.user(it.text) else Message.model(it.text) },
            samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.7)
        ))
    }

    override fun send(text: String, maxTokens: Int, onPiece: (String) -> Unit) {
        check(!poisoned) { "앱을 완전히 종료한 후 다시 열어 주세요." }
        val c = checkNotNull(talk) { "대화가 준비되지 않았습니다." }
        val gate = ReplyGate(onPiece); active = gate
        try {
            c.sendMessageAsync(text, object : MessageCallback {
                override fun onMessage(message: Message) { runCatching { gate.piece(message.toString()) }.onFailure { gate.finish(ReplyTimeout()) } }
                override fun onDone() { gate.finish() }
                override fun onError(throwable: Throwable) { gate.finish(throwable) }
            }, maxOutputToken = maxTokens)
            gate.await()
        } catch (t: ReplyTimeout) {
            // Do not reuse a native session whose termination cannot be established.
            poisoned = true
            // Session is quarantined, so no new conversation can overlap this cleanup.
            if (!gate.cancellationRequested()) Thread { runCatching { c.cancelProcess() } }.apply { isDaemon = true; start() }
            throw t
        } finally { gate.finish(); active = null }
    }

    override fun cancel() {
        val gate = active ?: return; val c = talk ?: return
        if (gate.requestCancel()) Thread { try { c.cancelProcess() } catch (_: Throwable) { } finally { gate.cancelCompleted() } }.apply { isDaemon = true; start() }
    }
    override fun tokens(): Int = if (poisoned) 0 else runCatching { talk?.getTokenCount() ?: 0 }.getOrDefault(0)
    override fun close() {
        if (poisoned) return // process restart is required before touching this native session again
        runCatching { talk?.close() }; talk = null
        runCatching { engine?.close() }; engine = null
    }
}
