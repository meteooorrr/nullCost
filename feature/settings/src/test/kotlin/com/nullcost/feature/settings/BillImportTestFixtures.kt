package com.nullcost.feature.settings

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object BillImportTestFixtures {
    val SAMPLE_WECHAT_CSV: String = """
        微信支付账单明细,,,,,,,,
        微信昵称：[测试用户],,,,,,,,
        起始时间：[2026-05-01 00:00:00] 终止时间：[2026-05-31 23:59:59],,,,,,,,
        ----------------------微信支付账单明细列表--------------------,,,,,,,,
        交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
        2026-05-10 08:30:00,商户消费,瑞幸咖啡,生椰拿铁,支出,¥18.50,零钱,支付成功,wx001,m001,/
        2026-05-10 12:15:00,商户消费,美团外卖,午饭套餐,支出,¥32.00,招商银行储蓄卡,支付成功,wx002,m002,公司午餐
        2026-05-10 15:00:00,商户消费-退款,瑞幸咖啡,退货退款,收入,¥18.50,零钱,已全额退款,wx003,m003,/
        2026-05-11 09:00:00,零钱提现,招商银行,/,/,¥500.00,零钱,提现已到账,wx004,m004,/
        2026-05-11 10:00:00,微信红包,老王,生日红包,收入,¥88.00,零钱,已存入零钱,wx005,m005,/
    """.trimIndent()

    val SAMPLE_WECHAT_WITH_MALFORMED_CSV: String = """
        交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
        2026-05-12 09:00:00,商户消费,滴滴出行,快车行程,支出,¥24.00,零钱,支付成功,wx010,m010,/
        INVALID_DATE,商户消费,异常商户,损坏行,支出,¥10.00,零钱,支付成功,wx011,m011,/
        2026-05-12 10:00:00,商户消费,异常金额,损坏金额,支出,NOT_A_NUMBER,零钱,支付成功,wx012,m012,/
    """.trimIndent()

    val SAMPLE_ALIPAY_MODERN_CSV: String = """
        支付宝交易记录明细查询,,,,,,,,
        ----------------------交易记录明细列表--------------------,,,,,,,,
        交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
        2026-05-14 09:20:00,餐饮美食,麦当劳,mcd@alipay.com,巨无霸套餐,支出,39.90,余额宝,交易成功,ali001,am001,早餐
        2026-05-14 14:10:00,宠物美容,萌宠之家,pet@alipay.com,猫咪洗澡,支出,128.00,花呗,交易成功,ali002,am002,
        2026-05-14 16:00:00,数码配件,极客旗舰店,geek@alipay.com,未支付耳机,支出,299.00,花呗,交易关闭,ali003,am003,
        2026-05-14 18:30:00,宠物美容,萌宠之家,pet@alipay.com,猫粮采购,支出,66.00,余额宝,交易成功,ali004,am004,
        2026-05-15 10:00:00,理财收益,余额宝,yeb@alipay.com,收益发放,收入,12.34,余额宝,交易成功,ali005,am005,
    """.trimIndent()

    val SAMPLE_CUSTOM_CSV: String = """
        日期,方向,金额,分类,商户,账户,备注,标签
        2026-05-18 11:30:00,支出,45.00,餐饮,沙县小吃,工资卡,工作日午饭,报销;差旅
        2026-05-18 11:30:00,支出,45.00,餐饮,沙县小吃,工资卡,工作日午饭,报销
        2026-05-19 19:00:00,支出,210.00,露营装备,户外店,信用卡,帐篷配件,旅行
        2026-05-20 09:00:00,收入,1200.00,稿费收入,科技杂志,银行卡,专栏约稿,副业
    """.trimIndent()

    fun gbkBytes(text: String): ByteArray = text.toByteArray(Charset.forName("GB18030"))

    fun buildTwoSheetCustomXlsx(): ByteArray {
        val sheet1Rows = listOf(
            listOf("说明", "第一页封面"),
            listOf("导出日期", "2026-05-25"),
        )
        val sheet2Rows = listOf(
            listOf("交易日期", "收支", "金额", "分类", "商户", "备注"),
            listOf("2026-05-21 12:00:00", "支出", "55.00", "餐饮", "海底捞", "工作聚餐"),
            listOf("2026-05-22 18:00:00", "支出", "99.00", "桌游聚会", "桌游吧", "周末活动"),
        )
        val entries = linkedMapOf(
            "xl/workbook.xml" to (
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                    """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
                    """<sheets>""" +
                    """<sheet name="封面" sheetId="1" r:id="rId1"/>""" +
                    """<sheet name="明细表" sheetId="2" r:id="rId2"/>""" +
                    """</sheets></workbook>"""
                ).toByteArray(Charsets.UTF_8),
            "xl/_rels/workbook.xml.rels" to (
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                    """<Relationship Id="rId1" """ +
                    """Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" """ +
                    """Target="worksheets/sheet1.xml"/>""" +
                    """<Relationship Id="rId2" """ +
                    """Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" """ +
                    """Target="worksheets/sheet2.xml"/>""" +
                    """</Relationships>"""
                ).toByteArray(Charsets.UTF_8),
            "xl/worksheets/sheet1.xml" to inlineSheetXml(sheet1Rows).toByteArray(Charsets.UTF_8),
            "xl/worksheets/sheet2.xml" to inlineSheetXml(sheet2Rows).toByteArray(Charsets.UTF_8),
        )
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun inlineSheetXml(rows: List<List<String>>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { rowIdx, cells ->
            val rNum = rowIdx + 1
            append("""<row r="$rNum">""")
            cells.forEachIndexed { colIdx, text ->
                val colLetter = ('A' + colIdx).toString()
                append("""<c r="$colLetter$rNum" t="inlineStr"><is><t>$text</t></is></c>""")
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }
}
