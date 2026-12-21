package kr.cheomdan.ai

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Read only the exact, user-selected UTF-8 script. Never import or execute
 * another file, and never infer executable instructions from documents. */
object ScriptFile {
    fun decode(bytes: ByteArray): String {
        require(bytes.isNotEmpty() && bytes.size <= ScriptTools.MAX_SOURCE_BYTES) { "스크립트 파일은 1~8192바이트까지 가능합니다." }
        val text = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (_: Exception) { throw IllegalArgumentException("UTF-8 텍스트 스크립트 파일만 읽을 수 있습니다.") }
        require(text.isNotBlank()) { "스크립트가 비어 있습니다." }
        require(text.none { (it.isISOControl() && it !in listOf('\r','\n','\t')) || Character.getType(it) == Character.FORMAT.toInt() }) {
            "스크립트 파일에 허용되지 않는 제어 문자가 있습니다."
        }
        return text
    }
}
