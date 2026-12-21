package kr.cheomdan.ai

import kotlin.math.ln

/**
 * 한국어 검색. 조사("강아지가", "강아지는")가 붙어도 찾도록 글자 두 개씩 잘라 비교한다.
 * 영어·숫자는 단어째로 비교한다. 외부 모델 없이 기기 안에서만 돈다.
 */
object Tokens {
    private val word = Regex("[\\p{L}\\p{N}]+")
    private val endings = listOf(
        "에서는", "으로는", "이라는", "이라고", "에게서", "까지는", "부터는", "했어요", "했는데", "인가요", "입니까", "습니까", "합니까",
        "에서", "으로", "에게", "까지", "부터", "처럼", "보다", "라고", "이랑", "하고", "에는", "이야", "인가", "이지", "해줘", "했어", "였어", "하는",
        "하면", "한다", "해서", "이다", "은", "는", "이", "가", "을", "를", "에", "의", "도", "로", "와", "과", "만", "야", "지", "요"
    )
    private val stop = setOf(
        "뭐", "뭐야", "뭐지", "무엇", "무엇이", "무슨", "어떤", "어떻게", "어때", "왜", "언제", "어디", "누구", "얼마", "얼마나", "좀", "그냥", "나", "내", "나는", "내가", "나의",
        "너", "너는", "네가", "저", "제가", "저는", "그", "이", "저것", "그것", "이것", "것", "거", "수", "있어", "있나", "있는", "없어", "알려줘", "알려", "말해줘", "말해", "설명해줘",
        "설명", "해줘", "줘", "대해", "대해서", "관해", "관한", "정말", "진짜", "오늘", "지금", "the", "is", "are", "what", "how", "of", "to", "in", "and", "a", "an", "for", "인공지능 AI", "인공지능 AI야"
    )

    fun isHangul(c: Char) = c in '가'..'힣'

    private fun stem(w: String): String {
        for (e in endings) if (w.length - e.length >= 2 && w.endsWith(e)) return w.dropLast(e.length)
        return w
    }

    fun of(text: String, query: Boolean): List<String> {
        val out = ArrayList<String>()
        for (m in word.findAll(text.lowercase())) {
            val w = m.value
            if (query && w in stop) continue
            // 한글과 영문·숫자가 붙은 말("gpu를")은 나눠서 본다.
            var i = 0
            while (i < w.length) {
                val h = isHangul(w[i])
                var j = i
                while (j < w.length && isHangul(w[j]) == h) j++
                val part = w.substring(i, j)
                if (h) {
                    val s = if (query) stem(part) else part
                    if (s.length == 1) { if (w.length == 1 && !query) out += s }
                    else for (k in 0 until s.length - 1) out += s.substring(k, k + 2)
                } else if (part.length > 1 || part[0].isDigit()) out += part
                i = j
            }
        }
        return out
    }
}

data class Hit(val index: Int, val score: Double, val coverage: Double)

/** BM25 색인. 점수와 함께 '질문의 핵심 말이 얼마나 들어 있는지(coverage)'를 돌려준다. */
class Index(texts: List<String>) {
    private val posts = HashMap<String, IntArray>()
    private val sizes = HashMap<String, Int>()
    private val len = IntArray(texts.size)
    private val n = texts.size
    private val avg: Double

    init {
        texts.forEachIndexed { id, t ->
            val tf = HashMap<String, Int>()
            val toks = Tokens.of(t, false)
            len[id] = toks.size
            toks.forEach { tf[it] = (tf[it] ?: 0) + 1 }
            for ((k, v) in tf) {
                val size = sizes[k] ?: 0
                var a = posts[k] ?: IntArray(4)
                if (size + 2 > a.size) a = a.copyOf(a.size * 2)
                a[size] = id; a[size + 1] = v
                posts[k] = a; sizes[k] = size + 2
            }
        }
        avg = if (n == 0) 1.0 else len.average().coerceAtLeast(1.0)
    }

    fun search(query: String, limit: Int, minCoverage: Double = 0.4, allow: ((Int) -> Boolean)? = null): List<Hit> {
        val q = Tokens.of(query, true).toSet()
        if (q.isEmpty() || n == 0) return emptyList()
        val score = HashMap<Int, DoubleArray>()
        var total = 0.0
        for (t in q) {
            val a = posts[t]
            val size = sizes[t] ?: 0
            val df = size / 2
            val idf = ln(1.0 + (n - df + 0.5) / (df + 0.5))
            total += idf
            if (a == null) continue
            var i = 0
            while (i < size) {
                val id = a[i]; val tf = a[i + 1].toDouble()
                if (allow == null || allow(id)) {
                    val s = score.getOrPut(id) { DoubleArray(2) }
                    s[0] += idf * tf * 2.2 / (tf + 1.2 * (0.25 + 0.75 * len[id] / avg))
                    s[1] += idf
                }
                i += 2
            }
        }
        return score.map { (id, s) -> Hit(id, s[0], s[1] / total) }
            .filter { it.coverage >= minCoverage }
            .sortedByDescending { it.score * (0.5 + it.coverage) }
            .take(limit)
    }
}

object Support {
    /** 영어 자료에서 옮긴 노트: 숫자와 영어 이름이 모두 원문에 있어야 한다. 하나도 없으면 확인할 길이 없어 버린다. */
    fun anchors(claim: String, source: String): Double {
        val c = Tokens.of(claim, false).filter { !Tokens.isHangul(it[0]) }.toSet(); if (c.isEmpty()) return 0.0
        val s = Tokens.of(source, false).toHashSet()
        return if (c.all { it in s }) 1.0 else if (c.any { it[0].isDigit() && it !in s }) 0.0 else c.count { it in s }.toDouble() / c.size
    }

    /** 노트 한 줄이 원문에 얼마나 근거하는지(0~1). 숫자는 원문에 반드시 있어야 한다. */
    fun ratio(claim: String, source: String): Double {
        val c = Tokens.of(claim, true).toSet()
        if (c.size < 3) return 0.0
        val s = Tokens.of(source, false).toHashSet()
        if (c.any { it[0].isDigit() && it !in s }) return 0.0
        return c.count { it in s }.toDouble() / c.size
    }
}
