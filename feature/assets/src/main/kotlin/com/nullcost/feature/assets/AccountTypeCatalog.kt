package com.nullcost.feature.assets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.CreditScore
import androidx.compose.material.icons.outlined.LocalAtm
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import com.nullcost.core.model.AccountType

/**
 * Display metadata and visual defaults for each [AccountType].
 */
@Immutable
data class AccountTypeSpec(
    val type: AccountType,
    val label: String,
    val iconKey: String,
    val icon: ImageVector,
    val defaultColorArgb: Long,
    val placeholderName: String,
    val isLiability: Boolean = type.defaultIsLiability,
)

/**
 * Built-in catalog for all supported asset and liability account types and accent colors.
 */
object AccountTypeCatalog {
    val allSpecs: List<AccountTypeSpec> = listOf(
        AccountTypeSpec(
            type = AccountType.BANK_CARD,
            label = "银行卡",
            iconKey = "bank_card",
            icon = Icons.Outlined.AccountBalance,
            defaultColorArgb = 0xFF1E88E5L,
            placeholderName = "例如：招商银行储蓄卡",
        ),
        AccountTypeSpec(
            type = AccountType.ALIPAY,
            label = "支付宝",
            iconKey = "alipay",
            icon = Icons.Outlined.AccountBalanceWallet,
            defaultColorArgb = 0xFF0288D1L,
            placeholderName = "例如：支付宝余额宝",
        ),
        AccountTypeSpec(
            type = AccountType.WECHAT,
            label = "微信",
            iconKey = "wechat",
            icon = Icons.Outlined.Payments,
            defaultColorArgb = 0xFF07C160L,
            placeholderName = "例如：微信零钱",
        ),
        AccountTypeSpec(
            type = AccountType.CASH,
            label = "现金",
            iconKey = "cash",
            icon = Icons.Outlined.LocalAtm,
            defaultColorArgb = 0xFF2E7D32L,
            placeholderName = "例如：日常现金",
        ),
        AccountTypeSpec(
            type = AccountType.INVESTMENT,
            label = "理财",
            iconKey = "investment",
            icon = Icons.Outlined.Savings,
            defaultColorArgb = 0xFFF57C00L,
            placeholderName = "例如：定期理财账户",
        ),
        AccountTypeSpec(
            type = AccountType.OTHER_ASSET,
            label = "自定义资产",
            iconKey = "other_asset",
            icon = Icons.Outlined.Wallet,
            defaultColorArgb = 0xFF546E7AL,
            placeholderName = "例如：公积金/校园卡",
        ),
        AccountTypeSpec(
            type = AccountType.CREDIT_CARD,
            label = "信用卡",
            iconKey = "credit_card",
            icon = Icons.Outlined.CreditCard,
            defaultColorArgb = 0xFFD84315L,
            placeholderName = "例如：招行信用卡",
        ),
        AccountTypeSpec(
            type = AccountType.HUABEI,
            label = "花呗",
            iconKey = "huabei",
            icon = Icons.Outlined.CreditScore,
            defaultColorArgb = 0xFF7B1FA2L,
            placeholderName = "例如：蚂蚁花呗",
        ),
        AccountTypeSpec(
            type = AccountType.OTHER_LIABILITY,
            label = "自定义负债",
            iconKey = "other_liability",
            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
            defaultColorArgb = 0xFFC2185BL,
            placeholderName = "例如：白条/分期账户",
        ),
    )

    val assetSpecs: List<AccountTypeSpec> = allSpecs.filterNot { it.isLiability }

    val liabilitySpecs: List<AccountTypeSpec> = allSpecs.filter { it.isLiability }

    private val specByType: Map<AccountType, AccountTypeSpec> = allSpecs.associateBy { it.type }

    val paletteColors: List<Long> = listOf(
        0xFF1E88E5L,
        0xFF0288D1L,
        0xFF07C160L,
        0xFF2E7D32L,
        0xFFF57C00L,
        0xFF00897BL,
        0xFF546E7AL,
        0xFFD84315L,
        0xFF7B1FA2L,
        0xFFC2185BL,
        0xFF5C6BC0L,
        0xFF6D4C41L,
    )

    fun specFor(type: AccountType): AccountTypeSpec =
        specByType[type] ?: allSpecs.first()

    fun typesForPolarity(isLiability: Boolean): List<AccountTypeSpec> =
        if (isLiability) liabilitySpecs else assetSpecs
}
