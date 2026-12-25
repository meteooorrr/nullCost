package com.nullcost.core.parser

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Decoded text paired with the resolved charset metadata from [BillCharsetDetector].
 */
data class BillDecodedText(
    val text: String,
    val charset: Charset,
    val charsetName: String,
    val hasUtf8Bom: Boolean,
)

/**
 * Pure-JVM deterministic charset detector and decoder for Chinese bill CSV files.
 *
 * Detection order (when no explicit charset override is supplied):
 * 1. UTF-8 BOM (`0xEF 0xBB 0xBF`) -> `UTF-8` (with BOM stripped).
 * 2. Strict UTF-8 validation (`CodingErrorAction.REPORT` for malformed/unmappable bytes) -> `UTF-8`.
 * 3. Fallback -> `GB18030` (superset of GBK, covering official Alipay Chinese CSV exports,
 *    full-width punctuation, `¥`/`￥`, and rare CJK characters).
 */
object BillCharsetDetector {
    val GB18030: Charset = Charset.forName("GB18030")

    private const val UTF8_BOM_CHAR: Char = '\uFEFF'
    private const val UTF8_BOM_LENGTH: Int = 3
    private const val BOM_BYTE_0: Byte = 0xEF.toByte()
    private const val BOM_BYTE_1: Byte = 0xBB.toByte()
    private const val BOM_BYTE_2: Byte = 0xBF.toByte()

    fun hasUtf8Bom(bytes: ByteArray): Boolean =
        bytes.size >= UTF8_BOM_LENGTH &&
            bytes[0] == BOM_BYTE_0 &&
            bytes[1] == BOM_BYTE_1 &&
            bytes[2] == BOM_BYTE_2

    /**
     * Returns true iff the specified slice of [bytes] is strictly valid UTF-8 without malformed
     * or unmappable byte sequences.
     */
    fun isValidStrictUtf8(
        bytes: ByteArray,
        offset: Int = 0,
        length: Int = bytes.size - offset,
    ): Boolean {
        if (offset < 0 || length < 0 || offset > bytes.size - length) return false
        return decodeStrictUtf8OrNull(bytes, offset, length) != null
    }

    /**
     * Detects the charset of [bytes] using UTF-8 BOM -> strict UTF-8 -> GB18030 fallback.
     */
    fun detectCharset(bytes: ByteArray): Charset = when {
        hasUtf8Bom(bytes) -> Charsets.UTF_8
        isValidStrictUtf8(bytes) -> Charsets.UTF_8
        else -> GB18030
    }

    /**
     * Decodes [bytes] using [explicitCharset] when provided, or auto-detecting UTF-8 BOM /
     * strict UTF-8 / GB18030 otherwise.
     */
    fun decode(
        bytes: ByteArray,
        explicitCharset: Charset? = null,
    ): BillDecodedText {
        if (explicitCharset != null) {
            return decodeWithExplicitCharset(bytes, explicitCharset)
        }
        if (hasUtf8Bom(bytes)) {
            val text = String(bytes, UTF8_BOM_LENGTH, bytes.size - UTF8_BOM_LENGTH, Charsets.UTF_8)
                .removePrefix(UTF8_BOM_CHAR.toString())
            return BillDecodedText(
                text = text,
                charset = Charsets.UTF_8,
                charsetName = Charsets.UTF_8.name(),
                hasUtf8Bom = true,
            )
        }
        val strictUtf8 = decodeStrictUtf8OrNull(bytes, offset = 0, length = bytes.size)
        if (strictUtf8 != null) {
            return BillDecodedText(
                text = strictUtf8.removePrefix(UTF8_BOM_CHAR.toString()),
                charset = Charsets.UTF_8,
                charsetName = Charsets.UTF_8.name(),
                hasUtf8Bom = false,
            )
        }
        val gbText = String(bytes, GB18030).removePrefix(UTF8_BOM_CHAR.toString())
        return BillDecodedText(
            text = gbText,
            charset = GB18030,
            charsetName = GB18030.name(),
            hasUtf8Bom = false,
        )
    }

    private fun decodeWithExplicitCharset(
        bytes: ByteArray,
        charset: Charset,
    ): BillDecodedText {
        val stripUtf8Bom = charset == Charsets.UTF_8 && hasUtf8Bom(bytes)
        val start = if (stripUtf8Bom) UTF8_BOM_LENGTH else 0
        val rawText = String(bytes, start, bytes.size - start, charset)
        return BillDecodedText(
            text = rawText.removePrefix(UTF8_BOM_CHAR.toString()),
            charset = charset,
            charsetName = charset.name(),
            hasUtf8Bom = stripUtf8Bom,
        )
    }

    private fun decodeStrictUtf8OrNull(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): String? {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }
}
