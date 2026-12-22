package kr.cheomdan.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class Source(val doc: String, val chunk: Int, val name: String)
data class Msg(val role: String, val text: String, val time: Long, val sources: List<Source> = emptyList(), val stopped: Boolean = false, val file: String? = null, val fileId: String? = null)
data class Memory(val id: String, val text: String, val time: Long, val fix: Boolean = false)
data class Unknown(val text: String, val time: Long)
data class Note(val text: String, val chunk: Int)
data class Doc(val id: String, val name: String, val time: Long, val chunks: List<String>, val notes: List<Note>, val studied: Int, val daily: Boolean = false, val room: Int = -1) {
    val chars get() = chunks.sumOf { it.length }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
fun newId(): String = UUID.randomUUID().toString()

/**
 * 파일 저장소. 임시 파일에 다 쓰고 디스크에 확정한 뒤 바꿔 끼운다.
 * 읽다가 깨진 파일을 만나면 빈 것으로 덮지 않고 .bad 로 남긴다.
 */
class Store(val root: File) {
    val chats = File(root, "chats")
    val docs = File(root, "docs")

    init { chats.mkdirs(); docs.mkdirs() }

    fun write(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
        check(tmp.renameTo(f)) { "저장하지 못했습니다. 저장 공간을 확인해 주세요." }
    }

    private fun <T> read(f: File, empty: T, parse: (String) -> T): T {
        if (!f.isFile) return empty
        return try { parse(f.readText()) } catch (_: Exception) {
            f.renameTo(File(f.parentFile, f.name + "." + System.currentTimeMillis() + ".bad")); empty
        }
    }

    // A single explicitly saved, private JavaScript draft per expert room.
    private fun programDraftFile(room: Int): File {
        require(room in 0..11) { "잘못된 전문 분야입니다." }
        return File(root, "program-drafts/room-$room.js")
    }
    fun programDraft(room: Int): String {
        val f = programDraftFile(room)
        if (!f.exists()) return ""
        require(f.isFile && f.length() <= 8192) { "저장된 코드의 크기가 올바르지 않습니다." }
        return f.inputStream().use { input ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(1024)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                require(buffer.size() + n <= 8192)
                buffer.write(chunk, 0, n)
            }
            val bytes = buffer.toByteArray()
            require(bytes.size <= 8192)
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }
    }
    fun saveProgramDraft(room: Int, source: String) {
        val f = programDraftFile(room)
        require(source.toByteArray(Charsets.UTF_8).size <= 8192) { "코드는 8192바이트까지 저장할 수 있습니다." }
        write(f, source)
    }

    // 설정
    private val settingsFile = File(root, "settings.json")
    fun settings(): JSONObject = read(settingsFile, JSONObject()) { JSONObject(it) }
    fun saveSettings(o: JSONObject) = write(settingsFile, o.toString())

    // 기억
    private val memFile = File(root, "memories.json")
    fun memories(): List<Memory> = read(memFile, emptyList()) { s ->
        JSONArray(s).objects().map { Memory(it.getString("id"), it.getString("text"), it.optLong("time"), it.optBoolean("fix")) }
    }
    fun saveMemories(l: List<Memory>) = write(memFile, JSONArray().apply {
        l.forEach { put(JSONObject().put("id", it.id).put("text", it.text).put("time", it.time).put("fix", it.fix)) }
    }.toString())

    // 매일 공부: 본 것, 마지막 보고 / 시험 점수
    private val dailyFile = File(root, "daily.json")
    fun daily(): JSONObject = read(dailyFile, JSONObject()) { JSONObject(it) }
    fun saveDaily(o: JSONObject) = write(dailyFile, o.toString())
    private val quizFile = File(root, "quiz.json")
    fun quiz(): JSONArray = read(quizFile, JSONArray()) { JSONArray(it) }
    fun saveQuiz(a: JSONArray) = write(quizFile, a.toString())

    // 모르는 것
    private val unkFile = File(root, "unknowns.json")
    fun unknowns(): List<Unknown> = read(unkFile, emptyList()) { s -> JSONArray(s).objects().map { Unknown(it.getString("text"), it.optLong("time")) } }
    fun saveUnknowns(l: List<Unknown>) = write(unkFile, JSONArray().apply { l.forEach { put(JSONObject().put("text", it.text).put("time", it.time)) } }.toString())

    // 대화
    private fun chatFile(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "잘못된 대화입니다." }
        return File(chats, "$id.json")
    }
    fun chat(id: String): List<Msg> = read(chatFile(id), emptyList()) { s ->
        JSONObject(s).getJSONArray("messages").objects().map { m ->
            Msg(m.getString("role"), m.getString("text"), m.optLong("time"),
                (m.optJSONArray("sources") ?: JSONArray()).objects().map { Source(it.getString("doc"), it.getInt("chunk"), it.getString("name")) },
                m.optBoolean("stopped"), if (m.has("file")) m.getString("file") else null, m.optString("fileId").ifBlank { null })
        }
    }
    fun chatRoom(id: String): Int? = read(chatFile(id), null as Int?) { s -> roomOf(JSONObject(s)) }
    private fun roomOf(o: JSONObject): Int = o.optInt("room", 0).also { require(it in 0..11) }
    fun saveChat(id: String, l: List<Msg>, room: Int = 0) = write(chatFile(id), JSONObject().put("room", room.also { require(it in 0..11) })
        .put("title", title(l)).put("time", l.lastOrNull()?.time ?: System.currentTimeMillis())
        .put("messages", JSONArray().apply { l.forEach { put(msgJson(it)) } }).toString())
    fun deleteChat(id: String) { chatFile(id).delete() }
    fun chatList(room: Int? = null): JSONArray = JSONArray().apply {
        (chats.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f ->
            read(f, null as JSONObject?) { s -> JSONObject(s).let { JSONObject().put("id", f.name.removeSuffix(".json")).put("title", it.getString("title")).put("time", it.getLong("time")).put("room", roomOf(it)) } }
        }.filter { room == null || it.getInt("room") == room }.sortedByDescending { it.getLong("time") }.forEach { put(it) }
    }

    // 자료
    private fun docFile(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "잘못된 자료입니다." }
        return File(docs, "$id.json")
    }
    fun loadDocs(): List<Doc> = (docs.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f ->
        read(f, null as Doc?) { s ->
            val o = JSONObject(s); val c = o.getJSONArray("chunks")
            Doc(f.name.removeSuffix(".json"), o.getString("name"), o.getLong("time"), (0 until c.length()).map { c.getString(it) },
                o.getJSONArray("notes").objects().map { Note(it.getString("text"), it.getInt("chunk")) }, o.optInt("studied"), o.optBoolean("daily"), o.optInt("room", -1))
        }
    }.sortedByDescending { it.time }
    fun saveDoc(d: Doc) = write(docFile(d.id), JSONObject().put("name", d.name).put("time", d.time).put("studied", d.studied).put("daily", d.daily).put("room", d.room)
        .put("chunks", JSONArray(d.chunks)).put("notes", JSONArray().apply { d.notes.forEach { put(JSONObject().put("text", it.text).put("chunk", it.chunk)) } }).toString())
    fun deleteDoc(id: String) { docFile(id).delete() }

    companion object {
        fun title(l: List<Msg>) = l.firstOrNull { it.role == "user" }?.text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(40) ?: "새 대화"
        fun msgJson(m: Msg): JSONObject = JSONObject().put("role", m.role).put("text", m.text).put("time", m.time).put("stopped", m.stopped).apply {
            if (m.file != null) put("file", m.file)
            if (m.fileId != null) put("fileId", m.fileId)
            if (m.sources.isNotEmpty()) put("sources", JSONArray().apply { m.sources.forEach { put(JSONObject().put("doc", it.doc).put("chunk", it.chunk).put("name", it.name)) } })
        }
    }
}
