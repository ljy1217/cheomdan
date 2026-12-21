package kr.cheomdan.ai

import java.math.BigDecimal
import java.math.MathContext

/**
 * 독립적인 제한 스크립트 실행기. ProgramTools의 기본 산술 문법과 호환되며
 * 분기, 유한 반복, 불리언, 문자열, 스칼라 목록을 추가한다. 이 언어에는
 * 호스트 객체, 외부 함수, 파일, 네트워크, 프로세스, 리플렉션 또는 셸 명령이 없다.
 *
 * 예: let nums = [1, 2, 3]
 *     let total = 0
 *     let i = 0
 *     repeat len(nums) { total = total + at(nums, i); i = i + 1 }
 *     if total > 5 { print "합계: " + text(total) } else { print "작은 합계" }
 *
 * 문장 구분: 줄바꿈 또는 세미콜론. 블록: { ... }. 숫자: DECIMAL128.
 * 비교: == != < <= > >= (순서 비교는 같은 종류의 숫자 또는 문자열).
 * 논리: true false not and or (필요시 괄호). 조건은 불리언만 허용.
 * 연산: 숫자 + - * / %, 같은 종류인 문자열 또는 목록의 + 결합.
 * 고정 내장 함수: len(value), at(value, index), append(list, scalar),
 * sum(list of numbers), contains(text/list, item), text(scalar).
 * 문자열 길이/색인은 유니코드 코드 포인트 기준, 색인은 0부터 시작.
 * 목록의 요소는 숫자, 불리언, 문자열만 가능 (중첩 목록·가변 객체 없음).
 * 결과는 출력 텍스트뿐이며, 오류 발생 시 일부 실행 결과도 반환하지 않는다.
 */
object ScriptTools {
    const val MAX_SOURCE_BYTES = 8192
    private const val MAX_TOKENS = 2048
    private const val MAX_STATEMENTS = 128
    private const val MAX_STEPS = 8192
    private const val MAX_DEPTH = 32
    private const val MAX_BLOCK_DEPTH = 16
    private const val MAX_VARIABLES = 64
    private const val MAX_REPEAT = 100
    private const val MAX_TEXT_CHARS = 1024
    private const val MAX_LIST_SIZE = 64
    private const val MAX_OUTPUT_BYTES = 8192
    private const val MAX_NUMBER_CHARS = 100
    private const val MAX_NAME_CHARS = 32
    private const val MAX_NANOS = 2_000_000_000L
    private val math = MathContext.DECIMAL128
    private val maxMagnitude = BigDecimal("1E100")
    private val builtins = setOf("len", "at", "append", "sum", "contains", "text")
    private val reserved = builtins + setOf("let", "print", "if", "else", "repeat", "true", "false", "not", "and", "or")

    private class ScriptError(message: String) : RuntimeException(message)
    private data class Token(val kind: String, val value: String, val line: Int, val col: Int)
    private fun fail(message: String, token: Token? = null): Nothing =
        throw ScriptError(if (token == null) message else "${token.line}행 ${token.col}열: $message")

    fun run(source: String): String = try {
        if (source.length > MAX_SOURCE_BYTES || source.toByteArray(Charsets.UTF_8).size > MAX_SOURCE_BYTES)
            fail("입력은 ${MAX_SOURCE_BYTES}바이트 이하입니다.")
        val budget = Budget()
        val tokens = Lexer(source, budget).lex()
        val script = Parser(tokens, budget).parse()
        if (script.isEmpty()) fail("실행할 스크립트 문장이 없습니다.")
        val engine = Engine(budget)
        engine.execute(script)
        "실행 완료 (제한 스크립트)\n" +
            engine.output.ifEmpty { listOf("(출력 없음: print로 값을 출력할 수 있습니다.)") }.joinToString("\n")
    } catch (e: ScriptError) {
        "실행 거부: ${e.message}"
    } catch (_: ArithmeticException) {
        "실행 거부: 숫자 계산 범위를 벗어났습니다."
    }

    private class Budget {
        private val started = System.nanoTime()
        private var steps = 0
        fun tick(token: Token? = null, depth: Int = 0) {
            if (++steps > MAX_STEPS) fail("실행 단계 한도를 초과했습니다.", token)
            if (depth > MAX_DEPTH) fail("표현식 중첩 한도를 초과했습니다.", token)
            if (System.nanoTime() - started > MAX_NANOS) fail("실행 시간 한도를 초과했습니다.", token)
            if (Thread.currentThread().isInterrupted) fail("실행이 취소되었습니다.", token)
        }
    }

    private class Lexer(private val source: String, private val budget: Budget) {
        private var pos = 0
        private var line = 1
        private var col = 1
        private val tokens = mutableListOf<Token>()
        private fun peek(i: Int = 0) = source.getOrNull(pos + i)
        private fun advance(): Char {
            val c = source[pos++]
            if (c == '\n') { line++; col = 1 } else col++
            return c
        }
        private fun loc() = Token("", "", line, col)
        private fun add(kind: String, value: String, loc: Token) {
            if (tokens.size >= MAX_TOKENS) fail("토큰 한도를 초과했습니다.", loc)
            tokens += Token(kind, value, loc.line, loc.col)
        }
        private fun isLetter(c: Char?) = c != null && (c in 'A'..'Z' || c in 'a'..'z')
        private fun isDigit(c: Char?) = c != null && c in '0'..'9'

        fun lex(): List<Token> {
            while (pos < source.length) {
                val start = loc()
                budget.tick(start)
                val c = peek()!!
                when {
                    c == ' ' || c == '\t' -> advance()
                    c == '\r' -> {
                        advance()
                        if (peek() == '\n') advance() else { line++; col = 1 }
                        add("SEP", "", start)
                    }
                    c == '\n' || c == ';' -> { advance(); add("SEP", "", start) }
                    isLetter(c) -> {
                        val begin = pos
                        advance()
                        while (isLetter(peek()) || isDigit(peek()) || peek() == '_') advance()
                        if (pos - begin > MAX_NAME_CHARS) fail("식별자가 너무 깁니다.", start)
                        val word = source.substring(begin, pos)
                        add("ID", word, start)
                    }
                    isDigit(c) || (c == '.' && isDigit(peek(1))) -> {
                        val begin = pos
                        while (isDigit(peek())) advance()
                        if (peek() == '.') {
                            advance()
                            while (isDigit(peek())) advance()
                        }
                        if (pos - begin > MAX_NUMBER_CHARS) fail("숫자 입력이 너무 깁니다.", start)
                        add("NUM", source.substring(begin, pos), start)
                    }
                    c == '"' -> {
                        advance()
                        val value = StringBuilder()
                        var done = false
                        while (pos < source.length) {
                            val ch = advance()
                            if (ch == '"') { done = true; break }
                            if (ch == '\\') {
                                if (pos >= source.length) fail("불완전한 이스케이프입니다.", start)
                                value.append(when (advance()) {
                                    '"' -> '"'
                                    '\\' -> '\\'
                                    'n' -> '\n'
                                    't' -> '\t'
                                    else -> fail("지원하지 않는 문자열 이스케이프입니다.", start)
                                })
                            } else {
                                if (Character.isISOControl(ch)) fail("문자열 제어 문자는 허용되지 않습니다.", start)
                                if (Character.isHighSurrogate(ch)) {
                                    val other = peek()
                                    if (other == null || !Character.isLowSurrogate(other))
                                        fail("유효하지 않은 유니코드 문자입니다.", start)
                                    value.append(ch).append(advance())
                                } else {
                                    if (Character.isLowSurrogate(ch)) fail("유효하지 않은 유니코드 문자입니다.", start)
                                    value.append(ch)
                                }
                            }
                            if (value.length > MAX_TEXT_CHARS) fail("문자열 길이 한도를 초과했습니다.", start)
                        }
                        if (!done) fail("문자열을 닫아야 합니다.", start)
                        add("STR", value.toString(), start)
                    }
                    c in "+-*/%(){}[],=<>!" -> {
                        advance()
                        val symbol = if (c in "=<>!" && peek() == '=') "$c${advance()}" else c.toString()
                        if (symbol == "!") fail("not 또는 !=를 사용하세요.", start)
                        add(symbol, symbol, start)
                    }
                    else -> fail("지원하지 않는 문자 또는 문법입니다.", start)
                }
            }
            add("EOF", "", loc())
            return tokens
        }
    }

    private sealed interface Value {
        data class Num(val value: BigDecimal) : Value
        data class Bool(val value: Boolean) : Value
        data class Text(val value: String) : Value
        data class Items(val value: List<Value>) : Value
    }
    private sealed class Expr(val at: Token) {
        class Literal(at: Token, val value: Value) : Expr(at)
        class Variable(at: Token, val name: String) : Expr(at)
        class Unary(at: Token, val op: String, val operand: Expr) : Expr(at)
        class Binary(at: Token, val op: String, val a: Expr, val b: Expr) : Expr(at)
        class Call(at: Token, val name: String, val args: List<Expr>) : Expr(at)
        class ListLiteral(at: Token, val args: List<Expr>) : Expr(at)
    }
    private sealed class Stmt(val at: Token) {
        class Assign(at: Token, val name: String, val expr: Expr) : Stmt(at)
        class Print(at: Token, val expr: Expr) : Stmt(at)
        class If(at: Token, val condition: Expr, val yes: List<Stmt>, val no: List<Stmt>) : Stmt(at)
        class Repeat(at: Token, val count: Expr, val body: List<Stmt>) : Stmt(at)
    }

    private fun number(value: BigDecimal, at: Token): Value.Num {
        if (value.abs() > maxMagnitude || value.scale() !in -100..134) fail("숫자 범위를 초과했습니다.", at)
        return Value.Num(value)
    }

    private class Parser(private val tokens: List<Token>, private val budget: Budget) {
        private var pos = 0
        private var statements = 0
        private fun now() = tokens[pos]
        private fun isKind(kind: String) = now().kind == kind
        private fun isId(word: String) = now().kind == "ID" && now().value == word
        private fun take(): Token {
            val t = now()
            if (t.kind != "EOF") pos++
            budget.tick(t)
            return t
        }
        private fun accept(kind: String) = if (isKind(kind)) take() else null
        private fun need(kind: String): Token = accept(kind) ?: fail("'$kind' 문법이 필요합니다.", now())
        private fun separators() { while (isKind("SEP")) take() }
        fun parse() = sequence(false, 0)
        private fun sequence(inBlock: Boolean, depth: Int): List<Stmt> {
            if (depth > MAX_BLOCK_DEPTH) fail("블록 중첩 한도를 초과했습니다.", now())
            val result = mutableListOf<Stmt>()
            separators()
            while (!isKind("EOF") && !(inBlock && isKind("}"))) {
                if (++statements > MAX_STATEMENTS) fail("문장 수 한도를 초과했습니다.", now())
                result += statement(depth)
                if (!isKind("SEP") && !isKind("EOF") && !(inBlock && isKind("}")))
                    fail("문장을 줄바꿈 또는 세미콜론으로 구분하세요.", now())
                separators()
            }
            if (inBlock && isKind("EOF")) fail("블록을 닫는 '}'가 필요합니다.", now())
            return result
        }
        private fun block(depth: Int): List<Stmt> {
            separators()
            need("{")
            val result = sequence(true, depth + 1)
            need("}")
            return result
        }
        private fun statement(depth: Int): Stmt {
            val at = need("ID")
            return when (at.value) {
                "print" -> Stmt.Print(at, expr(0))
                "if" -> {
                    val cond = expr(0); val yes = block(depth)
                    var look = pos
                    while (tokens[look].kind == "SEP") look++
                    val no = if (tokens[look].kind == "ID" && tokens[look].value == "else") {
                        separators(); take(); block(depth)
                    } else emptyList()
                    Stmt.If(at, cond, yes, no)
                }
                "repeat" -> Stmt.Repeat(at, expr(0), block(depth))
                else -> {
                    val name = if (at.value == "let") need("ID") else at
                    if (name.value in reserved) fail("예약된 변수 이름입니다.", name)
                    need("=")
                    Stmt.Assign(at, name.value, expr(0))
                }
            }
        }
        private fun expr(depth: Int): Expr {
            budget.tick(now(), depth)
            var v = and(depth)
            while (isId("or")) { val op = take(); v = Expr.Binary(op, op.value, v, and(depth)) }
            return v
        }
        private fun and(depth: Int): Expr {
            var v = comparison(depth)
            while (isId("and")) { val op = take(); v = Expr.Binary(op, op.value, v, comparison(depth)) }
            return v
        }
        private fun comparison(depth: Int): Expr {
            val a = additive(depth)
            if (now().kind !in setOf("==", "!=", "<", ">", "<=", ">=")) return a
            val op = take()
            return Expr.Binary(op, op.value, a, additive(depth))
        }
        private fun additive(depth: Int): Expr {
            var v = product(depth)
            while (now().kind == "+" || now().kind == "-") {
                val op = take(); v = Expr.Binary(op, op.value, v, product(depth))
            }
            return v
        }
        private fun product(depth: Int): Expr {
            var v = unary(depth)
            while (now().kind == "*" || now().kind == "/" || now().kind == "%") {
                val op = take(); v = Expr.Binary(op, op.value, v, unary(depth))
            }
            return v
        }
        private fun unary(depth: Int): Expr {
            budget.tick(now(), depth)
            if (now().kind == "+" || now().kind == "-" || isId("not")) {
                val op = take()
                return Expr.Unary(op, op.value, unary(depth + 1))
            }
            return primary(depth)
        }
        private fun primary(depth: Int): Expr {
            val at = take()
            return when (at.kind) {
                "NUM" -> Expr.Literal(at, number(BigDecimal(at.value, math), at))
                "STR" -> Expr.Literal(at, Value.Text(at.value))
                "(" -> expr(depth + 1).also { need(")") }
                "[" -> Expr.ListLiteral(at, arguments("]", MAX_LIST_SIZE, depth))
                "ID" -> when (at.value) {
                    "true" -> Expr.Literal(at, Value.Bool(true))
                    "false" -> Expr.Literal(at, Value.Bool(false))
                    in builtins -> {
                        need("(")
                        val args = arguments(")", 2, depth)
                        val arity = if (at.value in setOf("len", "sum", "text")) 1 else 2
                        if (args.size != arity) fail("${at.value} 함수의 인수는 ${arity}개입니다.", at)
                        Expr.Call(at, at.value, args)
                    }
                    in reserved -> fail("여기서는 사용할 수 없는 단어입니다.", at)
                    else -> {
                        if (isKind("(")) fail("허용되지 않은 함수입니다.", at)
                        Expr.Variable(at, at.value)
                    }
                }
                else -> fail("숫자, 불리언, 문자열, 변수, 목록 또는 괄호가 필요합니다.", at)
            }
        }
        private fun arguments(end: String, limit: Int, depth: Int): List<Expr> {
            val args = mutableListOf<Expr>()
            separators()
            if (accept(end) != null) return args
            while (true) {
                if (args.size >= limit) fail("요소 또는 인수 개수 한도를 초과했습니다.", now())
                args += expr(depth + 1)
                separators()
                if (accept(end) != null) return args
                need(",")
                separators()
            }
        }
    }

    private class Engine(private val budget: Budget) {
        private val vars = LinkedHashMap<String, Value>()
        val output = mutableListOf<String>()
        private var outputBytes = 0

        fun execute(script: List<Stmt>) {
            for (stmt in script) {
                budget.tick(stmt.at)
                when (stmt) {
                    is Stmt.Assign -> {
                        if (stmt.name !in vars && vars.size >= MAX_VARIABLES) fail("변수 한도를 초과했습니다.", stmt.at)
                        vars[stmt.name] = eval(stmt.expr)
                    }
                    is Stmt.Print -> {
                        val rendered = render(eval(stmt.expr), stmt.at)
                        val bytes = rendered.toByteArray(Charsets.UTF_8).size + 1
                        if (outputBytes + bytes > MAX_OUTPUT_BYTES) fail("출력 한도를 초과했습니다.", stmt.at)
                        outputBytes += bytes
                        output += rendered
                    }
                    is Stmt.If -> execute(if (bool(eval(stmt.condition), stmt.at)) stmt.yes else stmt.no)
                    is Stmt.Repeat -> {
                        val n = int(eval(stmt.count), stmt.at, MAX_REPEAT, "반복 횟수")
                        repeat(n) { budget.tick(stmt.at); execute(stmt.body) }
                    }
                }
            }
        }
        private fun eval(expr: Expr, depth: Int = 0): Value {
            budget.tick(expr.at, depth)
            return when (expr) {
                is Expr.Literal -> expr.value
                is Expr.Variable -> vars[expr.name] ?: fail("정의되지 않은 변수: ${expr.name}", expr.at)
                is Expr.ListLiteral -> items(expr.args.map { scalar(eval(it, depth + 1), expr.at) }, expr.at)
                is Expr.Unary -> {
                    val v = eval(expr.operand, depth + 1)
                    when (expr.op) {
                        "+" -> number(num(v, expr.at), expr.at)
                        "-" -> number(num(v, expr.at).negate(math), expr.at)
                        "not" -> Value.Bool(!bool(v, expr.at))
                        else -> fail("지원하지 않는 연산입니다.", expr.at)
                    }
                }
                is Expr.Binary -> {
                    val a = eval(expr.a, depth + 1)
                    when (expr.op) {
                        "and" -> Value.Bool(bool(a, expr.at) && bool(eval(expr.b, depth + 1), expr.at))
                        "or" -> Value.Bool(bool(a, expr.at) || bool(eval(expr.b, depth + 1), expr.at))
                        else -> binary(expr.op, a, eval(expr.b, depth + 1), expr.at)
                    }
                }
                is Expr.Call -> call(expr.name, expr.args.map { eval(it, depth + 1) }, expr.at)
            }
        }
        private fun num(v: Value, at: Token) = (v as? Value.Num)?.value ?: fail("숫자 값이 필요합니다.", at)
        private fun bool(v: Value, at: Token) = (v as? Value.Bool)?.value ?: fail("true 또는 false 값이 필요합니다.", at)
        private fun int(v: Value, at: Token, max: Int, what: String): Int {
            val n = num(v, at)
            if (n < BigDecimal.ZERO || n > BigDecimal.valueOf(max.toLong()) || n.stripTrailingZeros().scale() > 0)
                fail("$what: 0~${max}의 정수가 필요합니다.", at)
            return n.intValueExact()
        }
        private fun scalar(v: Value, at: Token): Value = if (v is Value.Items) fail("중첩 목록은 지원하지 않습니다.", at) else v
        private fun txt(s: String, at: Token): Value.Text {
            if (s.length > MAX_TEXT_CHARS) fail("문자열 길이 한도를 초과했습니다.", at)
            return Value.Text(s)
        }
        private fun items(v: List<Value>, at: Token): Value.Items {
            if (v.size > MAX_LIST_SIZE) fail("목록 크기 한도를 초과했습니다.", at)
            return Value.Items(v)
        }
        private fun equal(a: Value, b: Value): Boolean = when {
            a is Value.Num && b is Value.Num -> a.value.compareTo(b.value) == 0
            a is Value.Bool && b is Value.Bool -> a.value == b.value
            a is Value.Text && b is Value.Text -> a.value == b.value
            a is Value.Items && b is Value.Items -> a.value.size == b.value.size &&
                a.value.indices.all { equal(a.value[it], b.value[it]) }
            else -> false
        }
        private fun cmp(a: Value, b: Value, at: Token): Int = when {
            a is Value.Num && b is Value.Num -> a.value.compareTo(b.value)
            a is Value.Text && b is Value.Text -> a.value.compareTo(b.value)
            else -> fail("순서 비교는 같은 종류의 숫자 또는 문자열만 가능합니다.", at)
        }
        private fun binary(op: String, a: Value, b: Value, at: Token): Value = when (op) {
            "==" -> Value.Bool(equal(a, b))
            "!=" -> Value.Bool(!equal(a, b))
            "<" -> Value.Bool(cmp(a, b, at) < 0)
            ">" -> Value.Bool(cmp(a, b, at) > 0)
            "<=" -> Value.Bool(cmp(a, b, at) <= 0)
            ">=" -> Value.Bool(cmp(a, b, at) >= 0)
            "+" -> when {
                a is Value.Text && b is Value.Text -> txt(a.value + b.value, at)
                a is Value.Items && b is Value.Items -> items(a.value + b.value, at)
                else -> number(num(a, at).add(num(b, at), math), at)
            }
            "-" -> number(num(a, at).subtract(num(b, at), math), at)
            "*" -> number(num(a, at).multiply(num(b, at), math), at)
            "/", "%" -> {
                val x = num(a, at); val y = num(b, at)
                if (y.signum() == 0) fail("0으로 나눌 수 없습니다.", at)
                number(if (op == "/") x.divide(y, math) else x.remainder(y, math), at)
            }
            else -> fail("지원하지 않는 연산입니다.", at)
        }
        private fun call(name: String, args: List<Value>, at: Token): Value {
            val a = args[0]
            return when (name) {
                "len" -> {
                    val n = when (a) {
                        is Value.Items -> a.value.size
                        is Value.Text -> a.value.codePointCount(0, a.value.length)
                        else -> fail("len에는 문자열 또는 목록이 필요합니다.", at)
                    }
                    number(BigDecimal.valueOf(n.toLong()), at)
                }
                "at" -> {
                    when (a) {
                        is Value.Items -> {
                            val i = int(args[1], at, MAX_LIST_SIZE, "색인")
                            a.value.getOrNull(i) ?: fail("목록 색인이 범위를 벗어났습니다.", at)
                        }
                        is Value.Text -> {
                            val i = int(args[1], at, MAX_TEXT_CHARS, "색인")
                            if (i >= a.value.codePointCount(0, a.value.length)) fail("문자열 색인이 범위를 벗어났습니다.", at)
                            val start = a.value.offsetByCodePoints(0, i)
                            txt(a.value.substring(start, a.value.offsetByCodePoints(start, 1)), at)
                        }
                        else -> fail("at에는 문자열 또는 목록이 필요합니다.", at)
                    }
                }
                "append" -> {
                    val seq = (a as? Value.Items)?.value ?: fail("append에는 목록이 필요합니다.", at)
                    items(seq + scalar(args[1], at), at)
                }
                "sum" -> {
                    val seq = (a as? Value.Items)?.value ?: fail("sum에는 숫자 목록이 필요합니다.", at)
                    var n = BigDecimal.ZERO
                    for (item in seq) {
                        budget.tick(at)
                        n = number(n.add(num(item, at), math), at).value
                    }
                    number(n, at)
                }
                "contains" -> when (a) {
                    is Value.Items -> {
                        val b = scalar(args[1], at)
                        Value.Bool(a.value.any { equal(it, b) })
                    }
                    is Value.Text -> {
                        val b = (args[1] as? Value.Text)?.value ?: fail("문자열 검색값이 필요합니다.", at)
                        Value.Bool(a.value.contains(b))
                    }
                    else -> fail("contains에는 문자열 또는 목록이 필요합니다.", at)
                }
                "text" -> txt(render(scalar(a, at), at), at)
                else -> fail("허용되지 않은 함수입니다.", at)
            }
        }
        private fun render(v: Value, at: Token): String = when (v) {
            is Value.Num -> v.value.stripTrailingZeros().toPlainString()
            is Value.Bool -> v.value.toString()
            is Value.Text -> v.value
            is Value.Items -> {
                val out = StringBuilder("[")
                for ((i, item) in v.value.withIndex()) {
                    budget.tick(at)
                    if (i > 0) out.append(", ")
                    if (item is Value.Text) {
                        out.append('"')
                        for (c in item.value) out.append(when (c) {
                            '\\' -> "\\\\"
                            '"' -> "\\\""
                            '\n' -> "\\n"
                            '\t' -> "\\t"
                            else -> c.toString()
                        })
                        out.append('"')
                    } else out.append(render(item, at))
                    if (out.length > MAX_OUTPUT_BYTES) fail("출력 한도를 초과했습니다.", at)
                }
                out.append(']').toString()
            }
        }
    }
}
