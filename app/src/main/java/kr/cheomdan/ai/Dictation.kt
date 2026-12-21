package kr.cheomdan.ai

/** Replaces provisional results. For a recognizer returning cumulative text,
 * explicitly enable prefix removal; Android recognition sessions use separate segments. */
class Dictation(private val cumulativeResults: Boolean = false) {
    private var done = ""
    private var now = ""
    val text: String get() = join(done, now)
    fun partial(t: String) { if (t.isNotBlank()) now = fresh(t) }
    fun commit(t: String) { done = join(done, if (t.isBlank()) now else fresh(t)); now = "" }
    private fun fresh(t: String): String {
        val s = t.trim()
        return if (cumulativeResults && done.length >= 6 && s.startsWith(done) &&
            s.length > done.length && s[done.length].isWhitespace()) s.substring(done.length).trim()
        else s
    }
    private fun join(a: String, b: String) = if (a.isEmpty()) b.trim() else if (b.isBlank()) a else a + " " + b.trim()
}
