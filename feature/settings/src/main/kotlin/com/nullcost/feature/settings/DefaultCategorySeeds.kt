package com.nullcost.feature.settings

import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Tag

/**
 * Harmonious ARGB swatch palette shared by custom category and tag editors.
 */
object CategoryColorPalette {
    val colors: List<Long> = listOf(
        0xFFE06D53L,
        0xFFD9534FL,
        0xFFE57399L,
        0xFF9C72D8L,
        0xFF7986CBL,
        0xFF4A8FE7L,
        0xFF3F7CACL,
        0xFF2E9AA6L,
        0xFF1F8A70L,
        0xFF4CAF7DL,
        0xFF43A047L,
        0xFF8D9F4FL,
        0xFFE6A23CL,
        0xFFE58A4FL,
        0xFFA1785CL,
        0xFF607D8BL,
    )

    val defaultExpenseColorArgb: Long = colors[0]
    val defaultIncomeColorArgb: Long = colors[8]
    val defaultTagColorArgb: Long = Tag.DEFAULT_TAG_COLOR_ARGB
}

/**
 * Immutable definition for a built-in quick category seeded on first launch.
 */
data class CategorySeed(
    val name: String,
    val type: CategoryType,
    val iconKey: String,
    val colorArgb: Long,
    val sortOrder: Int,
)

/**
 * Built-in expense and income quick category seeds initialized once on an empty database.
 */
object DefaultCategorySeeds {
    val expenseSeeds: List<CategorySeed> = listOf(
        CategorySeed(
            name = "餐饮",
            type = CategoryType.EXPENSE,
            iconKey = "food",
            colorArgb = 0xFFE06D53L,
            sortOrder = 0,
        ),
        CategorySeed(
            name = "买菜",
            type = CategoryType.EXPENSE,
            iconKey = "groceries",
            colorArgb = 0xFF4CAF7DL,
            sortOrder = 1,
        ),
        CategorySeed(
            name = "饮品",
            type = CategoryType.EXPENSE,
            iconKey = "coffee",
            colorArgb = 0xFFA1785CL,
            sortOrder = 2,
        ),
        CategorySeed(
            name = "交通",
            type = CategoryType.EXPENSE,
            iconKey = "transport",
            colorArgb = 0xFF4A8FE7L,
            sortOrder = 3,
        ),
        CategorySeed(
            name = "购物",
            type = CategoryType.EXPENSE,
            iconKey = "shopping",
            colorArgb = 0xFFE57399L,
            sortOrder = 4,
        ),
        CategorySeed(
            name = "住房",
            type = CategoryType.EXPENSE,
            iconKey = "housing",
            colorArgb = 0xFF7986CBL,
            sortOrder = 5,
        ),
        CategorySeed(
            name = "水电通讯",
            type = CategoryType.EXPENSE,
            iconKey = "utilities",
            colorArgb = 0xFFE6A23CL,
            sortOrder = 6,
        ),
        CategorySeed(
            name = "娱乐",
            type = CategoryType.EXPENSE,
            iconKey = "entertainment",
            colorArgb = 0xFF9C72D8L,
            sortOrder = 7,
        ),
        CategorySeed(
            name = "医疗",
            type = CategoryType.EXPENSE,
            iconKey = "medical",
            colorArgb = 0xFFD9534FL,
            sortOrder = 8,
        ),
        CategorySeed(
            name = "学习",
            type = CategoryType.EXPENSE,
            iconKey = "education",
            colorArgb = 0xFF2E9AA6L,
            sortOrder = 9,
        ),
        CategorySeed(
            name = "人情礼物",
            type = CategoryType.EXPENSE,
            iconKey = "gift",
            colorArgb = 0xFFE58A4FL,
            sortOrder = 10,
        ),
        CategorySeed(
            name = "其他支出",
            type = CategoryType.EXPENSE,
            iconKey = "other",
            colorArgb = 0xFF607D8BL,
            sortOrder = 11,
        ),
    )

    val incomeSeeds: List<CategorySeed> = listOf(
        CategorySeed(
            name = "工资",
            type = CategoryType.INCOME,
            iconKey = "salary",
            colorArgb = 0xFF1F8A70L,
            sortOrder = 0,
        ),
        CategorySeed(
            name = "奖金",
            type = CategoryType.INCOME,
            iconKey = "bonus",
            colorArgb = 0xFFE6A23CL,
            sortOrder = 1,
        ),
        CategorySeed(
            name = "兼职副业",
            type = CategoryType.INCOME,
            iconKey = "freelance",
            colorArgb = 0xFF3F7CACL,
            sortOrder = 2,
        ),
        CategorySeed(
            name = "理财收益",
            type = CategoryType.INCOME,
            iconKey = "investment",
            colorArgb = 0xFF43A047L,
            sortOrder = 3,
        ),
        CategorySeed(
            name = "红包",
            type = CategoryType.INCOME,
            iconKey = "red_packet",
            colorArgb = 0xFFD9534FL,
            sortOrder = 4,
        ),
        CategorySeed(
            name = "其他收入",
            type = CategoryType.INCOME,
            iconKey = "other",
            colorArgb = 0xFF607D8BL,
            sortOrder = 5,
        ),
    )

    val allSeeds: List<CategorySeed> = expenseSeeds + incomeSeeds

    fun buildInitialEntities(nowEpochMillis: Long): List<CategoryEntity> =
        allSeeds.map { seed ->
            CategoryEntity(
                name = seed.name,
                type = seed.type,
                iconKey = seed.iconKey,
                colorArgb = seed.colorArgb,
                sortOrder = seed.sortOrder,
                isBuiltIn = true,
                archived = false,
                createdAtEpochMillis = nowEpochMillis,
            )
        }
}
