package kr.cheomdan.ai

import java.math.BigDecimal
import java.math.MathContext

/**
 * 제한된 로컬 산술 프로그램 실행기. 시스템 명령, 리플렉션, 파일, 네트워크,
 * 문자열, 함수 호출, 분기와 반복을 지원하지 않는다. 입력은 명령으로 직접
 * 요청된 산술 스크립트만 받아야 하며, 임의 코드 실행기로 노출하면 안 된다.
 *
 * 예:
 * let price = 12.5
 * qty = 4
 * print price * qty
 *
 * 줄바꿈 또는 세미콜론으로 문장을 나눈다. 지원 문법:
 * let name = expression | name = expression | print expression
 * expression: + - * / % ( ) 및 ASCII 이름·10진수. print(expression)도 가능.
 */
object ProgramTools {
    const val MAX_SOURCE_BYTES = 4096
    const val MAX_STATEMENTS = 64
    private const val MAX_STEPS = 1024
    private const val MAX_VARIABLES = 32
    private const val MAX_DEPTH = 32
    private const val MAX_OUTPUT_CHARS = 4096
    private const val MAX_NUMBER_CHARS = 100
    private const val MAX_NAME_CHARS = 32
    private const val MAX_NANOS = 1_000_000_000L
    private val math = MathContext.DECIMAL128
    private val maxMagnitude = BigDecimal("1E100")
    private val identifier = Regex("[A-Za-z][A-Za-z0-9_]{0,31}")
    private val reserved = setOf("let", "print")

    private class LimitError(message: String) : RuntimeException(message)
    private fun reject(message: String): Nothing = throw LimitError(message)

    fun run(source: String): String = try {
        // 먼저 UTF-16 길이 검사: 지나치게 큰 문자열을 UTF-8 배열로 복사하지 않는다.
        if (source.length > MAX_SOURCE_BYTES || source.toByteArray(Charsets.UTF_8).size > MAX_SOURCE_BYTES)
            reject("입력은 ${MAX_SOURCE_BYTES}바이트 이하입니다.")
        if (source.any { it != '\n' && it != '\r' && it != '\t' && it !in ' '..'~' })
            reject("이 실행기는 ASCII 산술 문법만 허용합니다.")
        val lines = source.split(';', '\n', '\r').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) reject("실행할 산술 문장이 없습니다.")
        if (lines.size > MAX_STATEMENTS) reject("문장은 ${MAX_STATEMENTS}개 이하입니다.")
        val state = State()
        for ((index, line) in lines.withIndex()) {
            try {
                state.statement(line)
            } catch (e: LimitError) {
                reject("${index + 1}번째 문장: ${e.message}")
            }
        }
        val body = state.output.ifEmpty { listOf("(출력 없음: print로 값을 출력할 수 있습니다.)") }.joinToString("\n")
        "실행 완료 (제한 산술 스크립트)\n$body"
    } catch (e: LimitError) {
        "실행 거부: ${e.message}"
    } catch (_: ArithmeticException) {
        "실행 거부: 산술 계산 범위를 벗어났습니다."
    }

    private class State {
        private val started = System.nanoTime()
        private var steps = 0
        private val variables = LinkedHashMap<String, BigDecimal>()
        val output = mutableListOf<String>()
        private var outputSize = 0

        fun tick(depth: Int = 0) {
            if (++steps > MAX_STEPS) reject("계산 단계 한도를 초과했습니다.")
            if (depth > MAX_DEPTH) reject("괄호/연산 중첩 한도를 초과했습니다.")
            if (System.nanoTime() - started > MAX_NANOS) reject("실행 시간을 초과했습니다.")
            if (Thread.currentThread().isInterrupted) reject("실행이 취소되었습니다.")
        }

        fun check(value: BigDecimal): BigDecimal {
            tick()
            if (value.abs() > maxMagnitude || value.scale() !in -100..134)
                reject("숫자 범위를 초과했습니다.")
            return value
        }

        fun get(name: String): BigDecimal =
            variables[name] ?: reject("정의되지 않은 변수: $name")

        fun statement(line: String) {
            tick()
            val cursor = Parser(line, this)
            val id = cursor.name()
            if (id == "print") {
                val value = cursor.expression()
                cursor.end()
                val string = value.stripTrailingZeros().toPlainString()
                if (outputSize + string.length + 1 > MAX_OUTPUT_CHARS) reject("출력 한도를 초과했습니다.")
                outputSize += string.length + 1
                output += string
                return
            }
            val name = if (id == "let") {
                cursor.requiredSpace()
                cursor.name()
            } else id
            if (name in reserved || !identifier.matches(name)) reject("변수 이름을 확인하세요.")
            if (name !in variables && variables.size >= MAX_VARIABLES) reject("변수 한도를 초과했습니다.")
            cursor.need('=')
            val value = cursor.expression()
            cursor.end()
            variables[name] = check(value)
        }
    }

    private class Parser(private val input: String, private val state: State) {
        private var p = 0

        private fun skip() { while (p < input.length && (input[p] == ' ' || input[p] == '\t')) p++ }
        private fun take(c: Char): Boolean {
            skip()
            if (p < input.length && input[p] == c) { p++; return true }
            return false
        }
        fun need(c: Char) { if (!take(c)) reject("'$c' 문법이 필요합니다.") }
        fun end() { skip(); if (p != input.length) reject("지원하지 않는 문법입니다.") }
        fun requiredSpace() {
            if (p >= input.length || (input[p] != ' ' && input[p] != '\t')) reject("let 다음에는 공백이 필요합니다.")
            skip()
        }
        fun name(): String {
            skip()
            if (p >= input.length || !asciiLetter(input[p])) reject("변수 대입 또는 print 문장이 필요합니다.")
            val from = p++
            while (p < input.length && (asciiLetter(input[p]) || input[p] in '0'..'9' || input[p] == '_')) p++
            if (p - from > MAX_NAME_CHARS) reject("변수 이름이 너무 깁니다.")
            return input.substring(from, p)
        }

        fun expression(depth: Int = 0): BigDecimal {
            state.tick(depth)
            var value = product(depth)
            while (true) {
                value = when {
                    take('+') -> state.check(value.add(product(depth), math))
                    take('-') -> state.check(value.subtract(product(depth), math))
                    else -> return value
                }
            }
        }

        private fun product(depth: Int): BigDecimal {
            state.tick(depth)
            var value = unary(depth)
            while (true) {
                value = when {
                    take('*') -> state.check(value.multiply(unary(depth), math))
                    take('/') -> {
                        val d = unary(depth)
                        if (d.signum() == 0) reject("0으로 나눌 수 없습니다.")
                        state.check(value.divide(d, math))
                    }
                    take('%') -> {
                        val d = unary(depth)
                        if (d.signum() == 0) reject("0으로 나눌 수 없습니다.")
                        state.check(value.remainder(d, math))
                    }
                    else -> return value
                }
            }
        }

        private fun unary(depth: Int): BigDecimal {
            state.tick(depth)
            return when {
                take('+') -> unary(depth + 1)
                take('-') -> state.check(unary(depth + 1).negate(math))
                else -> primary(depth)
            }
        }

        private fun primary(depth: Int): BigDecimal {
            state.tick(depth)
            if (take('(')) {
                val value = expression(depth + 1)
                need(')')
                return value
            }
            skip()
            if (p >= input.length) reject("숫자, 변수 또는 괄호가 필요합니다.")
            if (asciiLetter(input[p])) return state.get(name())
            val from = p
            while (p < input.length && input[p] in '0'..'9') p++
            var digits = p - from
            if (p < input.length && input[p] == '.') {
                p++
                val after = p
                while (p < input.length && input[p] in '0'..'9') p++
                digits += p - after
            }
            if (digits == 0) reject("숫자, 변수 또는 괄호가 필요합니다.")
            if (p - from > MAX_NUMBER_CHARS) reject("숫자 입력이 너무 깁니다.")
            return state.check(BigDecimal(input.substring(from, p), math))
        }

        private fun asciiLetter(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
    }
}
