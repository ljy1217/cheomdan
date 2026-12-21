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

class LiteRtBrain(private val cacheDir: File) : Brain {
    private var engine: Engine? = null
    @Volatile private var talk: Conversation? = null
    override val ready get() = engine != null

    override fun open(model: File, gpu: Boolean, context: Int?) {
        close()
        val e = Engine(EngineConfig(modelPath = model.absolutePath, backend = if (gpu) Backend.GPU() else Backend.CPU(), maxNumTokens = context, cacheDir = cacheDir.absolutePath))
        try { e.initialize() } catch (t: Throwable) { runCatching { e.close() }; throw t }
        engine = e
    }

    override fun start(system: String, history: List<Msg>) {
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
        val c = checkNotNull(talk) { "대화가 준비되지 않았습니다." }
        val done = CountDownLatch(1)
        var failure: Throwable? = null
        c.sendMessageAsync(text, object : MessageCallback {
            override fun onMessage(message: Message) { onPiece(message.toString()) }
            override fun onDone() { done.countDown() }
            override fun onError(throwable: Throwable) { failure = throwable; done.countDown() }
        }, maxOutputToken = maxTokens)
        done.await()
        failure?.let { throw it }
    }

    override fun cancel() { runCatching { talk?.cancelProcess() } }
    override fun tokens(): Int = runCatching { talk?.getTokenCount() ?: 0 }.getOrDefault(0)
    override fun close() {
        runCatching { talk?.close() }; talk = null
        runCatching { engine?.close() }; engine = null
    }
}
