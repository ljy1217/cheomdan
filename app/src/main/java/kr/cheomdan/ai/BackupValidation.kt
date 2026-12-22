package kr.cheomdan.ai

import org.json.JSONArray
import org.json.JSONObject

/** Validate supported backup data before replacing any live data. */
internal object BackupValidation {
    private fun fail(): Nothing = error("백업 파일의 자료 형식이 손상됐습니다.")
    private fun text(o: JSONObject, key: String): String = o.opt(key) as? String ?: fail()
    private fun number(o: JSONObject, key: String): Long {
        val n = o.opt(key) as? Number ?: fail()
        val l = n.toLong()
        if (!n.toDouble().isFinite() || n.toDouble() != l.toDouble()) fail()
        return l
    }
    private fun array(o: JSONObject, key: String) = o.optJSONArray(key) ?: fail()
    private fun each(a: JSONArray, f: (JSONObject) -> Unit) {
        for (i in 0 until a.length()) f(a.optJSONObject(i) ?: fail())
    }
    private fun optionalNumber(o: JSONObject, key: String) { if (o.has(key)) number(o,key) }
    private fun optionalBool(o: JSONObject,key: String) { if (o.has(key) && o.opt(key) !is Boolean) fail() }
    fun check(path: String, json: String) {
        when {
            path == "memories.json" -> each(JSONArray(json)) { text(it,"id"); text(it,"text"); optionalNumber(it,"time"); optionalBool(it,"fix") }
            path == "unknowns.json" -> each(JSONArray(json)) { text(it,"text"); optionalNumber(it,"time") }
            path == "quiz.json" -> each(JSONArray(json)) { text(it,"date"); number(it,"total"); number(it,"closed"); number(it,"open"); if (it.has("rows")) each(array(it,"rows")) { r -> text(r,"q"); text(r,"answer"); text(r,"doc"); number(r,"chunk") } }
            path == "settings.json" -> JSONObject(json).let { o ->
                optionalNumber(o,"room"); if (o.has("room") && number(o,"room") !in 0L..11L) fail()
                for (k in listOf("daily","aloud","useDocs","setup","gpuBad")) optionalBool(o,k)
                for (k in listOf("owner","about","topics","backend","model")) if (o.has(k)) text(o,k)
            }
            path == "daily.json" -> JSONObject(json).let { o ->
                optionalNumber(o,"last")
                if (o.has("seen")) { val a=array(o,"seen"); for (i in 0 until a.length()) if (a.opt(i) !is String) fail() }
                if (o.has("collectionReport") && !o.isNull("collectionReport")) {
                    val r = o.optJSONObject("collectionReport") ?: fail()
                    text(r, "date"); text(r, "doc"); optionalBool(r, "stopped")
                    if (number(r,"items") !in 0L..10000L) fail()
                    val sources = array(r, "sources")
                    if (sources.length() > 30) fail()
                    each(sources) { src ->
                        text(src,"name"); text(src,"topic")
                        if (src.has("error")) text(src,"error")
                        else if (number(src,"count") !in 0L..10000L) fail()
                    }
                }
                if (o.has("report") && !o.isNull("report")) {
                    val r=o.optJSONObject("report") ?: fail()
                    text(r,"date"); for(k in listOf("items","made","dropped","left")) number(r,k)
                    each(array(r,"sources")) { text(it,"name"); if(it.has("error")) text(it,"error") else number(it,"count") }
                    each(array(r,"notes")) { text(it,"text"); number(it,"chunk"); text(it,"topic") }; text(r,"doc")
                }
            }
            path.startsWith("chats/") -> JSONObject(json).let { o ->
                text(o,"title"); number(o,"time"); optionalNumber(o,"room"); if(o.optLong("room") !in 0L..11L) fail()
                each(array(o,"messages")) { m ->
                    if (text(m,"role") !in setOf("user","assistant")) fail()
                    text(m,"text"); optionalNumber(m,"time"); optionalBool(m,"stopped")
                    if (m.has("file")) text(m,"file")
                    if (m.has("fileId")) { if (!text(m,"fileId").matches(Regex("[A-Za-z0-9-]{1,64}"))) fail() }
                    if (m.has("sources")) each(array(m,"sources")) { text(it,"name"); text(it,"doc"); if(number(it,"chunk") < 0) fail() }
                }
            }
            path.startsWith("docs/") -> JSONObject(json).let { o ->
                text(o,"name"); number(o,"time"); val chunks=array(o,"chunks")
                if (chunks.length() == 0) fail()
                for(i in 0 until chunks.length()) if(chunks.opt(i) !is String) fail()
                optionalNumber(o,"studied"); if(o.optLong("studied") !in 0L..chunks.length().toLong()) fail()
                optionalNumber(o,"room"); if(o.optLong("room",-1) !in -1L..11L) fail()
                optionalBool(o,"daily")
                each(array(o,"notes")) { text(it,"text"); if(number(it,"chunk") !in 0L until chunks.length().toLong()) fail() }
            }
            else -> fail()
        }
    }
}
