package kr.cheomdan.ai

object ProgramToolsTest {
    @JvmStatic
    fun main(args: Array<String>) {
        val ok = "실행 완료 (제한 산술 스크립트)\n"
        val fail = "실행 거부: "
        var tests = 0
        fun output(src: String, expected: String) {
            val actual = ProgramTools.run(src)
            check(actual == ok + expected) { "output mismatch: $actual" }
            tests++
        }
        fun denied(src: String) {
            val actual = ProgramTools.run(src)
            check(actual.startsWith(fail)) { "should be denied: $actual" }
            check(!actual.contains(ok)) { "partial success leaked" }
            tests++
        }
        output("let price = 12.5\nqty=4\nprint(price * qty)", "50")
        output("print 2+3*4; print (2+3)*4; print -5%3;print .5+1.25", "14\n20\n-2\n1.75")
        output("x=2\nx=x+3\nprint x", "5")
        output("print 1/8; print -(-2); print +3", "0.125\n2\n3")
        output("print 0; print 1000; print 0.001", "0\n1000\n0.001")
        output("a=1", "(출력 없음: print로 값을 출력할 수 있습니다.)")
        denied("")
        denied("print missing")
        denied("print 1/0")
        denied("print 1%0")
        denied("print 1 +")
        denied("print 1\nwhile (true) {}")
        denied("print 1; import os")
        denied("Runtime.getRuntime().exec('id')")
        denied("print System.getenv('TOKEN')")
        denied("print file('/etc/passwd')")
        denied("print https://example.org")
        denied("print 1; eval('2')")
        denied("print 1; print 1e1000")
        denied("print ((1)")
        denied("print " + "(".repeat(33) + "1" + ")".repeat(33))
        denied("print " + "-".repeat(33) + "1")
        denied("print " + "9".repeat(101))
        denied("print " + "9".repeat(100) + "* 100")
        denied((1..65).joinToString("\n") { "print 1" })
        denied((1..33).joinToString("\n") { "x$it=1" })
        denied("print " + " ".repeat(ProgramTools.MAX_SOURCE_BYTES))
        denied("print 1\u0000")
        denied("print １")
        denied("let print=1")
        denied("print 1 ; print 2 ; bad()")
        denied("print 1 " + "+1".repeat(600)) // calculation step limit
        denied("let x = " + "9".repeat(100) + "\n" + (1..50).joinToString("\n") { "print x" })
        output("print " + "(".repeat(32) + "1" + ")".repeat(32), "1")
        Thread.currentThread().interrupt()
        try { denied("print 1") } finally { Thread.interrupted() }
        output("print 2", "2") // failed script cannot leak state
        denied("print x")
        println("ProgramTools: $tests/$tests passed")
    }
}
