package com.nullcost.core.parser

/**
 * Anonymized realistic modern CSV, legacy CSV, and XLSX fixtures for [AlipayBillParserTest].
 */
internal object AlipayBillTestFixtures {
    fun buildRealisticModernAlipayCsv(): String = listOf(
        "------------------------------------------------------------------------------------",
        "支付宝（中国）网络技术有限公司  电子客户回单",
        "导出信息：",
        "姓名：测试用户B",
        "支付宝账户：138****8888",
        "起始时间：[2025-05-01 00:00:00]    终止时间：[2025-05-31 23:59:59]",
        "导出交易类型：[全部]",
        "导出时间：[2025-06-01 10:00:00]",
        "共13笔记录",
        "收入：3笔 6081.25元",
        "支出：4笔 1365.91元",
        "不计收支：6笔 5535.50元",
        "------------------------支付宝（中国）网络技术有限公司  电子客户回单------------------------",
        "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,",
        "2025-05-18 12:30:15 ,餐饮美食 ,某生鲜超市 ,merchant@alipay.com ,\"牛排, 蔬菜套装\",支出 ,\"1,280.50\" ," +
            "花呗&红包 ,交易成功 ,202505182200140001\t,M202505180001\t,周末采买 ,",
        "2025-05-19 09:10:00 ,餐饮美食 ,某外卖平台 ,waimai@alipay.com ,早餐套餐 ,支出 ,35.50 ," +
            "余额宝 ,交易成功 ,202505192200140002\t,M202505190002\t,/ ,",
        "2025-05-19 09:45:00 ,餐饮美食 ,某外卖平台 ,waimai@alipay.com ,退款-早餐套餐 ,不计收支 ,35.50 ," +
            "余额宝 ,退款成功 ,202505192200140003\t,M202505190002\t,/ ,",
        "2025-05-20 10:15:00 ,退款 ,某服饰旗舰店 ,shop@alipay.com ,售后退款-T恤 ,收入 ,80.00 ," +
            "账户余额 ,退款成功 ,202505202200140004\t,M202505200004\t,/ ,",
        "2025-05-20 11:00:00 ,日用百货 ,某电商商户 ,mall@alipay.com ,未支付商品 ,不计收支 ,49.90 ," +
            "花呗 ,交易关闭 ,202505202200140005\t,M202505200005\t,/ ,",
        "2025-05-20 12:00:00 ,数码电器 ,某数码店 ,digital@alipay.com ,待支付耳机 ,支出 ,199.00 ," +
            "花呗 ,等待付款 ,202505202200140006\t,M202505200006\t,/ ,",
        "2025-05-21 18:00:00 ,转账红包 ,某科技公司 ,hr@company.com ,五月奖金 ,收入 ,6000.00 ," +
            "账户余额 ,交易成功 ,202505212200140007\t,/ ,奖金 ,",
        "2025-05-22 06:00:00 ,投资理财 ,余额宝 ,yeb@alipay.com ,余额宝-2025.05.21-收益发放 ,收入 ,1.25 ," +
            "余额宝 ,交易成功 ,202505222200140008\t,/ ,/ ,",
        "2025-05-23 09:00:00 ,信用借还 ,花呗 ,huabei@alipay.com ,花呗主动还款 ,不计收支 ,1500.00 ," +
            "招商银行储蓄卡(5678) ,交易成功 ,202505232200140009\t,/ ,/ ,",
        "2025-05-24 10:00:00 ,信用借还 ,花呗 ,huabei@alipay.com ,花呗主动还款 ,不计收支 ,1000.00 ," +
            "招商银行储蓄卡(5678) ,还款失败 ,202505242200140010\t,/ ,/ ,",
        "2025-05-25 14:00:00 ,投资理财 ,余额宝 ,yeb@alipay.com ,余额宝-单次转入 ,不计收支 ,2000.00 ," +
            "工商银行储蓄卡(9012) ,交易成功 ,202505252200140011\t,/ ,/ ,",
        "2025-05-26 16:00:00 ,转账红包 ,提现-工商银行(9012) ,/ ,提现 ,不计收支 ,1000.00 ," +
            "账户余额 ,交易成功 ,202505262200140012\t,/ ,/ ,",
        "2025-05-27 08:30:00 ,交通出行 ,地铁出行 ,metro@alipay.com ,乘车优惠 ,支出 ,￥0.01 ," +
            "建设银行信用卡(3456) ,交易成功 ,202505272200140013\t,M202505270013\t,/ ,",
        "------------------------------------------------------------------------------------",
        "特别提示：",
        "1. 本电子回单仅供个人核对账目使用。",
        "2. 交易关闭及未支付订单不产生实际资金变动。",
    ).joinToString("\r\n") + "\r\n"

    fun buildRealisticLegacyAlipayCsv(): String = listOf(
        "支付宝交易记录明细查询",
        "账号:[test***@example.com]",
        "起始日期:[2024-01-01 00:00:00]    终止日期:[2024-01-31 23:59:59]",
        "---------------------------------交易记录明细列表------------------------------------",
        "交易号                  ,商家订单号               ,交易创建时间              ,付款时间                ," +
            "最近修改时间              ,交易来源地     ,类型              ,交易对方            ,商品名称                ," +
            "金额（元）   ,收/支     ,交易状态    ,服务费（元）   ,成功退款（元）  ,备注                  ,资金状态     ,",
        "202401052200140001\t,M202401050001\t,2024-01-05 14:20:00 ,2024-01-05 14:20:05 ,2024-01-08 10:00:00 ," +
            "淘宝 ,即时到账交易 ,某电商旗舰店 ,冬季外套 ,199.00 ,支出 ,交易成功 ,0.00 ,50.00 ,部分退货 ,已支出 ,",
        "202401062200140002\t,M202401060002\t,2024-01-06 09:00:00 ,2024-01-06 09:00:02 ,2024-01-06 09:00:02 ," +
            "支付宝网站 ,转账 ,好友小王 ,转账 ,200.00 ,支出 ,交易成功 ,1.50 ,0.00 ,/ ,已支出 ,",
        "202401072200140003\t,/ ,2024-01-07 18:30:00 ,2024-01-07 18:30:00 ,2024-01-07 18:30:00 ," +
            "支付宝网站 ,转账 ,好友小李 ,聚餐AA收款 ,800.00 ,收入 ,交易成功 ,0.00 ,0.00 ,/ ,已收入 ,",
        "202401082200140004\t,M202401050001\t,2024-01-08 10:00:00 , ,2024-01-08 10:00:00 ," +
            "淘宝 ,退款 ,某电商旗舰店 ,退款-冬季外套 ,50.00 ,收入 ,退款成功 ,0.00 ,0.00 ,/ ,已收入 ,",
        "202401102200140005\t,/ ,2024-01-10 11:00:00 ,2024-01-10 11:00:00 ,2024-01-10 11:00:00 ," +
            "手机客户端 ,理财 ,余额宝 ,余额宝-转入 ,1000.00 , ,交易成功 ,0.00 ,0.00 ,/ ,资金转移 ,",
        "202401152200140006\t,/ ,2024-01-15 20:00:00 ,2024-01-15 20:00:00 ,2024-01-15 20:00:00 ," +
            "手机客户端 ,还款 ,招商银行信用卡 ,信用卡还款 ,1500.00 , ,交易成功 ,0.00 ,0.00 ,/ ,资金转移 ,",
        "202401182200140007\t,M202401180007\t,2024-01-18 15:00:00 , ,2024-01-18 15:30:00 ," +
            "淘宝 ,担保交易 ,某商店 ,未付款订单 ,99.00 ,支出 ,交易关闭 ,0.00 ,0.00 ,/ , ,",
        "202401202200140008\t,M202401200008\t,2024-01-20 12:00:00 , ,2024-01-20 12:05:00 ," +
            "手机客户端 ,转账 ,某商户 ,撤回预授权 ,66.00 ,不计收支 ,已撤回 ,0.00 ,0.00 ,/ ,资金撤回 ,",
        "------------------------------------------------------------------------------------",
        "共8笔记录",
        "已收入:1笔 800.00元",
        "待收入:0笔 0.00元",
        "已支出:2笔 399.00元",
        "待支出:0笔 0.00元",
        "导出时间:[2024-02-01 09:00:00]    用户:李四",
    ).joinToString("\r\n") + "\r\n"

    fun buildMatchingModernAlipayXlsxBytes(): ByteArray {
        val footer = listOf(
            28 to "------------------------------------------------------------------------------------",
            29 to "特别提示：",
            30 to "1. 本电子回单仅供个人核对账目使用。",
            31 to "2. 交易关闭及未支付订单不产生实际资金变动。",
        ).map { (r, text) ->
            XlsxTestWorkbookBuilder.TestRow(r, mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Shared(text)))
        }
        return XlsxTestWorkbookBuilder.buildWorkbook(
            sheetName = "支付宝账单明细",
            rows = buildXlsxPreambleRows() +
                buildXlsxHeaderAndFirstRow() +
                buildXlsxStandardDataRows() +
                footer,
        )
    }

    private fun buildXlsxPreambleRows(): List<XlsxTestWorkbookBuilder.TestRow> = listOf(
        1 to "------------------------------------------------------------------------------------",
        2 to "支付宝（中国）网络技术有限公司  电子客户回单",
        3 to "导出信息：",
        4 to "姓名：测试用户B",
        5 to "支付宝账户：138****8888",
        6 to "起始时间：[2025-05-01 00:00:00]    终止时间：[2025-05-31 23:59:59]",
        7 to "导出交易类型：[全部]",
        8 to "导出时间：[2025-06-01 10:00:00]",
        9 to "共13笔记录",
        10 to "收入：3笔 6081.25元",
        11 to "支出：4笔 1365.91元",
        12 to "不计收支：6笔 5535.50元",
        13 to "------------------------支付宝（中国）网络技术有限公司  电子客户回单------------------------",
    ).map { (r, text) ->
        XlsxTestWorkbookBuilder.TestRow(r, mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Shared(text)))
    }

    private fun buildXlsxHeaderAndFirstRow(): List<XlsxTestWorkbookBuilder.TestRow> = listOf(
        XlsxTestWorkbookBuilder.TestRow(
            rowNumber = 14,
            cellsByColumn = linkedMapOf(
                "A" to XlsxTestWorkbookBuilder.TestCell.RichShared(listOf("交易", "时间")),
                "B" to XlsxTestWorkbookBuilder.TestCell.Shared("交易分类"),
                "C" to XlsxTestWorkbookBuilder.TestCell.Shared("交易对方"),
                "D" to XlsxTestWorkbookBuilder.TestCell.Shared("对方账号"),
                "E" to XlsxTestWorkbookBuilder.TestCell.Shared("商品说明"),
                "F" to XlsxTestWorkbookBuilder.TestCell.Shared("收/支"),
                "G" to XlsxTestWorkbookBuilder.TestCell.Shared("金额"),
                "H" to XlsxTestWorkbookBuilder.TestCell.Shared("收/付款方式"),
                "I" to XlsxTestWorkbookBuilder.TestCell.Shared("交易状态"),
                "J" to XlsxTestWorkbookBuilder.TestCell.Shared("交易订单号"),
                "K" to XlsxTestWorkbookBuilder.TestCell.Shared("商家订单号"),
                "L" to XlsxTestWorkbookBuilder.TestCell.Shared("备注"),
            ),
        ),
        // Row 15: Excel serial date (45795.521006944444 = 2025-05-18 12:30:15) + numeric amount 1280.5
        XlsxTestWorkbookBuilder.TestRow(
            rowNumber = 15,
            cellsByColumn = linkedMapOf(
                "A" to XlsxTestWorkbookBuilder.TestCell.Numeric("45795.521006944444"),
                "B" to XlsxTestWorkbookBuilder.TestCell.Shared("餐饮美食"),
                "C" to XlsxTestWorkbookBuilder.TestCell.RichShared(listOf("某生鲜", "超市")),
                "D" to XlsxTestWorkbookBuilder.TestCell.Shared("merchant@alipay.com"),
                "E" to XlsxTestWorkbookBuilder.TestCell.Inline("牛排, 蔬菜套装"),
                "F" to XlsxTestWorkbookBuilder.TestCell.Shared("支出"),
                "G" to XlsxTestWorkbookBuilder.TestCell.Numeric("1280.5"),
                "H" to XlsxTestWorkbookBuilder.TestCell.Shared("花呗&红包"),
                "I" to XlsxTestWorkbookBuilder.TestCell.Shared("交易成功"),
                "J" to XlsxTestWorkbookBuilder.TestCell.Shared("202505182200140001\t"),
                "K" to XlsxTestWorkbookBuilder.TestCell.Shared("M202505180001\t"),
                "L" to XlsxTestWorkbookBuilder.TestCell.Inline("周末采买"),
            ),
        ),
    )

    private fun buildXlsxStandardDataRows(): List<XlsxTestWorkbookBuilder.TestRow> = listOf(
        alipayXlsxRow(
            16, "2025-05-19 09:10:00", "餐饮美食", "某外卖平台", "waimai@alipay.com", "早餐套餐",
            "支出", "35.5", "余额宝", "交易成功", "202505192200140002", "M202505190002", "/", numericAmount = true,
        ),
        alipayXlsxRow(
            17, "2025-05-19 09:45:00", "餐饮美食", "某外卖平台", "waimai@alipay.com", "退款-早餐套餐",
            "不计收支", "35.50", "余额宝", "退款成功", "202505192200140003", "M202505190002", "/",
        ),
        alipayXlsxRow(
            18, "2025-05-20 10:15:00", "退款", "某服饰旗舰店", "shop@alipay.com", "售后退款-T恤",
            "收入", "80", "账户余额", "退款成功", "202505202200140004", "M202505200004", "/", numericAmount = true,
        ),
        alipayXlsxRow(
            19, "2025-05-20 11:00:00", "日用百货", "某电商商户", "mall@alipay.com", "未支付商品",
            "不计收支", "49.90", "花呗", "交易关闭", "202505202200140005", "M202505200005", "/",
        ),
        alipayXlsxRow(
            20, "2025-05-20 12:00:00", "数码电器", "某数码店", "digital@alipay.com", "待支付耳机",
            "支出", "199.00", "花呗", "等待付款", "202505202200140006", "M202505200006", "/",
        ),
        alipayXlsxRow(
            21, "2025-05-21 18:00:00", "转账红包", "某科技公司", "hr@company.com", "五月奖金",
            "收入", "6000", "账户余额", "交易成功", "202505212200140007", "/", "奖金", numericAmount = true,
        ),
        alipayXlsxRow(
            22, "2025-05-22 06:00:00", "投资理财", "余额宝", "yeb@alipay.com", "余额宝-2025.05.21-收益发放",
            "收入", "1.25", "余额宝", "交易成功", "202505222200140008", "/", "/", numericAmount = true,
        ),
        alipayXlsxRow(
            23, "2025-05-23 09:00:00", "信用借还", "花呗", "huabei@alipay.com", "花呗主动还款",
            "不计收支", "1500.00", "招商银行储蓄卡(5678)", "交易成功", "202505232200140009", "/", "/",
        ),
        alipayXlsxRow(
            24, "2025-05-24 10:00:00", "信用借还", "花呗", "huabei@alipay.com", "花呗主动还款",
            "不计收支", "1000.00", "招商银行储蓄卡(5678)", "还款失败", "202505242200140010", "/", "/",
        ),
        alipayXlsxRow(
            25, "2025-05-25 14:00:00", "投资理财", "余额宝", "yeb@alipay.com", "余额宝-单次转入",
            "不计收支", "2000", "工商银行储蓄卡(9012)", "交易成功", "202505252200140011", "/", "/", numericAmount = true,
        ),
        alipayXlsxRow(
            26, "2025-05-26 16:00:00", "转账红包", "提现-工商银行(9012)", "/", "提现",
            "不计收支", "1000.00", "账户余额", "交易成功", "202505262200140012", "/", "/",
        ),
        // Row 27: scientific notation 1E-2 for 0.01 and sparse missing remark L
        XlsxTestWorkbookBuilder.TestRow(
            rowNumber = 27,
            cellsByColumn = linkedMapOf(
                "A" to XlsxTestWorkbookBuilder.TestCell.Shared("2025-05-27 08:30:00"),
                "B" to XlsxTestWorkbookBuilder.TestCell.Shared("交通出行"),
                "C" to XlsxTestWorkbookBuilder.TestCell.Shared("地铁出行"),
                "D" to XlsxTestWorkbookBuilder.TestCell.Shared("metro@alipay.com"),
                "E" to XlsxTestWorkbookBuilder.TestCell.Shared("乘车优惠"),
                "F" to XlsxTestWorkbookBuilder.TestCell.Shared("支出"),
                "G" to XlsxTestWorkbookBuilder.TestCell.Numeric("1E-2"),
                "H" to XlsxTestWorkbookBuilder.TestCell.Shared("建设银行信用卡(3456)"),
                "I" to XlsxTestWorkbookBuilder.TestCell.Shared("交易成功"),
                "J" to XlsxTestWorkbookBuilder.TestCell.Shared("202505272200140013"),
                "K" to XlsxTestWorkbookBuilder.TestCell.Shared("M202505270013"),
            ),
        ),
    )

    @Suppress("LongParameterList")
    private fun alipayXlsxRow(
        rowNumber: Int,
        time: String,
        category: String,
        counterparty: String,
        counterpartyAccount: String,
        product: String,
        direction: String,
        amount: String,
        paymentMethod: String,
        status: String,
        transactionNo: String,
        merchantOrderNo: String,
        remark: String,
        numericAmount: Boolean = false,
    ): XlsxTestWorkbookBuilder.TestRow = XlsxTestWorkbookBuilder.TestRow(
        rowNumber = rowNumber,
        cellsByColumn = linkedMapOf(
            "A" to XlsxTestWorkbookBuilder.TestCell.Shared(time),
            "B" to XlsxTestWorkbookBuilder.TestCell.Shared(category),
            "C" to XlsxTestWorkbookBuilder.TestCell.Shared(counterparty),
            "D" to XlsxTestWorkbookBuilder.TestCell.Shared(counterpartyAccount),
            "E" to XlsxTestWorkbookBuilder.TestCell.Shared(product),
            "F" to XlsxTestWorkbookBuilder.TestCell.Shared(direction),
            "G" to if (numericAmount) {
                XlsxTestWorkbookBuilder.TestCell.Numeric(amount)
            } else {
                XlsxTestWorkbookBuilder.TestCell.Shared(amount)
            },
            "H" to XlsxTestWorkbookBuilder.TestCell.Shared(paymentMethod),
            "I" to XlsxTestWorkbookBuilder.TestCell.Shared(status),
            "J" to XlsxTestWorkbookBuilder.TestCell.Shared(transactionNo),
            "K" to XlsxTestWorkbookBuilder.TestCell.Shared(merchantOrderNo),
            "L" to XlsxTestWorkbookBuilder.TestCell.Shared(remark),
        ),
    )
}
