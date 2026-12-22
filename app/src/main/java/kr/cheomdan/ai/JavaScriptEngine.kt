package kr.cheomdan.ai

import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import org.mozilla.javascript.RhinoException

/** Real ECMAScript interpreter. Android callers MUST execute this only in the
 * separately permissionless JavaScriptService. Host JVM tests call it directly.
 * No Java bridge, host APIs, persistent scope, or automatically executed AI output. */
object JavaScriptEngine {
    const val MAX_SOURCE_BYTES = 8192
    const val MAX_OUTPUT_BYTES = 8192
    const val WALL_MS = 3000L
    private const val MAX_INSTRUCTIONS = 1_000_000
    private class Limit : Error()
    private class BudgetFactory : ContextFactory() {
        private val start = System.nanoTime()
        private var instructions = 0
        override fun makeContext(): Context = super.makeContext().apply {
            optimizationLevel = -1
            languageVersion = Context.VERSION_ES6
            instructionObserverThreshold = 1000
            maximumInterpreterStackDepth = 128
            setClassShutter { false }
        }
        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            instructions += instructionCount
            if (instructions > MAX_INSTRUCTIONS || System.nanoTime() - start > WALL_MS * 1_000_000 || Thread.currentThread().isInterrupted)
                throw Limit()
        }
    }
    fun run(source: String): String {
        if (source.isBlank() || source.length > MAX_SOURCE_BYTES || source.toByteArray(Charsets.UTF_8).size > MAX_SOURCE_BYTES)
            return "JavaScript 실행 거부: 코드는 1~8192바이트까지 가능합니다."
        val output = StringBuilder()
        var bytes = 0
        fun append(s: String) {
            if (s.length > MAX_OUTPUT_BYTES) throw Limit()
            bytes += s.toByteArray(Charsets.UTF_8).size
            if (bytes > MAX_OUTPUT_BYTES) throw Limit()
            output.append(s)
        }
        return try {
            BudgetFactory().call { cx ->
                val scope = cx.initSafeStandardObjects()
                // Defense in depth; do not bind any Java object or app capability.
                for (name in listOf("Packages","java","javax","org","com","net","edu","android",
                    "JavaAdapter","JavaImporter","getClass","load","loadClass","readFile","readUrl","quit","spawn","require"))
                    ScriptableObject.deleteProperty(scope, name)
                val print = object : BaseFunction() {
                    override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable, args: Array<out Any>): Any {
                        for (i in args.indices) {
                            if (i > 0) append(" ")
                            append(Context.toString(args[i]))
                        }
                        append("\n")
                        return Undefined.instance
                    }
                }
                print.parentScope = scope
                print.prototype = ScriptableObject.getFunctionPrototype(scope)
                ScriptableObject.defineProperty(scope, "print", print, ScriptableObject.READONLY or ScriptableObject.PERMANENT)
                cx.evaluateString(scope,source,"cheomdan-user.js",1,null)
                if (output.isEmpty()) "JavaScript 실행 완료 (출력 없음. print()로 출력하세요.)"
                else "JavaScript 실행 완료\n" + output.toString().trimEnd('\n')
            }
        } catch (_: Limit) {
            "JavaScript 실행 중단: 실행 시간·단계 또는 출력 한도를 초과했습니다."
        } catch (_: StackOverflowError) {
            "JavaScript 실행 중단: 함수 호출 한도를 초과했습니다."
        } catch (e: RhinoException) {
            "JavaScript 실행 실패: ${e.lineNumber().coerceAtLeast(1)}행. 문법 또는 실행 오류입니다."
        } catch (_: Exception) {
            "JavaScript 실행 실패: 엔진이 요청을 처리하지 못했습니다."
        }
    }
}
