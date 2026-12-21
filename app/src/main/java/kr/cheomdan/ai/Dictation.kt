package kr.cheomdan.ai

/** 여러 번에 나눠 들리는 말을 하나로 잇는다. 쉬어도 앞말이 사라지지 않게 한다. */
class Dictation {
    private var done = ""
    private var now = ""
    val text: String get() = join(done, now)

    /** 아직 바뀔 수 있는 글자. */
    fun partial(t: String) { if (t.isNotBlank()) now = fresh(t) }
    /** 한 토막이 확정됐을 때. 빈 결과가 와도 보이던 글자는 지킨다. */
    fun commit(t: String) { done = join(done, if (t.isBlank()) now else fresh(t)); now = "" }

    /** 처음부터 다시 다 돌려주는 인식기라면 앞부분을 떼고 새 말만 남긴다. */
    private fun fresh(t: String): String { val s = t.trim(); return if (done.length >= 6 && s.startsWith(done)) s.removePrefix(done).trim() else s }
    private fun join(a: String, b: String) = if (a.isEmpty()) b.trim() else if (b.isBlank()) a else a + " " + b.trim()
}
