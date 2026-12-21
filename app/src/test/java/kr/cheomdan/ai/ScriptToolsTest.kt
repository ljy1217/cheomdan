package kr.cheomdan.ai

object ScriptToolsTest {
    @JvmStatic
    fun main(args: Array<String>) {
        val ok = "실행 완료 (제한 스크립트)\n"
        val fail = "실행 거부: "
        var passed = 0
        fun output(source: String, expected: String) {
            val actual = ScriptTools.run(source)
            check(actual == ok + expected) { "unexpected output: $actual" }
            passed++
        }
        fun denied(source: String, contains: String? = null) {
            val actual = ScriptTools.run(source)
            check(actual.startsWith(fail)) { "unexpected success: $actual" }
            check(contains == null || actual.contains(contains)) { "unexpected diagnosis: $actual" }
            check(!actual.contains(ok)) { "partial output exposed" }
            passed++
        }

        output("let price=12.5\nqty=4\nprint(price*qty)", "50")
        output("print 2+3*4;print(2+3)*4;print -5%3; print .5+1.25", "14\n20\n-2\n1.75")
        output("print 1/8;print -(-2);print +3", "0.125\n2\n3")
        output("x=2; x=x+3; print x", "5")
        output("let x=2", "(출력 없음: print로 값을 출력할 수 있습니다.)")
        output("if 3>2 { print \"yes\" } else { print \"no\" }", "yes")
        output("if false { print 1/0 }\nelse { print \"선택\" }\nprint 6", "선택\n6")
        output("if false { print 99 }; print 1", "1")
        output("if 1==1 { if 4!=3 { print 7 } }", "7")
        output("print 1.0==1; print 1<=2; print 2>=2; print 1>2; print true!=false", "true\ntrue\ntrue\nfalse\ntrue")
        output("print not false and true; print false or true; print false and (1/0==0); print true or (1/0==0)", "true\ntrue\nfalse\ntrue")
        output("let total=0; repeat 10 { total=total+2 }; print total", "20")
        output("repeat 3 { print 5 }", "5\n5\n5")
        output("let total=0; repeat 2 { repeat 3 { total=total+1 } }; print total", "6")
        output("repeat 0 { print 1/0 }; print \"done\"", "done")
        output("x=100; repeat x { x=x-1 }; print x", "0")
        output("print \"한글✨\" + \" 응답\"; print len(\"한😊\"); print at(\"한😊\",1)", "한글✨ 응답\n2\n😊")
        output("print \"a\" < \"b\"; print contains(\"첨단 AI\",\"AI\"); print contains(\"첨단 AI\",\"xyz\")", "true\ntrue\nfalse")
        output("x=[1,2,3]; print len(x); print at(x,0); print sum(x); print contains(x,2.0)", "3\n1\n6\ntrue")
        output("x=[\"a\",1,true]; y=append(x,\"끝\");print x;print y;print x+[2]", "[\"a\", 1, true]\n[\"a\", 1, true, \"끝\"]\n[\"a\", 1, true, 2]")
        output("print [1,\"a\"]==[1.0,\"a\"];print [1]!=[2];print 1==\"1\";print []==[]", "true\ntrue\nfalse\ntrue")
        output("print sum([]);print len([]);print text(true)+\" \"+text(5)", "0\n0\ntrue 5")
        output("let nums=[1,2,3]\nlet total=0\nlet i=0\nrepeat len(nums) { total=total+at(nums,i);i=i+1 }\nif total>5 { print \"합계: \"+text(total) }", "합계: 6")
        output("print [\"a\\n\\t\" ];print \"a\\\"\\\\b\"", "[\"a\\n\\t\"]\na\"\\b")
        output("if true\r\n{ print 2 }\r\nprint 3", "2\n3")

        denied("", "문장")
        denied("print unknown", "정의되지")
        denied("print 1/0", "0으로")
        denied("print 1%0", "0으로")
        denied("print 1+")
        denied("print true+1", "숫자")
        denied("if 1 { print 1 }", "true 또는 false")
        denied("repeat -1 {print 1}", "반복 횟수")
        denied("repeat 1.5 {print 1}", "반복 횟수")
        denied("repeat 101 {print 1}", "반복 횟수")
        denied("repeat \"2\" {print 1}", "숫자")
        denied("print at([1],1)", "범위")
        denied("print at(\"😊\",1)", "범위")
        denied("print at([1],-1)", "색인")
        denied("print at([1],0.5)", "색인")
        denied("print sum([true,1])", "숫자")
        denied("print len(3)", "문자열 또는 목록")
        denied("print append([1],[2])", "중첩 목록")
        denied("print [[1]]", "중첩 목록")
        denied("print 1 < \"x\"", "순서 비교")
        denied("print len(\"a\",\"b\")", "인수")
        denied("print len()", "인수")
        denied("if true { print 1 } else { import os }")
        denied("print 1; while true { print 1 }")
        denied("print Runtime.getRuntime().exec(\"id\")")
        denied("print System.getenv(\"TOKEN\")")
        denied("print file(\"/etc/passwd\")")
        denied("print fetch(\"https://example.org\")")
        denied("print eval(\"1+2\")", "허용되지 않은 함수")
        denied("print read(\"/sdcard/example\")", "허용되지 않은 함수")
        denied("print \"secret\"; print 1/0", "0으로")
        denied("print 1e100")
        denied("print ((1)")
        denied("print " + "(".repeat(33) + "1" + ")".repeat(33))
        denied("print " + "-".repeat(33) + "1")
        denied("if true {".repeat(17) + "print 1" + "}".repeat(17), "블록")
        denied("print " + "9".repeat(101), "숫자")
        denied("print " + "9".repeat(100) + "*100", "숫자 범위")
        denied((1..129).joinToString("\n") { "print 1" }, "문장")
        denied((1..65).joinToString("\n") { "x$it=1" }, "변수")
        denied("print \"" + "a".repeat(1025) + "\"", "문자열")
        denied("x=\"" + "a".repeat(600) + "\";print x+x", "문자열")
        denied("print ["+(1..65).joinToString(",") { "1" } + "]", "한도")
        denied("x=["+(1..64).joinToString(",") { "1" } + "];print append(x,2)", "목록 크기")
        denied("x=\"" + "a".repeat(1000) + "\";repeat 10 { print x }", "출력")
        denied("repeat 100 {repeat 100 {repeat 100 {let x=1}}}", "단계")
        denied("print \"" + "한".repeat(ScriptTools.MAX_SOURCE_BYTES) + "\"", "바이트")
        denied("print \"bad\u0000\"", "제어 문자")
        denied("print \"bad\uD800\"", "유니코드")
        denied("print \"bad\\q\"", "이스케이프")
        denied("print \"unclosed", "문자열")
        denied("print 1\nprint 2;print missing", "2행")
        denied("let print=1", "예약")
        denied("let len=1", "예약")
        denied("print \"ok\"; print 1; bad()")
        denied("print １")
        Thread.currentThread().interrupt()
        try { denied("print 1", "취소") } finally { Thread.interrupted() }
        output("print 2", "2")
        denied("print x", "정의되지") // 실행 간 변수가 공유되지 않는다.

        println("ScriptTools: $passed/$passed passed")
    }
}
