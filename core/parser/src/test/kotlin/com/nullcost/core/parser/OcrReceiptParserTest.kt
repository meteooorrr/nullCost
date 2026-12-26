package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrReceiptParserTest {
    private val parser = OcrReceiptParser()
    private val referenceDate = LocalDate.of(2026, 5, 18)

    @Test
    fun parsesWeChatPaymentSuccessScreen() {
        val ocr = """
            09:41
            5G 88%
            微信支付
            支付成功
            瑞幸咖啡
            ¥18.50
            支付方式 微信零钱
            完成
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.WECHAT_PAY, result.platform)
        assertEquals(OcrReceiptPageType.PAYMENT_SUCCESS, result.pageType)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(Money.ofCents(1_850L), result.amount)
        assertEquals("瑞幸咖啡", result.merchant)
        assertEquals("微信零钱", result.paymentMethod)
        assertEquals(AccountType.WECHAT, result.accountTypeHint)
        assertEquals(referenceDate, result.localDate)
        assertFalse(result.excludeFromStats)
    }

    @Test
    fun parsesWeChatPaymentSuccessWithSplitCurrencySymbolLine() {
        val ocr = """
            支付成功
            霸王茶姬(万象城店)
            ￥
            22.00
            零钱
            完成
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPageType.PAYMENT_SUCCESS, result.pageType)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(Money.ofCents(2_200L), result.amount)
        assertEquals("霸王茶姬(万象城店)", result.merchant)
        assertEquals("零钱", result.paymentMethod)
        assertEquals(AccountType.WECHAT, result.accountTypeHint)
    }

    @Test
    fun parsesWeChatBillDetailSameLineKeyValuesAndCreditCard() {
        val ocr = """
            星巴克咖啡
            -38.00
            当前状态  支付成功
            支付时间  2026-05-12 09:15:30
            商品      美式咖啡
            商户全称  上海星巴克咖啡经营有限公司
            收单机构  财付通支付科技有限公司
            支付方式  招商银行信用卡(1234)
            交易单号  4200002156202605121234567890
            商户单号  202605120001
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.WECHAT_PAY, result.platform)
        assertEquals(OcrReceiptPageType.BILL_DETAIL, result.pageType)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(Money.ofCents(3_800L), result.amount)
        assertEquals("星巴克咖啡", result.merchant)
        assertEquals("美式咖啡", result.productDescription)
        assertEquals(LocalDateTime.of(2026, 5, 12, 9, 15, 30), result.occurredAt)
        assertEquals(LocalDate.of(2026, 5, 12), result.localDate)
        assertEquals("招商银行信用卡(1234)", result.paymentMethod)
        assertEquals(AccountType.CREDIT_CARD, result.accountTypeHint)
    }

    @Test
    fun parsesWeChatBillDetailWithTwoLineSplitLabelsAndValues() {
        val ocr = """
            账单详情
            山姆会员商店
            -268.40
            当前状态
            支付成功
            支付时间
            2026-05-14 19:42:08
            商品
            生鲜食品采购
            支付方式
            零钱通
            交易单号
            420000999888777666555
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.WECHAT_PAY, result.platform)
        assertEquals(OcrReceiptPageType.BILL_DETAIL, result.pageType)
        assertEquals(Money.ofCents(26_840L), result.amount)
        assertEquals("山姆会员商店", result.merchant)
        assertEquals("生鲜食品采购", result.productDescription)
        assertEquals(LocalDateTime.of(2026, 5, 14, 19, 42, 8), result.occurredAt)
        assertEquals("零钱通", result.paymentMethod)
        assertEquals(AccountType.WECHAT, result.accountTypeHint)
    }

    @Test
    fun parsesCommaGroupedLargeAmountAndIgnoresOrderAndCardDigits() {
        val ocr = """
            微信支付
            Apple Store零售店
            -￥ 1,280.50
            当前状态 支付成功
            支付时间 2026-05-10 15:20:00
            支付方式 建设银行储蓄卡(8899)
            交易单号 42000012345678901234567890
            商户单号 998877665544332211
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(Money.ofCents(128_050L), result.amount)
        assertEquals("Apple Store零售店", result.merchant)
        assertEquals("建设银行储蓄卡(8899)", result.paymentMethod)
        assertEquals(AccountType.BANK_CARD, result.accountTypeHint)
    }

    @Test
    fun ignoresDiscountCouponOriginalPriceAndBalanceLinesWhenPaidAmountExists() {
        val ocr = """
            微信支付
            美团外卖
            原价 ¥43.00
            优惠金额 -¥5.00
            立减优惠 ¥2.00
            实付金额 ¥36.00
            当前状态 支付成功
            支付时间 2026-05-15 12:18:22
            支付方式 零钱
            账户余额 ¥1,234.56
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(Money.ofCents(3_600L), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals("美团外卖", result.merchant)
        assertEquals(AccountType.WECHAT, result.accountTypeHint)
    }

    @Test
    fun parsesWeChatFullRefundBillDetail() {
        val ocr = """
            美团外卖
            +38.50
            当前状态 已全额退款
            退款时间 2026-05-13 13:05:11
            商品 午餐订单退款
            退回至 招商银行信用卡(1234)
            交易单号 42000099990000111122
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.WECHAT_PAY, result.platform)
        assertEquals(TransactionType.REFUND, result.transactionType)
        assertEquals(Money.ofCents(3_850L), result.amount)
        assertEquals("美团外卖", result.merchant)
        assertEquals(LocalDateTime.of(2026, 5, 13, 13, 5, 11), result.occurredAt)
        assertEquals(AccountType.CREDIT_CARD, result.accountTypeHint)
    }

    @Test
    fun parsesWeChatIncomeTransferReceived() {
        val ocr = """
            微信支付
            收款成功
            张三
            +200.00
            当前状态 已存入零钱
            收款时间 2026-05-16 20:10:05
            收款方式 零钱
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.WECHAT_PAY, result.platform)
        assertEquals(TransactionType.INCOME, result.transactionType)
        assertEquals(Money.ofCents(20_000L), result.amount)
        assertEquals("张三", result.merchant)
        assertEquals(AccountType.WECHAT, result.accountTypeHint)
    }

    @Test
    fun parsesAlipayPaymentSuccessWithHuabei() {
        val ocr = """
            支付宝
            付款成功
            盒马鲜生
            ¥126.80
            付款方式 花呗
            完成
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.ALIPAY, result.platform)
        assertEquals(OcrReceiptPageType.PAYMENT_SUCCESS, result.pageType)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(Money.ofCents(12_680L), result.amount)
        assertEquals("盒马鲜生", result.merchant)
        assertEquals("花呗", result.paymentMethod)
        assertEquals(AccountType.HUABEI, result.accountTypeHint)
    }

    @Test
    fun parsesAlipayBillDetailWithSlashTimestampAndHuabei() {
        val ocr = """
            账单详情
            盒马鲜生
            -89.90
            交易成功
            付款方式  花呗
            商品说明  盒马生鲜配送订单
            账单分类  餐饮美食
            创建时间  2026/05/12 18:22
            订单号    2026051222001488990011223344
            商家订单号 887766554433
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.ALIPAY, result.platform)
        assertEquals(OcrReceiptPageType.BILL_DETAIL, result.pageType)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(Money.ofCents(8_990L), result.amount)
        assertEquals("盒马鲜生", result.merchant)
        assertEquals("盒马生鲜配送订单", result.productDescription)
        assertEquals(LocalDateTime.of(2026, 5, 12, 18, 22, 0), result.occurredAt)
        assertEquals(AccountType.HUABEI, result.accountTypeHint)
    }

    @Test
    fun parsesAlipayBillDetailWithYuebao() {
        val ocr = """
            支付宝
            账单详情
            滴滴出行
            -27.60
            交易成功
            付款方式 余额宝
            商品说明 快车行程费用
            创建时间 2026-05-11 08:45:12
            订单号 2026051122001412345678
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.ALIPAY, result.platform)
        assertEquals(Money.ofCents(2_760L), result.amount)
        assertEquals("滴滴出行", result.merchant)
        assertEquals("余额宝", result.paymentMethod)
        assertEquals(AccountType.ALIPAY, result.accountTypeHint)
    }

    @Test
    fun parsesAlipayBillDetailWithAccountBalanceMethod() {
        val ocr = """
            支付宝
            账单详情
            全家便利店
            -14.50
            交易成功
            付款方式 账户余额
            商品说明 早餐饭团牛奶
            创建时间 2026-05-17 08:03:45
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.ALIPAY, result.platform)
        assertEquals(Money.ofCents(1_450L), result.amount)
        assertEquals("全家便利店", result.merchant)
        assertEquals("账户余额", result.paymentMethod)
        assertEquals(AccountType.ALIPAY, result.accountTypeHint)
    }

    @Test
    fun parsesAlipayRefundBillDetail() {
        val ocr = """
            账单详情
            淘宝天猫商家
            +159.00
            退款成功
            商品说明 退货退款-运动鞋
            退款去向 花呗
            创建时间 2026-05-14 11:30:00
            订单号 2026051422001400998877
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.ALIPAY, result.platform)
        assertEquals(TransactionType.REFUND, result.transactionType)
        assertEquals(Money.ofCents(15_900L), result.amount)
        assertEquals("淘宝天猫商家", result.merchant)
        assertEquals(AccountType.HUABEI, result.accountTypeHint)
    }

    @Test
    fun parsesAlipayIncomeReceipt() {
        val ocr = """
            支付宝
            收款成功
            +520.00
            交易对方 李四
            收款方式 余额
            创建时间 2026-05-17 21:00:00
            订单号 2026051722001499887766
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.ALIPAY, result.platform)
        assertEquals(TransactionType.INCOME, result.transactionType)
        assertEquals(Money.ofCents(52_000L), result.amount)
        assertEquals("李四", result.merchant)
        assertEquals(AccountType.ALIPAY, result.accountTypeHint)
    }

    @Test
    fun parsesMonthDayTimeWithReferenceYearFallback() {
        val ocr = """
            微信支付
            肯德基
            -42.50
            当前状态 支付成功
            支付时间 04-28 12:35
            支付方式 微信零钱
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(LocalDateTime.of(2026, 4, 28, 12, 35, 0), result.occurredAt)
        assertEquals(LocalDate.of(2026, 4, 28), result.localDate)
        assertEquals(Money.ofCents(4_250L), result.amount)
    }

    @Test
    fun handlesOcrSpacingNoiseAndFullWidthMinusSign() {
        val ocr = """
            微信支付
            支付成功
            麦当劳餐厅
            －￥ 35. 50
            支付时间 2026-05-18 11:45
            支付方式 工商银行储蓄卡(0021)
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(Money.ofCents(3_550L), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals("麦当劳餐厅", result.merchant)
        assertEquals(AccountType.BANK_CARD, result.accountTypeHint)
    }

    @Test
    fun flagsCreditCardRepaymentAndCashWithdrawalAsExcludeFromStats() {
        val creditCardRepayOcr = """
            微信支付
            信用卡还款
            -3,200.00
            当前状态 支付成功
            支付时间 2026-05-15 10:00:00
            支付方式 零钱
        """.trimIndent()

        val repayResult = requireNotNull(parser.parse(creditCardRepayOcr, referenceDate))
        assertEquals(Money.ofCents(320_000L), repayResult.amount)
        assertTrue(repayResult.excludeFromStats)
        assertNotNull(repayResult.excludeFromStatsReason)

        val withdrawalOcr = """
            微信支付
            零钱提现
            -500.00
            当前状态 已到账
            支付时间 2026-05-16 09:30:00
            支付方式 零钱
        """.trimIndent()

        val withdrawResult = requireNotNull(parser.parse(withdrawalOcr, referenceDate))
        assertEquals(Money.ofCents(50_000L), withdrawResult.amount)
        assertTrue(withdrawResult.excludeFromStats)
    }

    @Test
    fun doesNotMistakePayeeLabelForIncomeOnExpenseBill() {
        val ocr = """
            微信支付
            账单详情
            ¥56.00
            当前状态 支付成功
            收款方 盒马鲜生门店
            支付时间 2026-05-18 18:10:00
            支付方式 零钱
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals("盒马鲜生门店", result.merchant)
        assertEquals(Money.ofCents(5_600L), result.amount)
    }

    @Test
    fun bridgesIntoParsedChatTransactionAndAppliesUserCorrectionRules() {
        val ocr = """
            支付宝
            账单详情
            瑞幸咖啡
            -19.90
            交易成功
            付款方式 花呗
            商品说明 生椰拿铁
            创建时间 2026-05-18 09:20:00
        """.trimIndent()

        val categories = listOf(
            Category(id = 1L, name = "饮品", type = CategoryType.EXPENSE, iconKey = "drink", colorArgb = 0xFFFFB74DL),
            Category(id = 2L, name = "办公", type = CategoryType.EXPENSE, iconKey = "work", colorArgb = 0xFF42A5F5L),
        )
        val userRule = CorrectionRule(
            id = 10L,
            pattern = "瑞幸咖啡",
            matchType = CorrectionMatchType.MERCHANT,
            targetCategoryId = 2L,
            targetTransactionType = TransactionType.EXPENSE,
            isUserDefined = true,
            hitCount = 3,
            updatedAtEpochMillis = 1_700_000_000_000L,
        )

        val corrected = requireNotNull(
            parser.parseWithCorrections(
                rawText = ocr,
                referenceDate = referenceDate,
                rules = listOf(userRule),
                availableCategories = categories,
            ),
        )
        assertEquals(Money.ofCents(1_990L), corrected.receipt.amount)
        assertEquals(2L, corrected.correctedTransaction.resolvedCategoryId)
        assertEquals("办公", corrected.correctedTransaction.resolvedCategoryName)
        assertTrue(corrected.correctedTransaction.isUserCorrected)
        assertEquals("瑞幸咖啡", corrected.correctedTransaction.transaction.merchantHint)
        assertEquals("瑞幸咖啡 · 生椰拿铁", corrected.correctedTransaction.transaction.note)
        assertEquals(AccountType.HUABEI, corrected.correctedTransaction.transaction.accountTypeHint)
    }

    @Test
    fun fallsBackToFullMerchantNameWhenHeroHeaderIsAbsent() {
        val ocr = """
            账单详情
            -45.00
            当前状态 支付成功
            支付时间 2026-05-18 14:12:00
            商户全称 深圳市腾讯计算机系统有限公司
            支付方式 微信零钱
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals("深圳市腾讯计算机系统有限公司", result.merchant)
        assertEquals(Money.ofCents(4_500L), result.amount)
    }

    @Test
    fun rejectsBlankAndNonReceiptOcrText() {
        assertNull(parser.parse("", referenceDate))
        assertNull(parser.parse("   \n\t  ", referenceDate))
        assertNull(
            parser.parse(
                """
                今天天气不错
                最高温度 26度
                下午 3 点在 302 会议室开会
                联系电话 13800138000
                """.trimIndent(),
                referenceDate,
            ),
        )
        assertNull(
            parser.parse(
                """
                微信支付
                账单详情
                当前状态 支付成功
                交易单号 420000123456789012345678
                """.trimIndent(),
                referenceDate,
            ),
        )
    }

    @Test
    fun ignoresStatusBarClockAndBatteryPercentageNoise() {
        val ocr = """
            20:53
            中国移动
            5G
            92%
            微信支付
            支付成功
            喜茶
            ¥29.00
            完成
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(Money.ofCents(2_900L), result.amount)
        assertEquals("喜茶", result.merchant)
        assertEquals(OcrReceiptPlatform.WECHAT_PAY, result.platform)
    }

    @Test
    fun twoLineNoiseDiscountDoesNotBeatLabeledPaidAmount() {
        val ocr = """
            微信支付
            美团外卖
            优惠金额
            -¥5.00
            实付金额
            ¥36.00
            当前状态 支付成功
            支付方式 零钱
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(Money.ofCents(3_600L), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals("美团外卖", result.merchant)
    }

    @Test
    fun heroAmountBeatsTrailingTwoLineDiscountNoise() {
        val ocr = """
            微信支付
            支付成功
            星巴克咖啡
            ¥36.00
            优惠金额
            -¥5.00
            支付方式 零钱
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(Money.ofCents(3_600L), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals("星巴克咖啡", result.merchant)
    }

    @Test
    fun merchantStartingWithLaiZiClassifiesAsExpenseOnPaymentSuccess() {
        val ocr = """
            微信支付
            支付成功
            来自星星的炸鸡
            ¥38.00
            支付方式 零钱
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(Money.ofCents(3_800L), result.amount)
        assertEquals("来自星星的炸鸡", result.merchant)
        assertFalse(result.excludeFromStats)
    }

    @Test
    fun yuebaoYieldClassifiesAsCountedIncome() {
        val ocr = """
            支付宝
            账单详情
            余额宝收益
            +1.25
            交易成功
            创建时间 2026-05-18 07:00:00
            收款方式 余额宝
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals(OcrReceiptPlatform.ALIPAY, result.platform)
        assertEquals(TransactionType.INCOME, result.transactionType)
        assertEquals(Money.ofCents(125L), result.amount)
        assertFalse(result.excludeFromStats)
    }

    @Test
    fun monthDayTimeRollsBackToPreviousYearAcrossDecJanBoundary() {
        val janReference = LocalDate.of(2026, 1, 3)
        val ocr = """
            微信支付
            肯德基
            -42.50
            当前状态 支付成功
            支付时间 12-30 22:15
            支付方式 微信零钱
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, janReference))
        assertEquals(LocalDateTime.of(2025, 12, 30, 22, 15, 0), result.occurredAt)
        assertEquals(LocalDate.of(2025, 12, 30), result.localDate)
    }

    @Test
    fun stripsMergedPaymentMethodLabelPrefixWhenOcrDropsWhitespace() {
        val ocr = """
            星巴克咖啡
            -38.50
            当前状态 支付成功
            支付时间 2026-12-26 09:15:30
            商品 拿铁咖啡
            支付方式招商银行信用卡(1234)
        """.trimIndent()

        val result = requireNotNull(parser.parse(ocr, referenceDate))
        assertEquals("招商银行信用卡(1234)", result.paymentMethod)
        assertEquals(AccountType.CREDIT_CARD, result.accountTypeHint)
    }
}
