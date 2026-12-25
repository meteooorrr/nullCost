package com.nullcost.core.parser

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillCharsetDetectorTest {
    private val gbkCharset: Charset = Charset.forName("GBK")
    private val gb18030Charset: Charset = Charset.forName("GB18030")

    @Test
    fun `detects utf8 with bom and strips bom bytes cleanly`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val original = "交易时间,交易分类,交易对方,商品说明,收/支,金额\r\n2025-05-01 08:00:00,餐饮美食,星巴克,拿铁,支出,¥35.50\r\n"
        val bytes = bom + original.toByteArray(Charsets.UTF_8)

        assertTrue(BillCharsetDetector.hasUtf8Bom(bytes))
        assertEquals(Charsets.UTF_8, BillCharsetDetector.detectCharset(bytes))

        val decoded = BillCharsetDetector.decode(bytes)
        assertEquals(Charsets.UTF_8, decoded.charset)
        assertEquals("UTF-8", decoded.charsetName)
        assertTrue(decoded.hasUtf8Bom)
        assertEquals(original, decoded.text)
    }

    @Test
    fun `detects strict utf8 without bom including chinese punctuation and currency symbols`() {
        val original = "支付宝交易记录明细查询\n账号:[test***@example.com]\n金额（元）,￥1,280.50\n"
        val bytes = original.toByteArray(Charsets.UTF_8)

        assertFalse(BillCharsetDetector.hasUtf8Bom(bytes))
        assertTrue(BillCharsetDetector.isValidStrictUtf8(bytes))
        assertEquals(Charsets.UTF_8, BillCharsetDetector.detectCharset(bytes))

        val decoded = BillCharsetDetector.decode(bytes)
        assertEquals(Charsets.UTF_8, decoded.charset)
        assertEquals("UTF-8", decoded.charsetName)
        assertFalse(decoded.hasUtf8Bom)
        assertEquals(original, decoded.text)
    }

    @Test
    fun `auto detects gbk encoded chinese alipay bytes and decodes via gb18030 without mojibake`() {
        val original = "支付宝交易记录明细查询\r\n" +
            "交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号\r\n" +
            "2025-05-18 12:30:15 ,餐饮美食 ,某生鲜超市 ,牛排（精品）￥128.50 ,支出 ,128.50 ,花呗 ,交易成功 ,202505180001\t\r\n"
        val gbkBytes = original.toByteArray(gbkCharset)

        assertFalse(BillCharsetDetector.hasUtf8Bom(gbkBytes))
        assertFalse(BillCharsetDetector.isValidStrictUtf8(gbkBytes))
        assertEquals(gb18030Charset, BillCharsetDetector.detectCharset(gbkBytes))

        val decoded = BillCharsetDetector.decode(gbkBytes)
        assertEquals(gb18030Charset, decoded.charset)
        assertEquals("GB18030", decoded.charsetName)
        assertFalse(decoded.hasUtf8Bom)
        assertEquals(original, decoded.text)
    }

    @Test
    fun `auto detects gb18030 four-byte rare characters and full-width symbols`() {
        val original = "收款人：张䶮（𠀀），金额：￥88.88，备注：支付宝账单\t\n"
        val gb18030Bytes = original.toByteArray(gb18030Charset)

        assertFalse(BillCharsetDetector.isValidStrictUtf8(gb18030Bytes))
        val decoded = BillCharsetDetector.decode(gb18030Bytes)
        assertEquals(gb18030Charset, decoded.charset)
        assertEquals(original, decoded.text)
    }

    @Test
    fun `supports explicit charset override and handles pure ascii`() {
        val ascii = "col1,col2\n100,200\n"
        val asciiDecoded = BillCharsetDetector.decode(ascii.toByteArray(Charsets.US_ASCII))
        assertEquals(Charsets.UTF_8, asciiDecoded.charset)
        assertEquals(ascii, asciiDecoded.text)

        val gbkText = "支付宝花呗还款,500.00"
        val gbkBytes = gbkText.toByteArray(gbkCharset)
        val explicit = BillCharsetDetector.decode(gbkBytes, explicitCharset = gbkCharset)
        assertEquals(gbkCharset, explicit.charset)
        assertEquals("GBK", explicit.charsetName)
        assertEquals(gbkText, explicit.text)
    }

    @Test
    fun `csv table reader readAutoDetect enforces byte limits and rejects empty or bom-only input`() {
        val gbkCsv = "交易时间,金额\r\n2025-05-01 09:00:00,35.50\r\n".toByteArray(gbkCharset)
        val ok = CsvTableReader.readAutoDetect(gbkCsv)
        assertTrue(ok is BillTableReadOutcome.Success)
        val table = (ok as BillTableReadOutcome.Success).table
        assertEquals("GB18030", table.detectedCharset)
        assertEquals(listOf("交易时间", "金额"), table.rows[0].cells)

        val tooLarge = CsvTableReader.readAutoDetect(gbkCsv, limits = CsvLimits(maxBytes = 8))
        assertEquals(
            BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            (tooLarge as BillTableReadOutcome.Failure).reason,
        )

        val empty = CsvTableReader.readAutoDetect(ByteArray(0))
        assertEquals(BillReadFailureReason.EMPTY_INPUT, (empty as BillTableReadOutcome.Failure).reason)

        val bomOnly = CsvTableReader.readAutoDetect(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        assertEquals(BillReadFailureReason.EMPTY_INPUT, (bomOnly as BillTableReadOutcome.Failure).reason)
    }

    @Test
    fun `detects gb18030 even when a long ascii-only header prefix precedes gbk chinese data rows`() {
        val longAsciiPrefix = buildString {
            repeat(200) { idx ->
                append("ASCII-PREAMBLE-LINE-$idx,account=13800138000,period=2025-05-01..2025-05-31\r\n")
            }
        }
        val gbkChineseSuffix = "交易时间,交易分类,交易对方,商品说明,收/支,金额,交易状态\r\n" +
            "2025-05-18 12:30:15,餐饮美食,某生鲜超市,精品牛排,支出,￥128.50,交易成功\r\n"
        val original = longAsciiPrefix + gbkChineseSuffix
        val bytes = original.toByteArray(gbkCharset)

        assertTrue("Expected long ASCII prefix > 10KB", longAsciiPrefix.length > 10_000)
        assertFalse(BillCharsetDetector.isValidStrictUtf8(bytes))
        assertEquals(gb18030Charset, BillCharsetDetector.detectCharset(bytes))

        val decoded = BillCharsetDetector.decode(bytes)
        assertEquals(gb18030Charset, decoded.charset)
        assertEquals("GB18030", decoded.charsetName)
        assertFalse(decoded.hasUtf8Bom)
        assertEquals(original, decoded.text)
    }
}
