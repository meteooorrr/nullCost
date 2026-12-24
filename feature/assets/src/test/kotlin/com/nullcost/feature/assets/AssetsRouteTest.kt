package com.nullcost.feature.assets

import com.nullcost.core.model.AccountType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetsRouteTest {
    @Test
    fun routeKeyMatchesContract() {
        assertEquals("assets", ASSETS_ROUTE)
    }

    @Test
    fun catalogCoversEveryAccountTypeWithUniqueIconKeysAndPaletteColors() {
        assertEquals(AccountType.entries.size, AccountTypeCatalog.allSpecs.size)
        AccountType.entries.forEach { type ->
            val spec = AccountTypeCatalog.specFor(type)
            assertEquals(type, spec.type)
            assertEquals(type.defaultIsLiability, spec.isLiability)
            assertTrue(spec.label.isNotBlank())
            assertTrue(spec.iconKey.isNotBlank())
            assertTrue(
                "Default color for $type should be included in paletteColors",
                spec.defaultColorArgb in AccountTypeCatalog.paletteColors,
            )
        }
        assertEquals(6, AccountTypeCatalog.assetSpecs.size)
        assertEquals(3, AccountTypeCatalog.liabilitySpecs.size)
        assertEquals(
            AccountTypeCatalog.allSpecs.size,
            AccountTypeCatalog.allSpecs.map { it.iconKey }.toSet().size,
        )
    }

    @Test
    fun maskAssetsStatusMessageHidesCurrencyAmountsUnderPrivacyMode() {
        val raw = "已更新余额 ¥12,345.67（可用 -¥100.00）"
        assertEquals(raw, maskAssetsStatusMessageIfHidden(raw, hideAmounts = false))
        assertEquals("已更新余额 ****（可用 ****）", maskAssetsStatusMessageIfHidden(raw, hideAmounts = true))

        val calibratedPositive = "已校准「招商银行」余额（差额 +¥200.50）"
        val calibratedNegative = "已校准「招行信用卡」余额（差额 -¥1,200.00）"
        assertEquals(
            "已校准「招商银行」余额（差额 ****）",
            maskAssetsStatusMessageIfHidden(calibratedPositive, hideAmounts = true),
        )
        assertEquals(
            "已校准「招行信用卡」余额（差额 ****）",
            maskAssetsStatusMessageIfHidden(calibratedNegative, hideAmounts = true),
        )
        assertEquals(
            "差额 **** / **** / **** / **** / ****",
            maskAssetsStatusMessageIfHidden(
                "差额 ¥-100.00 / ¥+100.00 / -¥100.00 / +¥100.00 / ￥500",
                hideAmounts = true,
            ),
        )
        assertEquals(
            "已核销「张三」****（剩余 ****）",
            maskAssetsStatusMessageIfHidden(
                "已核销「张三」¥500.00（剩余 ¥1,000.00）",
                hideAmounts = true,
            ),
        )
    }
}
