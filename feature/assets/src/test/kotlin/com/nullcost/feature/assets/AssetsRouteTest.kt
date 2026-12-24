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
    }
}
