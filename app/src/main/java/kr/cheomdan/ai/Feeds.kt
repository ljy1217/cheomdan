package kr.cheomdan.ai

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class FeedSource(val topic: String, val name: String, val url: String)
data class FeedItem(val topic: String, val source: String, val title: String, val text: String, val link: String, val date: LocalDate?)

/** 매일 읽을 곳. 여기 적힌 주소에서 받기만 하고, 아무것도 보내지 않는다. */
object Feeds {
    val topics = listOf("보안", "반도체", "프로그램")
    /** 주제가 맡는 방 번호. 1단계는 연결만 하고, 방별 수집은 2단계에서 한다. */
    fun roomOf(topic: String): Int? = mapOf("보안" to 3, "프로그램" to 2, "반도체" to 5)[topic]
    val sources = listOf(
        FeedSource("보안", "KISA 취약점 공지", "https://knvd.krcert.or.kr/rss/security/notice"),
        FeedSource("보안", "미국 CISA 경보", "https://www.cisa.gov/cybersecurity-advisories/alerts.xml"),
        FeedSource("보안", "SANS 인터넷 폭풍 센터", "https://isc.sans.edu/rssfeed.xml"),
        FeedSource("반도체", "삼성전자 뉴스룸", "https://news.samsung.com/kr/tag/ai-%eb%b0%98%eb%8f%84%ec%b2%b4/feed"),
        FeedSource("반도체", "Semiconductor Engineering", "https://semiengineering.com/feed/"),
        FeedSource("프로그램", "GeekNews", "https://news.hada.io/rss/news"),
        FeedSource("프로그램", "안드로이드 개발자 블로그", "https://developer.android.com/static/blog/atom.xml"),
        FeedSource("프로그램", "GitHub 블로그", "https://github.blog/feed/")
    )

    /** RSS와 Atom을 함께 읽는다. 외부 참조를 따라가지 않도록 XML 해석기를 쓰지 않는다. */
    fun parse(s: FeedSource, xml: String): List<FeedItem> =
        Regex("(?is)<(item|entry)(?:\\s[^>]*)?>(.*?)</\\1>").findAll(xml).mapNotNull { m ->
            val b = m.groupValues[2]
            fun tag(vararg n: String): String = n.firstNotNullOfOrNull { Regex("(?is)<$it(?:\\s[^>]*)?>(.*?)</$it>").find(b)?.groupValues?.get(1)?.takeIf { v -> v.isNotBlank() } }.orEmpty()
            val title = plain(tag("title")).replace('\n', ' ').take(200)
            val link = (plain(tag("link")).ifBlank { Regex("(?is)<link[^>]*rel=[\"']alternate[\"'][^>]*href=[\"']([^\"']+)|<link[^>]*href=[\"']([^\"']+)").find(b)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }.orEmpty() }).trim().replace("&amp;", "&")
            if (title.isBlank() || !link.startsWith("https://")) return@mapNotNull null
            val body = listOf(tag("description", "summary"), tag("content:encoded", "content")).map(::plain).maxByOrNull { it.length.coerceAtMost(1400) }.orEmpty()
            FeedItem(s.topic, s.name, title, body.take(1400), link, date(plain(tag("pubDate", "published", "updated", "dc:date"))))
        }.toList()

    private fun entity(s: String) = Regex("&(#x?[0-9a-fA-F]+|[a-z]+);").replace(s) { m ->
        val v = m.groupValues[1]
        when {
            v.startsWith("#x") -> v.drop(2).toIntOrNull(16)?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: " "
            v.startsWith("#") -> v.drop(1).toIntOrNull()?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: " "
            else -> mapOf("lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "amp" to "&", "nbsp" to " ", "hellip" to "…", "middot" to "·")[v] ?: " "
        }
    }
    private fun plain(raw: String): String {
        var s = raw.replace(Regex("(?s)<!\\[CDATA\\[(.*?)\\]\\]>"), "$1")
        repeat(2) { // 태그가 글자로 한 번 더 싸여 오는 곳이 있다.
            s = s.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ").replace(Regex("(?i)<(br|/p|/div|/li|/h[1-6])[^>]*>"), "\n").replace(Regex("(?s)<[^>]+>"), " ")
            s = entity(s)
        }
        return s.replace(Regex("[ \\t\\u00A0]+"), " ").replace(Regex(" ?\\n ?"), "\n").replace(Regex("\\n{2,}"), "\n").trim()
    }
    private fun date(s: String): LocalDate? = runCatching { OffsetDateTime.parse(s.trim().replace("GMT", "+0000").replace("UTC", "+0000").replace("EST", "-0500").replace("EDT", "-0400"), DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm[:ss] xx", Locale.US)).toInstant() }
        .recoverCatching { OffsetDateTime.parse(s.trim()).toInstant() }.recoverCatching { Instant.parse(s.trim()) }.getOrNull()?.atZone(ZoneId.systemDefault())?.toLocalDate()

    fun chunkText(i: FeedItem) = "[${i.topic}] ${i.source}${i.date?.let { " · $it" } ?: ""}\n${i.title}\n${i.text}".trim()
    /** 두뇌에 보여 줄 때는 주소를 뺀다. */
    fun withoutLink(s: String) = s.replace(Regex("(?m)^원문: https://\\S+\\s*"), "").trim()
    fun foreign(s: String): Boolean { val l = withoutLink(s).substringAfter('\n').filter { it.isLetter() }; return l.isNotEmpty() && l.count { Tokens.isHangul(it) } * 100 / l.length < 20 }
}

/** 시험: 공부한 노트에서 한 군데를 비워 문제를 내고, 정답이 들어 있는지로 채점한다. */
object Quiz {
    class Item(val question: String, val answer: String, val doc: String, val chunk: Int)

    fun make(note: String, doc: String, chunk: Int): Item? {
        val text = note.removeSuffix(FOREIGN).trim()
        val number = Regex("(?<![\\w.])\\d[\\d.,]*\\d|(?<![\\w.])\\d(?![\\w.])").findAll(text).map { it.value }.filter { it.length >= 2 }
        val latin = Regex("[A-Za-z][A-Za-z0-9-]{2,}").findAll(text).map { it.value }
        val hangul = Regex("[가-힣]{4,}").findAll(text).map { w -> var v = w.value; repeat(3) { v = v.replace(Regex("(으로|에서|에게|까지|부터|은|는|이|가|을|를|의|로|와|과|도)$"), "") }; v }.filter { it.length >= 3 && !it.endsWith("다") }.sortedByDescending { it.length }
        val a = (number + latin + hangul).firstOrNull { w -> Regex(Regex.escape(w), RegexOption.IGNORE_CASE).findAll(text).count() == 1 } ?: return null
        val q = text.replaceFirst(a, "____")
        return if (Tokens.of(q, true).size >= 4) Item(q, a, doc, chunk) else null
    }
    fun right(reply: String, answer: String): Boolean {
        fun n(s: String) = s.lowercase().replace(Regex("[\\s\"'*`]"), "")
        return if (answer[0].isDigit()) Regex("(?<![\\d.,])" + Regex.escape(answer) + "(?!\\d|[.,]\\d)").containsMatchIn(reply) else n(answer) in n(reply)
    }
    const val FOREIGN = " (영어 원문)"
}
