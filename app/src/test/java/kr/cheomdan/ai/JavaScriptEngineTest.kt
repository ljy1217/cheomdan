package kr.cheomdan.ai

object JavaScriptEngineTest {
    @JvmStatic fun main(args: Array<String>) {
        var passed = 0
        fun test(name: String, f: () -> Unit) { f(); passed++; println("PASS $name") }
        fun output(source: String, expected: String) {
            val actual = JavaScriptEngine.run(source)
            check(actual == "JavaScript 실행 완료\n$expected") { actual }
        }
        test("real function, recursion and array operations") {
            output("function factorial(n){return n<2?1:n*factorial(n-1)}; print(factorial(6)); print([1,2,3].map(x=>x*2).join(','));", "720\n2,4,6")
        }
        test("JSON parse, objects, sort, reduce and Unicode") {
            output("var data=JSON.parse('[{\"name\":\"서울\",\"n\":3},{\"name\":\"일본\",\"n\":2}]'); print(data.reduce((s,x)=>s+x.n,0));print(data.sort((a,b)=>a.n-b.n)[0].name);", "5\n일본")
        }
        test("algorithm: prime numbers") {
            output("let a=[];for(let n=2;n<30;n++){let p=true;for(let k=2;k*k<=n;k++){if(n%k===0){p=false;break}}if(p)a.push(n)}print(a.join(','));","2,3,5,7,11,13,17,19,23,29")
        }
        test("runtime input from selected UTF8 file") {
            output(ScriptFile.decode("const matrix=[[1,2],[3,4]];print(matrix[1][0]);".toByteArray()),"3")
        }
        test("no inherited data or persistent scope") {
            output("var privateValue=42;print(privateValue);","42")
            output("print(typeof privateValue);","undefined")
        }
        test("no Java capability, filesystem, network, or OS APIs") {
            output("print([typeof Packages,typeof java,typeof javax,typeof getClass,typeof JavaAdapter,typeof JavaImporter,typeof require,typeof fetch,typeof readFile,typeof process,typeof android,typeof load].join(','));", List(12){"undefined"}.joinToString(","))
            output("print(typeof print.getClass);","undefined")
        }
        test("syntax and runtime errors do not return partial success") {
            check(JavaScriptEngine.run("print('a');missing()").startsWith("JavaScript 실행 실패:"))
            check(JavaScriptEngine.run("var = 3").startsWith("JavaScript 실행 실패:"))
        }
        test("finite instruction and output caps") {
            check(JavaScriptEngine.run("while(true){}").startsWith("JavaScript 실행 중단:"))
            check(JavaScriptEngine.run("for(var i=0;i<2000;i++)print('1234567890')").startsWith("JavaScript 실행 중단:"))
        }
        test("unrecoverable execution limit inside try/catch") {
            check(JavaScriptEngine.run("try{while(true){}}catch(e){print('bypass')}").startsWith("JavaScript 실행 중단:"))
        }
        test("input length and command parsing") {
            check(JavaScriptEngine.run("x".repeat(8193)).startsWith("JavaScript 실행 거부:"))
            check(ToolCommand.parse("/자바스크립트 print(2)")?.kind==ToolCommand.Kind.JAVASCRIPT)
            check(ToolCommand.parse("/자바스크립트파일")?.kind==ToolCommand.Kind.JAVASCRIPT_PICK)
            check(ToolCommand.parse("다음은 /자바스크립트 print(2)") == null)
        }
        println("JavaScriptEngine: $passed/$passed passed")
    }
}
