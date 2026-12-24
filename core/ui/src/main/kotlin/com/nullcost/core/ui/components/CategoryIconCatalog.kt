package com.nullcost.core.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Redeem
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Metadata for an icon selectable by users for custom categories.
 */
@Immutable
data class CategoryIconOption(
    val key: String,
    val label: String,
    val icon: ImageVector,
)

/**
 * Registry mapping persisted `Category.iconKey` strings to Compose [ImageVector] icons.
 */
object CategoryIconCatalog {
    const val DEFAULT_ICON_KEY: String = "other"

    val allOptions: List<CategoryIconOption> = listOf(
        CategoryIconOption(key = "food", label = "餐饮", icon = Icons.Outlined.Restaurant),
        CategoryIconOption(key = "groceries", label = "买菜", icon = Icons.Outlined.ShoppingCart),
        CategoryIconOption(key = "coffee", label = "饮品", icon = Icons.Outlined.LocalCafe),
        CategoryIconOption(key = "transport", label = "交通", icon = Icons.Outlined.DirectionsBus),
        CategoryIconOption(key = "shopping", label = "购物", icon = Icons.Outlined.ShoppingBag),
        CategoryIconOption(key = "housing", label = "住房", icon = Icons.Outlined.Home),
        CategoryIconOption(key = "utilities", label = "水电通讯", icon = Icons.Outlined.Bolt),
        CategoryIconOption(key = "entertainment", label = "娱乐", icon = Icons.Outlined.Movie),
        CategoryIconOption(key = "medical", label = "医疗", icon = Icons.Outlined.MedicalServices),
        CategoryIconOption(key = "education", label = "学习", icon = Icons.Outlined.School),
        CategoryIconOption(key = "fitness", label = "运动", icon = Icons.Outlined.FitnessCenter),
        CategoryIconOption(key = "travel", label = "旅行", icon = Icons.Outlined.Flight),
        CategoryIconOption(key = "pet", label = "宠物", icon = Icons.Outlined.Pets),
        CategoryIconOption(key = "gift", label = "人情礼物", icon = Icons.Outlined.CardGiftcard),
        CategoryIconOption(key = "family", label = "家庭亲子", icon = Icons.Outlined.FamilyRestroom),
        CategoryIconOption(key = "digital", label = "数码", icon = Icons.Outlined.Devices),
        CategoryIconOption(key = "beauty", label = "个护美容", icon = Icons.Outlined.Spa),
        CategoryIconOption(key = "salary", label = "工资", icon = Icons.Outlined.Payments),
        CategoryIconOption(key = "bonus", label = "奖金", icon = Icons.Outlined.EmojiEvents),
        CategoryIconOption(key = "freelance", label = "兼职副业", icon = Icons.Outlined.WorkOutline),
        CategoryIconOption(key = "investment", label = "理财收益", icon = Icons.Outlined.TrendingUp),
        CategoryIconOption(key = "red_packet", label = "红包", icon = Icons.Outlined.Redeem),
        CategoryIconOption(key = "refund", label = "退款", icon = Icons.Outlined.Replay),
        CategoryIconOption(key = "reimbursement", label = "报销", icon = Icons.Outlined.ReceiptLong),
        CategoryIconOption(key = DEFAULT_ICON_KEY, label = "其他", icon = Icons.Outlined.Category),
    )

    private val optionByKey: Map<String, CategoryIconOption> = allOptions.associateBy { it.key }

    fun resolve(iconKey: String): ImageVector =
        optionByKey[iconKey.trim().lowercase()]?.icon ?: Icons.Outlined.Category

    fun containsKey(iconKey: String): Boolean =
        optionByKey.containsKey(iconKey.trim().lowercase())
}
