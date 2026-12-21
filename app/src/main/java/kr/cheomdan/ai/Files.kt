package kr.cheomdan.ai

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

fun InputStream.readLimited(max: Int, message: String): ByteArray {
    val out = ByteArrayOutputStream(); val buf = ByteArray(65536)
    while (true) {
        val n = read(buf); if (n < 0) break
        require(out.size() + n <= max) { message }
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/** 파일을 글로 바꾸고 조각낸다. PDF는 안드로이드 기능이 필요해 [MainActivity] 쪽에서 글로 바꿔 넘긴다. */
object DocText {
    const val MAX_FILE = 30 * 1024 * 1024
    const val MAX_CHARS = 1_000_000

    fun extract(name: String, bytes: ByteArray): String {
        require(bytes.size <= MAX_FILE) { "파일이 너무 큽니다(30MB까지)." }
        val ext = name.substringAfterLast('.', "").lowercase()
        val text = when (ext) {
            "docx" -> docx(bytes)
            "html", "htm" -> html(decode(bytes))
            "txt", "md", "csv", "json", "log", "xml", "yml", "yaml", "kt", "java", "js", "ts", "py", "go", "rs", "c", "cpp", "h", "sol", "sh", "toml", "css", "sql" -> decode(bytes)
            else -> error("읽을 수 없는 형식입니다. PDF, DOCX, TXT, MD, HTML, CSV, JSON, 코드 파일을 넣어 주세요.")
        }
        return clean(text)
    }

    fun clean(t: String): String {
        val s = t.replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "").replace(Regex("[ \\t\\u00A0]+"), " ").replace(Regex(" ?\\n ?"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
        require(s.isNotEmpty()) { "파일에서 글자를 찾지 못했습니다. 사진으로 된 문서는 읽을 수 없습니다." }
        require(s.length <= MAX_CHARS) { "글이 너무 깁니다(100만 자까지). 나눠서 넣어 주세요." }
        return s
    }

    private fun decode(b: ByteArray): String {
        fun strict(c: Charset) = runCatching { c.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString() }.getOrNull()
        val s = if (b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) String(b, Charsets.UTF_16) else strict(Charsets.UTF_8)
            ?: listOf("MS949", "x-windows-949", "EUC-KR").firstNotNullOfOrNull { n -> runCatching { Charset.forName(n) }.getOrNull()?.let { strict(it) } } ?: error("글자 형식을 알 수 없는 파일입니다.")
        return s.removePrefix("﻿")
    }

    private fun entities(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
    private fun html(s: String) = entities(s.replace(Regex("(?is)<(script|style|head|noscript)[^>]*>.*?</\\1>"), " ").replace(Regex("(?i)<(br|/p|/div|/li|/h[1-6]|/tr)[^>]*>"), "\n").replace(Regex("(?s)<[^>]+>"), " "))
    private fun docx(b: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            var entries = 0
            var remaining = 40 * 1024 * 1024
            val buf = ByteArray(65536)
            while (true) {
                val e = z.nextEntry ?: break
                require(++entries <= 2048) { "문서 구성 파일이 너무 많습니다." }
                if (e.name == "word/document.xml") {
                    val x = String(z.readLimited(remaining, "문서가 너무 큽니다."), Charsets.UTF_8)
                    return entities(x.replace(Regex("<w:(br|tab)[^>]*/>"), " ").replace("</w:p>", "\n").replace(Regex("<[^>]+>"), ""))
                }
                // nextEntry otherwise silently inflates skipped entries without a limit.
                while (true) {
                    val n = z.read(buf); if (n < 0) break
                    remaining -= n
                    require(remaining >= 0) { "문서가 너무 큽니다." }
                }
            }
        }
        error("DOCX 파일을 읽지 못했습니다.")
    }

    /** 문단과 문장 경계를 지키며 약 500자씩. 앞 조각의 마지막 문장을 조금 겹친다. */
    fun chunks(text: String, size: Int = 500): List<String> {
        val parts = ArrayList<String>()
        for (p in text.split(Regex("\\n+"))) {
            if (p.isBlank()) continue
            if (p.length <= size) { parts += p.trim(); continue }
            for (s in p.split(Regex("(?<=[.!?。])\\s+"))) { var r = s.trim(); while (r.length > size) { parts += r.take(size); r = r.drop(size) }; if (r.isNotEmpty()) parts += r }
        }
        val out = ArrayList<String>(); val cur = StringBuilder(); var last = ""
        for (p in parts) {
            if (cur.isNotEmpty() && cur.length + p.length + 1 > size) {
                out += cur.toString(); cur.setLength(0)
                if (last.length <= 80) cur.append(last)
            }
            if (cur.isNotEmpty()) cur.append('\n')
            cur.append(p); last = p
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }
}

/** 기억·대화·자료·노트를 파일 하나로. 비밀번호를 넣으면 AES-256-GCM으로 잠근다. */
object Backup {
    private val MAGIC = "CDAI1".toByteArray()
    private const val ROUNDS = 210_000
    private const val MAX = 300 * 1024 * 1024
    private const val MAX_ENTRY = 32 * 1024 * 1024
    private const val MAX_ENTRIES = 10000
    private val allowed = Regex("(settings|memories|unknowns|daily|quiz)\\.json|(chats|docs)/[A-Za-z0-9-]{1,64}\\.json")

    private fun key(pw: String, salt: ByteArray) = SecretKeySpec(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw.toCharArray(), salt, ROUNDS, 256)).encoded, "AES")

    fun make(root: File, password: String): ByteArray {
        val bo = ByteArrayOutputStream()
        var count = 0; var total = 0L
        ZipOutputStream(bo).use { z ->
            root.walkTopDown().filter { it.isFile }.forEach { f ->
                val n = f.relativeTo(root).path.replace(File.separatorChar, '/')
                if (allowed.matches(n)) {
                    require(++count <= MAX_ENTRIES && f.length() <= MAX_ENTRY && f.length() <= MAX - total) { "백업이 너무 큽니다." }
                    total += f.length()
                    z.putNextEntry(ZipEntry(n)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
                }
            }
        }
        val zip = bo.toByteArray()
        require(zip.size <= MAX - 49) { "백업이 너무 큽니다." }
        if (password.isEmpty()) return zip
        val salt = ByteArray(16); val iv = ByteArray(12); SecureRandom().run { nextBytes(salt); nextBytes(iv) }
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv)); c.updateAAD(MAGIC)
        return MAGIC + salt + iv + c.doFinal(zip)
    }

    fun isLocked(b: ByteArray) = b.size > 33 && b.copyOf(5).contentEquals(MAGIC)

    /** 전부 풀어서 확인한 뒤에만 바꿔 끼운다. 중간에 실패하면 지금 기억은 그대로다. */
    fun restore(root: File, data: ByteArray, password: String): Int {
        require(data.size <= MAX) { "백업이 너무 큽니다." }
        val zip = if (isLocked(data)) {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(password, data.copyOfRange(5, 21)), GCMParameterSpec(128, data.copyOfRange(21, 33))); c.updateAAD(MAGIC)
            try { c.doFinal(data, 33, data.size - 33) } catch (_: AEADBadTagException) { error("비밀번호가 다르거나 파일이 손상됐습니다.") }
        } else data
        val next = File(root.parentFile, root.name + ".next"); next.deleteRecursively(); next.mkdirs()
        var count = 0; var total = 0L; val names = HashSet<String>()
        try {
            ZipInputStream(ByteArrayInputStream(zip)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    require(!e.isDirectory && allowed.matches(e.name)) { "첨단 AI 백업 파일이 아닙니다." }
                    require(names.add(e.name) && names.size <= MAX_ENTRIES) { "중복되거나 너무 많은 백업 파일입니다." }
                    val b = z.readLimited(minOf(MAX_ENTRY.toLong(), MAX - total).toInt(), "백업이 너무 큽니다."); total += b.size
                    BackupValidation.check(e.name, String(b, Charsets.UTF_8))
                    File(next, e.name).apply { parentFile?.mkdirs(); writeBytes(b) }; count++
                }
            }
            require(count > 0) { "첨단 AI 백업 파일이 아닙니다." }
        } catch (t: Throwable) { next.deleteRecursively(); throw if (t is org.json.JSONException) IllegalStateException("백업 파일이 손상됐습니다.") else t }
        val old = File(root.parentFile, root.name + ".old"); old.deleteRecursively()
        check(!root.exists() || root.renameTo(old)) { "복원하지 못했습니다." }
        if (!next.renameTo(root)) { old.renameTo(root); error("복원하지 못했습니다. 기존 기억은 그대로입니다.") }
        old.deleteRecursively()
        return count
    }

    /** 복원 도중 앱이 꺼졌을 때 되돌린다. */
    fun recover(root: File) {
        val old = File(root.parentFile, root.name + ".old")
        if (old.exists()) { if (!root.exists()) check(old.renameTo(root)) { "기존 자료를 되돌리지 못했습니다." } else old.deleteRecursively() }
        File(root.parentFile, root.name + ".next").deleteRecursively()
    }
}
