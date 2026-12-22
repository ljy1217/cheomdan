package kr.cheomdan.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * 첨단 AI의 몸통. 안드로이드 화면을 모르므로 컴퓨터에서도 그대로 시험할 수 있다.
 * 두뇌 일은 [ai] 한 줄로만 세운다. 저장 자료는 [lock]으로 지킨다.
 */
class CheomdanAi(private val base: File, private val brain: Brain, private val today: () -> String = { LocalDate.now().toString() }, private val emit: (JSONObject) -> Unit) {
    private val root = File(base, "data")
    private val modelDir = File(base, "model").apply { mkdirs() }
    private val model = File(modelDir, "brain.litertlm")
    private val incoming = File(modelDir, "brain.next")
    private val part = File(modelDir, "brain.part")
    private val previous = File(modelDir, "brain.prev")
    private val opening = File(modelDir, "opening")
    private val lock = Any()
    private val ai = Executors.newSingleThreadExecutor { Thread(it, "cheomdan-ai") }
    private val store: Store
    private var settings: JSONObject
    private var memories: List<Memory>
    private var unknowns: List<Unknown>
    private var docs: List<Doc>
    private var daily: JSONObject
    private var quiz: JSONArray
    private var chatId: String
    private var messages: List<Msg>

    // 자료 색인: 조각과 노트를 한데 놓고 찾는다.
    private data class Entry(val doc: Doc, val chunk: Int, val note: Boolean)
    private var entries: List<Entry> = emptyList()
    private var index = Index(emptyList())

    @Volatile private var status = "none" // asleep none fetching copying opening ready answering studying failed
    @Volatile private var detail = ""
    @Volatile private var cancelled = false
    @Volatile private var toolUsesBrain = false
    @Volatile private var pauseStudy = false
    @Volatile private var onGpu = false
    @Volatile private var gpuProven = false
    @Volatile private var context = CONTEXT
    private var liveKey: String? = null
    private var liveLength = 0
    /** 진단용: 마지막 답의 속도. */
    @Volatile var speed = "아직 없음"; private set
    @Volatile private var openError = ""
    /** 받기 화면에 보일 글과 진단용 기록. */
    @Volatile private var fetchText = ""
    private val fetchLog = java.util.Collections.synchronizedList(ArrayList<String>())
    private fun log(t: String) { fetchLog += "${java.time.LocalTime.now().withNano(0)} $t"; while (fetchLog.size > 14) fetchLog.removeAt(0) }

    init {
        Backup.recover(root)
        store = Store(root)
        settings = store.settings(); memories = store.memories(); unknowns = store.unknowns(); docs = store.loadDocs(); daily = store.daily(); quiz = store.quiz()
        reindex()
        val first = store.chatList(currentRoom()).optJSONObject(0)
        chatId = first?.getString("id") ?: newId()
        messages = if (first != null) store.chat(chatId) else emptyList()
        incoming.delete()
        if (!model.exists() && previous.exists()) previous.renameTo(model) else previous.delete()
    }

    private fun reindex() {
        entries = docs.flatMap { d -> d.chunks.indices.map { Entry(d, it, false) } + d.notes.map { Entry(d, it.chunk, true) } }
        val texts = docs.flatMap { d -> d.chunks + d.notes.map { it.text } }
        index = Index(texts)
    }

    // ───────── 화면에 알리기

    fun state(): JSONObject = synchronized(lock) {
        JSONObject().put("type", "state").put("status", status).put("detail", detail).put("gpu", onGpu)
            .put("owner", settings.optString("owner")).put("about", settings.optString("about")).put("useDocs", settings.optBoolean("useDocs", true)).put("aloud", settings.optBoolean("aloud", true))
            .put("backend", settings.optString("backend", "auto")).put("model", settings.optString("model")).put("lastBackup", settings.optLong("lastBackup"))
            .put("note", fetchText).put("part", if (part.exists()) partPercent() else -1L).put("setup", settings.optBoolean("setup")).put("chat", chatId).put("chats", store.chatList(currentRoom()))
            .put("memories", JSONArray().apply { memories.reversed().forEach { put(JSONObject().put("id", it.id).put("text", it.text).put("fix", it.fix)) } })
            .put("unknowns", JSONArray().apply { unknowns.reversed().forEach { put(it.text) } })
            .put("dailyOn", settings.optBoolean("daily", false)).put("topics", JSONArray(topics())).put("topicCatalog", JSONArray(Feeds.topics)).put("report", daily.optJSONObject("report") ?: JSONObject.NULL).put("dailyLast", daily.optLong("last")).put("collectionReport", daily.optJSONObject("collectionReport") ?: JSONObject.NULL)
            .put("quiz", JSONArray().apply { for (i in maxOf(0, quiz.length() - 10) until quiz.length()) put(quiz.getJSONObject(i)) })
            .put("room", currentRoom()).put("roomNames", JSONArray(ROOM_NAMES))
            .put("dailyArticles", JSONArray().apply {
                var count = 0
                for (d in docs.filter { it.daily }) {
                    for (i in d.chunks.indices.reversed()) {
                        if (count >= 40) break
                        if (!inRoomChunk(d,i)) continue
                        put(JSONObject().put("doc",d.id).put("chunk",i)
                            .put("title",d.chunks[i].lineSequence().drop(1).firstOrNull()?.take(200) ?: d.name)
                            .put("topic",Feeds.topicOf(d.chunks[i]) ?: ""))
                        count++
                    }
                    if (count >= 40) break
                }
            })
            .put("docs", JSONArray().apply { docs.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("chars", it.chars).put("chunks", it.chunks.size).put("notes", it.notes.size).put("studied", it.studied).put("daily", it.daily).put("room", it.room)) } })
    }
    private fun push() = emit(state())
    private fun pushChat() = emit(synchronized(lock) { JSONObject().put("type", "chat").put("id", chatId).put("messages", JSONArray().apply { messages.forEach { put(Store.msgJson(it)) } }) })
    private fun toast(t: String) = emit(JSONObject().put("type", "toast").put("text", t))
    private fun set(s: String, d: String = "") { status = s; detail = d; push() }
    fun refresh() { push(); pushChat() }
    val busy get() = status == "answering" || status == "studying" || status == "copying" || status == "opening" || status == "fetching" || status == "testing" || status == "tooling"

    private fun guard(block: () -> Unit) { try { block() } catch (t: Throwable) { toast(say(t)) } }
    private fun say(t: Throwable): String = when (t) {
        is IllegalStateException, is IllegalArgumentException -> t.message?.takeIf { m -> m.any { Tokens.isHangul(it) } } ?: "처리하지 못했습니다. (${t.message?.take(120)})"
        is OutOfMemoryError -> "휴대폰 메모리가 모자랍니다. 더 작은 모델을 써 주세요."
        else -> "처리하지 못했습니다. (${(t.message ?: t.javaClass.simpleName).take(120)})"
    }

    // ───────── 두뇌 열기

    /** 앱을 켤 때. 지난번에 여는 도중 꺼졌으면 같은 방법을 또 쓰지 않는다. */
    fun boot() {
        if (!model.isFile) { set("none"); return }
        when (if (opening.isFile) opening.readText() else "") {
            "gpu" -> { save { put("gpuBad", true) }; opening.delete(); toast("그래픽칩으로 열다가 꺼져서, 이번에는 일반 방식으로 엽니다."); open() }
            "cpu" -> { opening.delete(); set("failed", "지난번에 모델을 여는 도중 앱이 꺼졌습니다. 이 모델이 휴대폰에 너무 클 수 있습니다.") }
            else -> open()
        }
    }

    fun open() { if (busy) return; set("opening", "두뇌를 깨우는 중"); ai.execute { if (tryOpen()) set("ready") } }

    private fun tryOpen(): Boolean {
        val want = synchronized(lock) { settings.optString("backend", "auto") }
        val bad = synchronized(lock) { settings.optBoolean("gpuBad") }
        val plans = ArrayList<Pair<Boolean, Int?>>()
        if (want != "cpu" && !bad) plans += true to CONTEXT
        plans += false to CONTEXT; plans += false to null
        var last: Throwable? = null
        liveKey = null
        for ((gpu, ctx) in plans) {
            try {
                opening.writeText(if (gpu) "gpu" else "cpu")
                brain.open(model, gpu, ctx)
                onGpu = gpu; context = ctx ?: SMALL_CONTEXT
                gpuProven = false
                opening.delete()
                return true
            } catch (t: Throwable) { last = t; opening.delete(); openError = "${if (gpu) "GPU" else "CPU"} ${ctx ?: "기본"}: ${t.javaClass.simpleName} ${t.message?.take(300)}" }
        }
        set("failed", "이 모델을 열지 못했습니다. ${last?.let { say(it) } ?: ""}".trim())
        return false
    }

    /** 모델 파일 가져오기. 새 모델이 열리지 않으면 쓰던 모델로 돌아간다. */
    fun importModel(name: String, size: Long, free: Long, input: () -> InputStream) {
        if (busy) { toast("지금 하는 일이 끝난 뒤에 바꿔 주세요."); return }
        if (!name.lowercase().endsWith(".litertlm")) { toast("이 파일은 두뇌가 아닙니다. gemma-4로 시작하고 .litertlm으로 끝나는 파일을 골라 주세요."); return }
        if (size > 0 && free < size + 300_000_000L) { toast("저장 공간이 모자랍니다. ${(size - free) / 1_000_000_000 + 1}GB쯤 비워 주세요."); return }
        set("copying", "0"); cancelled = false
        ai.execute {
            try {
                input().use { i -> incoming.outputStream().use { o ->
                    val buf = ByteArray(1 shl 20); var sum = 0L; var shown = -1L
                    while (true) {
                        val n = i.read(buf); if (n < 0) break
                        check(!cancelled) { "가져오기를 멈췄습니다." }
                        o.write(buf, 0, n); sum += n
                        val p = if (size > 0) sum * 100 / size else 0
                        if (p != shown) { shown = p; set("copying", p.toString()) }
                    }
                    check(sum > 0 && (size <= 0 || sum == size)) { "모델 파일을 끝까지 읽지 못했습니다." }
                } }
                install(name)
            } catch (t: Throwable) { incoming.delete(); recover(t) }
        }
    }

    private fun install(name: String) {
            brain.close(); liveKey = null
            previous.delete(); if (model.exists()) check(model.renameTo(previous)) { "기존 모델을 옮기지 못했습니다." }
            check(incoming.renameTo(model)) { "모델을 저장하지 못했습니다." }
            val oldBad = synchronized(lock) { settings.optBoolean("gpuBad") }
            save { put("gpuBad", false) }
            set("opening", "새 두뇌를 여는 중")
            if (tryOpen()) { previous.delete(); save { put("model", name) }; set("ready"); toast("두뇌를 연결했습니다.") }
            else if (previous.exists()) {
                val why = detail
                model.delete(); previous.renameTo(model); save { put("gpuBad", oldBad) }
                if (tryOpen()) set("ready")
                toast("새 모델이 열리지 않아 쓰던 모델로 돌아왔습니다. $why")
            }
    }

    private fun recover(t: Throwable) {
        if (!model.exists() && previous.exists()) previous.renameTo(model)
        toast(say(t))
        if (brain.ready) set("ready") else if (model.exists()) { set("opening", "쓰던 두뇌를 여는 중"); if (tryOpen()) set("ready") } else set("none")
    }

    /** 버튼 하나로: 두뇌를 받아서, 맞는지 확인하고, 연결까지. 멈추거나 끊기면 다음에 이어서 받는다. */
    fun fetchModel(free: Long) = fetchModel(free, Fetch(BRAIN_URL), BRAIN_SHA256, BRAIN_SIZE)

    internal fun fetchModel(free: Long, fetch: Fetch, expectedSha: String? = null, expectedSize: Long? = null) {
        if (busy) { toast("지금 하는 일이 끝난 뒤에 해 주세요."); return }
        val need = BRAIN_SIZE - part.length() + 500_000_000L
        if (free < need) { toast("저장 공간이 모자랍니다. ${(need - free) / 1_000_000_000 + 1}GB쯤 비워 주세요."); return }
        cancelled = false; fetchText = "받는 곳에 연결하는 중"; log("시작 ${part.length() / 1_000_000}MB부터, 빈 공간 ${free / 1_000_000}MB"); set("fetching", partPercent().toString())
        ai.execute {
            try {
                var sha: String? = expectedSha; var t0 = System.nanoTime(); var b0 = part.length()
                val done = fetch.run(part, { i ->
                    if (expectedSha != null) {
                        check((expectedSize == null || i.total == expectedSize) && (i.sha256 == null || i.sha256 == expectedSha)) { "공식 모델의 크기 또는 확인값이 다릅니다." }
                    } else if (i.sha256 != null) {
                        check(sha == null || sha == i.sha256) { "이어받는 파일의 확인값이 바뀌었습니다." }; sha = i.sha256
                    }
                    save { put("partTotal", i.total) }
                },
                    { sum, total ->
                        val dt = (System.nanoTime() - t0) / 1_000_000
                        if (dt >= 700 || sum == total) {
                            val speed = (sum - b0).coerceAtLeast(0) / dt.coerceAtLeast(1) / 1000.0; t0 = System.nanoTime(); b0 = sum
                            fetchText = "${sum / 1_000_000} / ${total / 1_000_000}MB · 초당 ${(speed * 10).toInt() / 10.0}MB"; set("fetching", (sum * 100 / total).toString())
                        }
                    }, { t -> log("${part.length() / 1_000_000}MB · $t"); if (t != "받는 중") { fetchText = t; set("fetching", partPercent().toString()) } }, { cancelled })
                if (!done) { set(if (brain.ready) "ready" else "none"); toast("받기를 멈췄습니다. 다시 누르면 이어서 받습니다."); return@execute }
                set("opening", "받은 두뇌를 확인하는 중")
                if (sha == null || Fetch.sha256(part) != sha) { part.delete(); log("확인값이 다름"); error("받은 파일이 손상됐습니다. 다시 눌러 받아 주세요.") }
                incoming.delete(); check(part.renameTo(incoming)) { "모델을 저장하지 못했습니다." }
                install(BRAIN_NAME)
            } catch (t: java.io.IOException) { log("포기: $t"); recover(IllegalStateException("인터넷이 끊겼습니다. 와이파이를 확인하고 다시 누르면 이어서 받습니다. (${t.message?.take(80)})")) }
            catch (t: Throwable) { log("오류: $t"); recover(t) }
        }
    }
    private fun partPercent(): Long { val t = settings.optLong("partTotal"); return if (t > 0) (part.length() * 100 / t).coerceIn(0, 100) else 0 }

    // ───────── 대화

    fun newChat() = guard { check(status != "tooling") { "도구 작업이 끝난 뒤 대화를 바꿔 주세요." }; if (status == "answering") { stop() }; synchronized(lock) { if (messages.isNotEmpty()) { chatId = newId(); messages = emptyList() } }; refresh() }
    fun openChat(id: String) = guard { check(status != "tooling") { "도구 작업이 끝난 뒤 대화를 바꿔 주세요." }; synchronized(lock) { check(store.chatRoom(id) == currentRoom()) { "현재 분야의 대화만 열 수 있습니다." }; if (status == "answering") stop(); messages = store.chat(id); chatId = id }; refresh() }
    fun deleteChat(id: String) = guard {
        check(status != "tooling") { "도구 작업이 끝난 뒤 대화를 지워 주세요." }
        if (status == "answering" && id == chatId) stop()
        synchronized(lock) { check(store.chatRoom(id) == currentRoom()) { "현재 분야의 대화만 지울 수 있습니다." }; store.deleteChat(id); if (id == chatId) { chatId = newId(); messages = emptyList() } }; refresh()
    }

    fun currentRoom(): Int = settings.optInt("room", 0)
    /** 옛 자료(방 -1)는 총사령관(0)에서만 찾는다. */
    private fun inRoom(d: Doc, n: Int = currentRoom()) = d.room == n || (d.room < 0 && n == 0)
    private fun inRoomChunk(d: Doc, chunk: Int, n: Int = currentRoom()) =
        if (d.daily) d.chunks.getOrNull(chunk)?.let { Feeds.matchesRoom(it, n) } == true else inRoom(d, n)
    private fun newsNotes(q: String, d: Doc): List<Note> {
        val want = Feeds.requestedTopics(q)
        return d.notes.filter { n -> inRoomChunk(d, n.chunk) &&
            (want.isEmpty() || Feeds.topicOf(d.chunks[n.chunk]) in want) }
    }
    fun setRoom(n: Int) = guard {
        require(n in ROOM_NAMES.indices) { "잘못된 전문 분야입니다." }
        check(status !in setOf("answering", "studying", "testing", "tooling")) { "작업을 마치거나 멈춘 뒤 분야를 바꿔 주세요." }
        if (n != currentRoom()) {
            synchronized(lock) {
                save { put("room", n) }
                val first = store.chatList(n).optJSONObject(0)
                chatId = first?.getString("id") ?: newId()
                messages = if (first != null) store.chat(chatId) else emptyList()
                liveKey = null
            }
            refresh()
        } else push()
    }
    fun moveDoc(id: String, room: Int) = guard {
        require(room in -1..11) { "방 번호는 0부터 11까지입니다." }
        synchronized(lock) {
            val d = docs.firstOrNull { it.id == id && !it.daily && inRoom(it) } ?: error("현재 분야에서 이동할 수 없는 자료입니다.")
            val n = d.copy(room = room); store.saveDoc(n); docs = docs.map { if (it.id == id) n else it }; reindex()
        }
        push()
    }

    data class ExportSelection(val room: Int, val chat: String, val index: Int, val time: Long, val items: List<ExportTools.Payload>)
    fun exportSelection(chat: String, index: Int, time: Long): ExportSelection = synchronized(lock) {
        check(chat == chatId) { "현재 대화에서 다시 선택하세요." }
        val m = messages.getOrNull(index)
        check(m != null && m.role == "assistant" && !m.stopped && m.time == time) { "완료된 답변만 저장할 수 있습니다." }
        ExportSelection(currentRoom(), chat, index, time, listOf(ExportTools.answer(m.text)) + ExportTools.codeBlocks(m.text))
    }
    fun exportStillCurrent(s: ExportSelection): Boolean = synchronized(lock) {
        if (currentRoom() != s.room || chatId != s.chat) return@synchronized false
        val m = messages.getOrNull(s.index)
        m != null && m.role == "assistant" && !m.stopped && m.time == s.time && m.text == s.items.first().text
    }

    fun documentList(): String = synchronized(lock) { DocumentTools.list(docs, currentRoom()) }
    fun documentRead(selector: String): String = synchronized(lock) { DocumentTools.read(docs, currentRoom(), selector) }
    fun librarySearch(query: String): String = synchronized(lock) { RoomLibrary.search(docs, currentRoom(), query) }
    fun libraryRead(spec: String): String = synchronized(lock) { RoomLibrary.read(docs, currentRoom(), spec) }
    fun programDraft(room: Int): String = synchronized(lock) {
        require(room == currentRoom()) { "현재 전문 분야에서만 코드를 열 수 있습니다." }
        store.programDraft(room)
    }
    fun saveProgramDraft(room: Int, source: String) = synchronized(lock) {
        require(room == currentRoom()) { "현재 전문 분야에서만 코드를 저장할 수 있습니다." }
        store.saveProgramDraft(room, source)
    }
    fun executeJavaScript(text: String, source: String, expectedRoom: Int, execute: (String, () -> Boolean) -> String): Boolean =
        runTool(text, { execute(source) { cancelled } }, expectedRoom = expectedRoom)
    fun combinedSearch(text: String, query: String, expectedRoom: Int): Boolean = runTool(text, { CombinedResearch.search(query, cancelled = { cancelled }) }, keepCancelledResult = true, expectedRoom = expectedRoom)
    fun documentAnalysis(spec: String): String = synchronized(lock) { FileAnalysis.analyze(docs, currentRoom(), spec) }

    fun collaborate(text: String, task: String): Boolean {
        if (currentRoom() != 0) { toast("총사령관 분야에서 협업을 시작해 주세요."); return false }
        var step = 0
        return runTool(text, {
            CollaborationTools.run(task, generate = { system, prompt, maxTokens ->
                check(!cancelled && brain.ready) { "두뇌가 준비되지 않았거나 작업이 중단되었습니다." }
                check(Prompt.tokens(system) + Prompt.tokens(prompt) + maxTokens + 100 <= context) { "협업 문맥 한도를 초과했습니다." }
                detail = "전문가 처리 중 ${++step}/12"; push()
                brain.start(system, emptyList())
                val raw = StringBuilder(); var overflow = false
                if (!cancelled) generate(prompt, maxTokens) { piece ->
                    if (cancelled || overflow || raw.length + piece.length > 8192) { overflow = !cancelled; brain.cancel() } else raw.append(piece)
                }
                check(!overflow) { "협업 응답 크기 한도를 초과했습니다." }
                check(!cancelled) { "협업이 중단되었습니다." }
                Prompt.visible(raw.toString()).trim()
            }, cancelled = { cancelled })
        }, usesBrain = true, keepCancelledResult = true)
    }

    /** Only the native user-command dispatcher calls this. The model is never allowed to execute a tool. */
    fun runTool(text: String, operation: () -> String, after: (() -> Unit)? = null, usesBrain: Boolean = false, keepCancelledResult: Boolean = false, expectedRoom: Int? = null): Boolean {
        val q = text.trim()
        if (q.length !in 1..4000 || ToolCommand.parse(q) == null) { toast("올바른 도구 명령을 입력해 주세요."); return false }
        val id: String; val previous: String; val previousDetail: String
        synchronized(lock) {
            if (expectedRoom != null && currentRoom() != expectedRoom) { toast("분야가 바뀌었습니다. 다시 요청해 주세요."); return false }
            if (busy || status == "asleep") { toast("지금 작업 중입니다. 끝난 뒤 다시 보내 주세요."); return false }
            if (usesBrain && currentRoom() != 0) { toast("총사령관 분야에서 협업을 시작해 주세요."); return false }
            if (usesBrain && (status != "ready" || !brain.ready)) { toast("두뇌 연결 후 실행해 주세요."); return false }
            previous = status; previousDetail = detail
            id = chatId
            val next = messages + Msg("user", q, System.currentTimeMillis())
            try { store.saveChat(id, next, currentRoom()) } catch (e: Exception) { toast(say(e)); return false }
            messages = next; cancelled = false; liveKey = null; toolUsesBrain = usesBrain; status = "tooling"; detail = "도구 작업"
        }
        refresh()
        ai.execute {
            var ok = false
            val outcome = try {
                if (cancelled) "도구 실행을 취소했습니다." else operation().also { ok = true }
            } catch (t: Throwable) { "도구 실패: " + say(t) }
            try {
                synchronized(lock) {
                    val out = if (cancelled && !keepCancelledResult) "결과 표시가 중단되었습니다. 이미 처리된 변경은 자동으로 되돌리지 않습니다. 상태를 확인하세요." else outcome.take(12000).ifBlank { "도구가 결과를 반환하지 않았습니다." }
                    if (chatId == id && messages.lastOrNull()?.role == "user" && messages.lastOrNull()?.text == q) {
                        val next = messages + Msg("assistant", out, System.currentTimeMillis(), stopped = cancelled)
                        store.saveChat(id, next, currentRoom()); messages = next
                    }
                }
            } catch (t: Exception) { toast(say(t)); ok = false }
            finally {
                synchronized(lock) { toolUsesBrain = false; if (status == "tooling") { status = if (usesBrain && !brain.ready) "failed" else previous; detail = if (status == "failed" && usesBrain) "두뇌 응답 오류. 앱을 다시 열어 주세요." else previousDetail } }
                refresh()
            }
            if (ok && !cancelled) after?.let { runCatching(it).onFailure { e -> toast(say(e)) } }
        }
        return true
    }

    fun ask(text: String, docId: String? = null) = guard {
        val q = text.trim(); if (q.isEmpty()) return@guard
        check(q.length <= 4000) { "질문이 너무 깁니다. 긴 글은 + 버튼으로 자료에 넣어 주세요." }
        if (status == "studying" || status == "testing") pauseStudy = true
        else check(status == "ready") { if (status == "answering") "답하는 중입니다." else "먼저 두뇌(모델)를 연결해 주세요." }
        val id: String
        synchronized(lock) {
            val name = docs.firstOrNull { it.id == docId && !it.daily && inRoom(it) }?.name
            check(docId == null || name != null) { "현재 분야에서 열 수 없는 자료입니다." }
            messages = messages + Msg("user", q, System.currentTimeMillis(), file = name, fileId = docId)
            id = chatId; store.saveChat(id, messages, currentRoom())
        }
        Prompt.rememberRequest(q)?.let { addMemory(it) }
        if (docId == null && status == "ready" && docs.none { it.daily && newsNotes(q, it).isNotEmpty() } && Regex("(오늘|새로|최신|매일|요즘).{0,12}(소식|뉴스|공부한|배운)").containsMatchIn(q)) {
            synchronized(lock) { messages = messages + Msg("assistant", "아직 공부한 새 소식이 없습니다. 왼쪽 위 ☰에서 '매일 공부'를 열고 '지금 공부하기'를 눌러 주세요. 몇 분 뒤에 다시 물어보시면 알려 드리겠습니다.", System.currentTimeMillis()); store.saveChat(id, messages, currentRoom()) }
            refresh(); return@guard
        }
        answer(id, docId)
    }

    fun again() = guard {
        check(status == "ready") { "지금은 할 수 없습니다." }
        check(synchronized(lock) { messages.lastOrNull { it.role == "user" }?.text?.let(ToolCommand::parse) == null }) { "도구는 자동 반복하지 않습니다. 필요한 명령을 다시 보내 주세요." }
        val id: String; val previous: Msg?; val attached: String?
        synchronized(lock) {
            previous = messages.lastOrNull()?.takeIf { it.role == "assistant" }
            val next = if (previous != null) messages.dropLast(1) else messages
            val q = next.lastOrNull()?.takeIf { it.role == "user" } ?: return@guard
            // Prefer the exact stored identifier. Legacy duplicate filenames are ambiguous.
            val matches = docs.filter { !it.daily && inRoom(it) && if (q.fileId != null) it.id == q.fileId else it.name == q.file }
            check(q.file == null || matches.size == 1) { "원래 첨부 자료를 확인할 수 없습니다. 파일을 다시 선택해 주세요." }
            attached = matches.singleOrNull()?.id; id = chatId
            messages = next; liveKey = null
            // The original response remains on disk until a successful replacement.
        }
        answer(id, attached, previous)
    }

    private fun answer(id: String, docId: String?, previous: Msg? = null) {
        val answerRoom = currentRoom()
        cancelled = false
        status = "answering"; refresh()
        ai.execute {
            val sources: List<Source>; val system: String; val prompt: String; val history: List<Msg>
            val raw = StringBuilder(); var shown = ""; var error: String? = null; var looped = false
            var src = emptyList<Source>()
            try {
                val reserve = if (context >= CONTEXT) 1100 else 300
                synchronized(lock) {
                    val all = if (id == chatId) messages else store.chat(id).let { if (previous != null && it.lastOrNull() == previous) it.dropLast(1) else it }
                    val q = all.last().text
                    val who = settings.optString("owner")
                    val about = Prompt.cut(settings.optString("about") + "\n현재 전문 분야: " + ROOM_NAMES[answerRoom.coerceIn(0, ROOM_NAMES.lastIndex)], 200)
                    system = if (context >= CONTEXT) Prompt.system(who, about, pickMemories(q, 900), today())
                        else Prompt.compactSystem(who, about, pickMemories(q, 100), today())
                    val room = context - reserve - Prompt.tokens(system) - Prompt.tokens(q) - 100
                    // Only an explicit follow-up may quote a previous tool result. Never treat it as model instructions.
                    val pastTool = all.getOrNull(all.size - 3)?.takeIf { it.role == "user" }?.let { ToolCommand.parse(it.text) }
                    val lastResult = all.getOrNull(all.size - 2)?.takeIf { it.role == "assistant" && !it.stopped }
                    val wantsToolResult = q.contains("직전 도구 결과") || (pastTool?.kind in setOf(ToolCommand.Kind.SEARCH, ToolCommand.Kind.ACADEMIC_SEARCH, ToolCommand.Kind.COMBINED_SEARCH) && q.contains("검색 결과"))
                    val toolResult = if (wantsToolResult && pastTool != null && lastResult != null && room > 100)
                        Prompt.cut(lastResult.text, minOf(800, room - 70)) else null
                    val refRoom = room - (toolResult?.let { Prompt.tokens(it) + 45 } ?: 0)
                    val (refs, s) = references(q, docId, minOf(refRoom, if (context >= CONTEXT) 1500 else 350), all)
                    sources = s; src = s
                    prompt = Prompt.question(q, refs, toolResult)
                    var left = context - reserve - Prompt.tokens(system) - Prompt.tokens(prompt) - 100
                    check(left >= 0) { "질문이 너무 깁니다. 짧게 줄여 주세요." }
                    // 최근 대화부터 들어갈 만큼만, 묻고 답한 짝을 맞춰 넣는다.
                    val h = ArrayDeque<Msg>(); val past = all.dropLast(1)
                    var i = past.size - 1
                    while (i >= 1) {
                        val a = past[i]; val u = past[i - 1]
                        if (a.role != "assistant" || u.role != "user") { i--; continue }
                        if (a.stopped || ToolCommand.parse(u.text) != null) { i -= 2; continue }
                        val cost = Prompt.tokens(a.text) + Prompt.tokens(u.text) + 10
                        if (cost > left) break
                        left -= cost; h.addFirst(a); h.addFirst(u); i -= 2
                    }
                    history = h
                }
                val key = "$id\n$system"
                val turns = synchronized(lock) { if (id == chatId) messages.size else 0 }
                if (key != liveKey || liveLength != turns - 1 || brain.tokens() + Prompt.tokens(prompt) + reserve > context) { liveKey = null; brain.start(system, history) }
                var lastEmit = 0L
                if (!cancelled) generate(prompt, reserve) { p ->
                    raw.append(p)
                    if (cancelled) { brain.cancel(); return@generate }
                    shown = Prompt.visible(raw.toString())
                    val cut = Prompt.loopAt(shown)
                    if (cut >= 0 && !looped) { looped = true; cancelled = true; shown = shown.substring(0, cut).trimEnd(); brain.cancel(); return@generate }
                    val now = System.currentTimeMillis()
                    if (now - lastEmit > 70) { lastEmit = now; emit(JSONObject().put("type", "piece").put("id", id).put("text", shown)) }
                }
                if (cancelled || shown.isBlank()) liveKey = null else { liveKey = key; liveLength = turns + 1 }
            } catch (t: Throwable) { liveKey = null; if (!cancelled) error = say(t) }
            shown = shown.trim()
            guard {
                synchronized(lock) {
                    // 답하는 동안 대화를 지웠으면 되살리지 않는다.
                    val current = if (id == chatId) messages else store.chat(id)
                    if (previous != null && (error != null || (cancelled && !looped) || shown.isEmpty())) {
                        liveKey = null
                        if (id == chatId && current.lastOrNull()?.role == "user") messages = current + previous
                    } else if (shown.isNotEmpty() && current.lastOrNull()?.role == "user") {
                        val l = current + Msg("assistant", shown, System.currentTimeMillis(), src, stopped = (cancelled && !looped) || error != null)
                        store.saveChat(id, l, answerRoom); if (id == chatId) messages = l
                    } else liveKey = null
                }
            }
            if (status == "answering") { status = if (brain.ready) "ready" else "failed"; if (!brain.ready) detail = "두뇌가 응답하지 않습니다. 앱을 완전히 종료한 후 다시 열어 주세요." }
            refresh()
            if (error != null) toast("답하지 못했습니다. $error")
            else if (shown.isEmpty() && !cancelled) toast("두뇌가 빈 답을 냈습니다. 다시 물어봐 주세요.")
        }
    }

    /** 그래픽칩으로 하는 첫 답은 표시를 남기고 한다. 답하다 앱이 꺼지는 기기라면 다음에 일반 방식으로 연다. */
    private fun generate(text: String, max: Int, onPiece: (String) -> Unit) {
        val watch = onGpu && !gpuProven
        if (watch) opening.writeText("gpu")
        val t0 = System.nanoTime(); var first = 0L; var out = 0
        try {
            brain.send(text, max) { if (first == 0L) first = System.nanoTime(); out += Prompt.tokens(it) - 4; onPiece(it) }
            gpuProven = true
            if (first != 0L) speed = "첫 글자 ${(first - t0) / 1_000_000}ms, 전체 ${(System.nanoTime() - t0) / 1_000_000}ms, 어림 ${out}토큰, 입력 어림 ${Prompt.tokens(text)}토큰"
        } finally { if (watch) opening.delete() }
    }

    fun diagnosis() = "상태 $status · $detail\n두뇌 ${settings.optString("model")} · 크기 ${model.length()} · GPU $onGpu · GPU제외 ${settings.optBoolean("gpuBad")} · 창 $context\n속도 $speed\n열기 오류 $openError\n받기 ${part.length() / 1_000_000}MB · $fetchText\n${fetchLog.joinToString("\n")}\n기억 ${memories.size} 자료 ${docs.size}"

    fun stop() { cancelled = true; pauseStudy = true; if (status != "tooling" || toolUsesBrain) brain.cancel() }

    /** 적으면 전부, 많으면 고쳐 준 것·관련 있는 것·최근 것 순서로 고른다. */
    internal fun pickMemories(q: String, max: Int): List<Memory> {
        if (memories.sumOf { Prompt.tokens(it.text) } <= max) return memories
        val hit = Index(memories.map { it.text }).search(q, 20, 0.25).map { memories[it.index] }
        val order = (hit + memories.reversed()).distinct()
        val out = LinkedHashSet<Memory>(); var sum = 0
        for (m in order) { val t = Prompt.tokens(m.text); if (sum + t <= max) { out += m; sum += t } }
        return memories.filter { it in out }
    }

    private fun references(q: String, docId: String?, room: Int, all: List<Msg>): Pair<List<String>, List<Source>> {
        if (room < 80 || docs.isEmpty() || (docId == null && !settings.optBoolean("useDocs", true))) return emptyList<String>() to emptyList()
        // "오늘 보안 소식 알려줘"처럼 새로 배운 것을 물으면 가장 최근 매일 공부에서 꺼낸다.
        if (docId == null && Regex("(소식|뉴스|최신|새로 (배운|공부)|공부한)").containsMatchIn(q)) docs.firstOrNull { it.daily && newsNotes(q, it).isNotEmpty() }?.let { d ->
            val use = newsNotes(q, d)
            val refs = ArrayList<String>(); val src = ArrayList<Source>(); var left = room
            for ((c, ns) in use.groupBy { it.chunk }) {
                val t = "(${d.name}) " + d.chunks[c].lineSequence().take(2).joinToString(" ") + "\n" + ns.joinToString("\n") { "- " + it.text }; val cost = Prompt.tokens(t) + 6
                if (cost > left) break
                left -= cost; refs += t; src += Source(d.id, c, d.name)
                if (refs.size == 8) break
            }
            if (refs.isNotEmpty()) return refs to src
        }
        val allow: ((Int) -> Boolean)? = docId?.let { d -> { i: Int -> entries[i].doc.id == d && inRoomChunk(entries[i].doc, entries[i].chunk) } } ?: ({ i: Int -> inRoomChunk(entries[i].doc, entries[i].chunk) })
        var hits = index.search(q, 12, if (docId != null) 0.2 else 0.4, allow)
        // "그건 왜 그래?"처럼 짧은 이어묻기는 앞 질문까지 합쳐 찾는다.
        if (hits.isEmpty() && docId == null && Tokens.of(q, true).size < 6) {
            val before = all.dropLast(1).lastOrNull { it.role == "user" }
            if (before != null && all.getOrNull(all.size - 2)?.sources?.isNotEmpty() == true) hits = index.search(before.text + " " + q, 6, 0.4, allow)
        }
        val picks = LinkedHashSet<Pair<Doc, Int>>()
        hits.forEach { h -> entries[h.index].let { picks += it.doc to it.chunk } }
        if (docId != null) docs.firstOrNull { it.id == docId }?.let { d -> d.chunks.indices.forEach { if (picks.size < 12 && inRoomChunk(d,it)) picks += d to it } }
        val refs = ArrayList<String>(); val src = ArrayList<Source>(); var left = room
        for ((d, c) in picks) {
            val t = "(${d.name.take(40)}) ${Feeds.withoutLink(d.chunks[c])}"; val cost = Prompt.tokens(t) + 6
            if (cost > left) { if (refs.isEmpty()) { refs += Prompt.cut(t, left - 6); src += Source(d.id, c, d.name) }; break }
            left -= cost; refs += t; src += Source(d.id, c, d.name)
            if (refs.size == if (docId != null) 6 else 4) break
        }
        if (refs.isEmpty() && docId == null && looksLikeStudyQuestion(q)) noteUnknown(q)
        return refs to src
    }

    private fun looksLikeStudyQuestion(q: String) = q.length in 6..200 && Tokens.of(q, true).size >= 3 &&
        (q.trim().endsWith("?") || Regex("(알려|설명|뭐야|무엇|어떻게|왜|차이|방법|원리)").containsMatchIn(q)) && Prompt.rememberRequest(q) == null

    private fun noteUnknown(q: String) {
        if (unknowns.any { it.text == q }) return
        unknowns = (unknowns + Unknown(q, System.currentTimeMillis())).takeLast(100); store.saveUnknowns(unknowns)
    }

    fun source(doc: String, chunk: Int) = synchronized(lock) {
        val d = docs.firstOrNull { it.id == doc && inRoomChunk(it, chunk) }
        emit(JSONObject().put("type", "source").put("name", d?.name ?: "지운 자료").put("text", d?.chunks?.getOrNull(chunk) ?: "이 자료는 지워졌습니다."))
    }

    // ───────── 기억

    fun addMemory(text: String, fix: Boolean = false) = guard {
        val t = text.trim().replace(Regex("\\s+"), " ")
        require(t.length >= 2) { "기억할 내용을 적어 주세요." }
        require(t.length <= 400) { "기억 하나는 400자까지입니다. 긴 글은 자료에 넣어 주세요." }
        synchronized(lock) {
            if (memories.any { it.text == t }) { toast("이미 기억하고 있습니다."); return@guard }
            check(memories.size < 500) { "기억이 500개로 가득 찼습니다. 안 쓰는 것을 지워 주세요." }
            val next = memories + Memory(newId(), t, System.currentTimeMillis(), fix); store.saveMemories(next); memories = next
        }
        push(); toast(if (fix) "고쳐서 기억했습니다." else "기억했습니다.")
    }
    fun deleteMemory(id: String) = guard { synchronized(lock) { val n = memories.filterNot { it.id == id }; store.saveMemories(n); memories = n }; push() }
    fun fix(question: String, right: String) = guard {
        require(right.isNotBlank()) { "맞는 답을 적어 주세요." }
        addMemory("'${question.trim().replace(Regex("\\s+"), " ").take(120)}'에 대한 맞는 답: ${right.trim().take(250)}", true)
    }
    fun clearUnknowns() = guard { synchronized(lock) { unknowns = emptyList(); store.saveUnknowns(unknowns) }; push() }

    // ───────── 자료와 공부

    /** 넣은 자료의 id를 돌려준다. */
    fun addDoc(name: String, text: String, expectedRoom: Int? = null): String? {
        var id: String? = null
        guard {
            val chunks = DocText.chunks(DocText.clean(text))
            synchronized(lock) {
                check(expectedRoom == null || expectedRoom == currentRoom()) { "선택한 분야가 변경됐습니다. 파일을 다시 선택하세요." }
                check(docs.sumOf { it.chars } + text.length <= 3_000_000) { "자료가 가득 찼습니다(모두 합쳐 300만 자). 안 쓰는 자료를 지워 주세요." }
                docs.firstOrNull { it.name == name && it.chunks == chunks && inRoom(it) }?.let { id = it.id; toast("이미 있는 자료입니다."); return@guard }
                val d = Doc(newId(), name.take(120), System.currentTimeMillis(), chunks, emptyList(), 0, room = currentRoom())
                store.saveDoc(d); docs = listOf(d) + docs; reindex(); id = d.id
            }
            push(); toast("자료를 넣었습니다. 이제 물어보면 찾아서 답합니다.")
        }
        return id
    }
    fun deleteDoc(id: String) = guard {
        synchronized(lock) { check(docs.any { it.id == id && !it.daily && inRoom(it) }) { "현재 분야에서 지울 수 없는 자료입니다." }; store.deleteDoc(id); docs = docs.filterNot { it.id == id }; reindex() }; push()
    }
    fun notes(id: String) = synchronized(lock) {
        val d = docs.firstOrNull { it.id == id && !it.daily && inRoom(it) } ?: return@synchronized
        emit(JSONObject().put("type", "notes").put("id", id).put("name", d.name).put("notes", JSONArray().apply { d.notes.forEach { put(JSONObject().put("text", it.text).put("chunk", it.chunk)) } }))
    }
    fun deleteNote(id: String, text: String) = guard {
        synchronized(lock) { val d = docs.firstOrNull { it.id == id && !it.daily && inRoom(it) } ?: error("현재 분야에서 지울 수 없는 노트입니다."); val n = d.copy(notes = d.notes.filterNot { it.text == text }); store.saveDoc(n); docs = docs.map { if (it.id == id) n else it }; reindex() }; push(); notes(id)
    }

    /** 스스로 공부: 아직 안 읽은 조각을 차례로 읽고 노트를 만든다. 원문에 근거가 없는 줄은 버린다. */
    fun study() = guard {
        check(status == "ready") { "두뇌가 준비된 뒤에 할 수 있습니다." }
        check(docs.any { it.studied < it.chunks.size }) { if (docs.isEmpty()) "먼저 자료를 넣어 주세요." else "자료를 모두 공부했습니다." }
        pauseStudy = false; cancelled = false; set("studying", "공부를 시작합니다")
        ai.execute {
            val r = studyLoop(Long.MAX_VALUE)
            if (status == "studying") set("ready") else push()
            val left = synchronized(lock) { docs.sumOf { it.chunks.size - it.studied } }
            toast(if (left == 0) "공부를 마쳤습니다. 노트 ${r.first}개를 남기고, 원문과 안 맞는 ${r.second}개는 버렸습니다." else "공부가 중단되었습니다. 노트 ${r.first}개, 남은 자료 조각 ${left}개. 다음에 이어서 공부합니다.")
        }
    }

    /** 남긴 노트 수와 버린 수를 돌려준다. 질문이 들어오면 바로 비켜 준다. */
    private fun studyLoop(until: Long): Pair<Int, Int> {
        var made = 0; var dropped = 0; var failed = 0
        val small = context < CONTEXT
        liveKey = null
        fun one(system: String, prompt: String, max: Int): String {
            val raw = StringBuilder()
            brain.start(system, emptyList())
            generate(prompt, max) { p -> raw.append(p); if (pauseStudy || Prompt.loopAt(raw.toString()) >= 0) brain.cancel() }
            return Prompt.visible(raw.toString())
        }
        while (!pauseStudy && System.currentTimeMillis() < until) {
            val d = synchronized(lock) { docs.firstOrNull { it.studied < it.chunks.size } } ?: break
            val from = d.studied
            // 매일 소식은 글마다 따로, 긴 자료는 세 조각씩 읽는다.
            val to = if (d.daily || small) from + 1 else minOf(from + 3, d.chunks.size)
            val text = Feeds.withoutLink((from until to).joinToString("\n") { d.chunks[it] }); val foreign = Feeds.foreign(text)
            status = "studying"; detail = "${d.name} · ${from * 100 / d.chunks.size}% · 노트 ${made}개"; push()
            var found: List<Note> = emptyList()
            try {
                val lines = Prompt.notes(one(Prompt.STUDENT, if (foreign) Prompt.studyForeign(text) else Prompt.study(text), if (small) 350 else 700))
                if (pauseStudy) break
                val score: (String, Int) -> Double = { l, c -> if (foreign) Support.anchors(l, d.chunks[c]) else Support.ratio(l, d.chunks[c]) }
                found = lines.mapNotNull { l -> (from until to).maxByOrNull { score(l, it) }!!.let { if (score(l, it) >= (if (foreign) 0.75 else 0.6)) Note(l, it) else null } }
                if (foreign && found.isNotEmpty()) {
                    // 영어는 글자로 대조할 수 없으니, 옮긴 문장이 원문과 맞는지 한 번 더 읽어 확인한다.
                    val ok = Prompt.numbers(one(Prompt.STUDENT, Prompt.check(text, found.map { it.text }), 40))
                    if (pauseStudy) break
                    found = found.filterIndexed { i, _ -> i + 1 in ok }.map { it.copy(text = it.text + Quiz.FOREIGN) }
                }
                dropped += lines.size - found.size; failed = 0
            } catch (t: Throwable) {
                if (pauseStudy) break
                if (++failed >= 3) { toast("공부를 멈췄습니다. ${say(t)}"); break }
                // Do not mark unread chunks as studied on an inference error. Retry the same chunk.
                continue
            }
            val ok = runCatching {
                synchronized(lock) {
                    val cur = docs.firstOrNull { it.id == d.id } ?: return@synchronized
                    val have = cur.notes.map { it.text }.toSet()
                    val n = cur.copy(notes = cur.notes + found.filter { it.text !in have }, studied = to)
                    store.saveDoc(n); docs = docs.map { if (it.id == n.id) n else it }; made += n.notes.size - cur.notes.size
                }
            }
            if (ok.isFailure) { toast(say(ok.exceptionOrNull()!!)); break }
        }
        synchronized(lock) { reindex() }
        return made to dropped
    }

    // ───────── 매일 공부: 새 소식 받기 → 노트 → 보고

    private fun topics(): List<String> = Feeds.select(settings.optString("topics", Feeds.defaultTopics.joinToString(","))).ifEmpty { Feeds.defaultTopics }

    /** 밤에는 예약이, 낮에는 버튼이 부른다. 끝나면 [done]. */
    fun daily(manual: Boolean, minutes: Int = 60, web: (String) -> String = { Fetch.text(it) }, done: (Int) -> Unit = {}) {
        if (!manual && (!dailyOn || busy)) { done(0); return }
        if (manual && status != "ready") { toast("두뇌가 준비된 뒤에 할 수 있습니다."); return }
        if (manual) { pauseStudy = false; cancelled = false; set("studying", "새 소식을 받는 중") }
        ai.execute {
            if (!manual && (!dailyOn || busy)) { done(0); return@execute }
            val end = System.currentTimeMillis() + minutes * 60_000L; var made = 0
            try {
                if (!manual) { pauseStudy = false; cancelled = false; set("studying", "새 소식을 받는 중") }
                val (doc, sources) = collect(web, end)
                val r = if (brain.ready && !pauseStudy) studyLoop(end) else 0 to 0
                made = r.first
                synchronized(lock) {
                    val d = docs.firstOrNull { it.id == doc?.id }
                    daily.put("last", System.currentTimeMillis()).put("report", JSONObject().put("date", today()).put("items", d?.chunks?.size ?: 0).put("made", r.first).put("dropped", r.second)
                        .put("left", docs.sumOf { it.chunks.size - it.studied }).put("sources", sources).put("doc", d?.id ?: "")
                        .put("notes", JSONArray().apply { d?.notes?.forEach { n -> put(JSONObject().put("text", n.text).put("chunk", n.chunk).put("topic", d.chunks[n.chunk].substringAfter('[').substringBefore(']'))) } }))
                    store.saveDaily(daily)
                }
                if (manual && !pauseStudy) toast(if (doc == null) { if (sources.objects().any { it.has("error") }) "새로 저장한 소식이 없습니다. 받지 못한 출처는 보고서에서 확인하세요." else "새로 나온 소식이 없습니다." } else "공부를 마쳤습니다. 새 소식 ${doc.chunks.size}개, 노트 ${r.first}개")
            } catch (t: Throwable) { if (manual) toast(say(t)) }
            if (status == "studying") set(if (brain.ready) "ready" else if (model.exists()) "failed" else "none") else push()
            done(made)
        }
    }

    /** User-approved public feeds only. Reuses the existing durable daily library,
     * without requiring a model or claiming that collected material was studied. */
    fun collectOnly(text: String, expectedRoom: Int, web: (String) -> String = { Fetch.text(it) }): Boolean =
        runTool(text, {
            val (doc, sources) = collect(web, System.currentTimeMillis() + 120_000L) { cancelled }
            val added = sources.objects().sumOf { it.optInt("count", 0) }
            val report = JSONObject().put("date", today()).put("items", added)
                .put("sources", sources).put("doc", doc?.id ?: "").put("stopped", cancelled)
            synchronized(lock) {
                daily.put("collectionReport", report)
                store.saveDaily(daily)
            }
            DailyTools.collectionStatus(report)
        }, keepCancelledResult = true, expectedRoom = expectedRoom)

    /** 처음 보는 글만, 주제마다 고르게 모아 오늘 자료 하나로 만든다. */
    private fun collect(web: (String) -> String, end: Long, stopped: () -> Boolean = { pauseStudy }): Pair<Doc?, JSONArray> {
        val seen = LinkedHashSet<String>(); synchronized(lock) { daily.optJSONArray("seen")?.let { a -> for (i in 0 until a.length()) seen += a.getString(i) } }
        val log = JSONArray(); val picked = ArrayList<FeedItem>(); val oldest = LocalDate.parse(today()).minusDays(14); val want = synchronized(lock) { topics() }
        for (s in Feeds.sources.filter { it.topic in want }) {
            if (stopped() || System.currentTimeMillis() >= end) break
            try {
                val all = Feeds.parse(s, web(s.url)); if (stopped()) break; check(all.isNotEmpty()) { "읽을 글이 없음" }
                val fresh = all.filter { it.link !in seen && "${it.topic}|${it.link}" !in seen &&
                    (it.date == null || it.date in oldest..LocalDate.parse(today())) }
                    .distinctBy { it.link }.sortedByDescending { it.date ?: LocalDate.MIN }.take(3)
                fresh.forEach { seen += "${it.topic}|${it.link}" }
                picked += fresh; log.put(JSONObject().put("name", s.name).put("topic", s.topic).put("count", fresh.size))
            } catch (t: Throwable) { log.put(JSONObject().put("name", s.name).put("topic", s.topic).put("error", (t.message ?: t.javaClass.simpleName).take(60))) }
        }
        if (picked.isEmpty()) return null to log
        val chunks = picked.map { "${Feeds.chunkText(it)}\n원문: ${it.link}" }
        return synchronized(lock) {
            val name = "매일 공부 ${today()}"
            val old = docs.firstOrNull { it.daily && it.name == name }
            val d = old?.copy(chunks = old.chunks + chunks) ?: Doc(newId(), name, System.currentTimeMillis(), chunks, emptyList(), 0, true)
            store.saveDoc(d); docs = listOf(d) + docs.filterNot { it.id == d.id }
            // 석 달이 지난 소식은 지운다. 직접 넣은 자료는 건드리지 않는다.
            docs.filter { it.daily }.drop(90).forEach { o -> store.deleteDoc(o.id); docs = docs.filterNot { it.id == o.id } }
            reindex()
            daily.put("seen", JSONArray(seen.toList().takeLast(1500))); store.saveDaily(daily)
            d to log
        }
    }

    // ───────── 시험

    /** 노트에서 5문제. 자료를 안 보고 한 번, 찾아보고 한 번 풀어 둘을 비교한다. */
    fun exam(pick: (List<Quiz.Item>) -> List<Quiz.Item> = { it.shuffled().take(5) }) = guard {
        check(status == "ready") { "두뇌가 준비된 뒤에 할 수 있습니다." }
        val items = pick(synchronized(lock) { docs.flatMap { d -> d.notes.mapNotNull { Quiz.make(it.text, d.id, it.chunk) } } })
        check(items.size >= 3) { "문제를 낼 노트가 모자랍니다. 먼저 공부를 시켜 주세요." }
        pauseStudy = false; cancelled = false; set("testing", "시험 준비")
        ai.execute {
            var closed = 0; var open = 0; val rows = JSONArray(); liveKey = null
            fun solve(p: String): String { val raw = StringBuilder(); brain.start(Prompt.EXAM, emptyList()); generate(p, 60) { raw.append(it); if (pauseStudy) brain.cancel() }; return Prompt.visible(raw.toString()).trim().take(80) }
            try {
                for ((i, q) in items.withIndex()) {
                    if (pauseStudy) break
                    set("testing", "${i + 1} / ${items.size} 문제")
                    val a = solve("[문제]\n${q.question}"); if (pauseStudy) break
                    val refs = synchronized(lock) { index.search(q.question, 3, 0.2) { !entries[it].note }.map { entries[it.index] }.map { Feeds.withoutLink(it.doc.chunks[it.chunk]) } }
                    val b = solve(Prompt.cut("[자료]\n" + refs.joinToString("\n\n"), if (context >= CONTEXT) 2200 else 600) + "\n\n[문제]\n${q.question}"); if (pauseStudy) break
                    val ra = Quiz.right(a, q.answer); val rb = Quiz.right(b, q.answer); if (ra) closed++; if (rb) open++
                    rows.put(JSONObject().put("q", q.question).put("answer", q.answer).put("closed", a).put("open", b).put("okClosed", ra).put("okOpen", rb).put("doc", q.doc).put("chunk", q.chunk))
                }
                if (rows.length() == items.size) synchronized(lock) {
                    quiz.put(JSONObject().put("date", today()).put("total", items.size).put("closed", closed).put("open", open).put("rows", rows))
                    val keep = JSONArray(); for (i in maxOf(0, quiz.length() - 60) until quiz.length()) keep.put(quiz.getJSONObject(i).also { if (i < quiz.length() - 1) it.remove("rows") }); quiz = keep; store.saveQuiz(quiz)
                }
            } catch (t: Throwable) { toast("시험을 끝내지 못했습니다. ${say(t)}") }
            if (status == "testing") set("ready") else push()
            if (rows.length() == items.size) toast("시험 끝. 안 보고 $closed, 찾아보고 $open / ${items.size}")
        }
    }

    /** 밤 공부가 끝나고 화면도 없으면 두뇌를 내려 메모리를 돌려준다. */
    fun rest() { ai.execute { if (!busy) { brain.close(); liveKey = null; status = "asleep" } } }
    fun wake() { if (status == "asleep") { status = "none"; boot() } }
    val dailyOn get() = synchronized(lock) { settings.optBoolean("daily", false) }

    // ───────── 설정과 백업

    private fun save(f: JSONObject.() -> Unit) = synchronized(lock) { settings.f(); store.saveSettings(settings) }
    fun setOption(key: String, value: String) = guard {
        when (key) {
            "owner" -> save { put("owner", value.trim().take(20)) }
            "about" -> save { put("about", value.trim().take(300)) }
            "useDocs" -> save { put("useDocs", value == "true") }
            "aloud" -> save { put("aloud", value == "true") }
            "daily" -> save { put("daily", value == "true") }
            "topics" -> { val valid = Feeds.select(value); require(valid.isNotEmpty()) { "주제는 하나 이상 골라 주세요." }; save { put("topics", valid.joinToString(",")) } }
            "setup" -> save { put("setup", true) }
            "backend" -> { check(!busy) { "지금 하는 일이 끝난 뒤에 바꿔 주세요." }; require(value in setOf("auto", "cpu")); save { put("backend", value); put("gpuBad", false) }; if (model.isFile) { open(); return@guard } }
        }
        push()
    }
    fun backup(password: String): ByteArray = synchronized(lock) { Backup.make(root, password) }
    fun backupDone() { save { put("lastBackup", System.currentTimeMillis()) }; push(); toast("백업했습니다. 다른 곳에도 복사해 두세요.") }
    fun restore(data: ByteArray, password: String) = guard {
        check(!busy) { "지금 하는 일이 끝난 뒤에 복원해 주세요." }
        val keep = listOf("backend", "gpuBad", "model", "partTotal").associateWith { settings.opt(it) }
        synchronized(lock) {
            val n = Backup.restore(root, data, password)
            store.chats.mkdirs(); store.docs.mkdirs()
            settings = store.settings(); keep.forEach { (k, v) -> if (v != null) settings.put(k, v) else settings.remove(k) }
            settings.put("setup", true); store.saveSettings(settings)
            memories = store.memories(); unknowns = store.unknowns(); docs = store.loadDocs(); daily = store.daily(); quiz = store.quiz(); reindex()
            val first = store.chatList(currentRoom()).optJSONObject(0)
            chatId = first?.getString("id") ?: newId(); messages = if (first != null) store.chat(chatId) else emptyList(); liveKey = null
            n
        }
        refresh(); toast("복원했습니다. 기억 ${memories.size}개, 자료 ${docs.size}개")
    }

    /** 시험용: 줄 선 일이 끝날 때까지 기다린다. */
    internal fun settle() { ai.submit {}.get() }

    companion object { val ROOM_NAMES = listOf("총사령관", "보안", "프로그램", "반도체", "양자", "영상", "디자인", "음악", "블록체인", "AI·알고리즘", "데이터·자료", "기술 연구")
        const val CONTEXT = 4096; const val SMALL_CONTEXT = 1280
        const val BRAIN_NAME = "gemma-4-E2B-it.litertlm"
        // Pinned upstream revision and Git LFS SHA-256, verified against the model repository API.
        const val BRAIN_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm"
        const val BRAIN_SIZE = 2_481_831_936L
        const val BRAIN_SHA256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415"
    }
}
