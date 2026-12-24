package com.nullcost.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Category

/**
 * Convenience overload rendering a circular tinted badge for a domain [Category].
 */
@Composable
fun CategoryIconBadge(
    category: Category,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    selected: Boolean = false,
) {
    CategoryIconBadge(
        iconKey = category.iconKey,
        colorArgb = category.colorArgb,
        contentDescription = category.name,
        modifier = modifier,
        size = size,
        iconSize = iconSize,
        selected = selected,
        archived = category.archived,
    )
}

/**
 * Reusable circular category icon badge supporting selected and archived visual states.
 */
@Composable
fun CategoryIconBadge(
    iconKey: String,
    colorArgb: Long,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    selected: Boolean = false,
    archived: Boolean = false,
) {
    val accent = resolveCategoryColor(colorArgb)
    val containerColor = if (selected) accent else accent.copy(alpha = 0.14f)
    val iconTint = if (selected) contrastingOnAccent(accent) else accent
    val border = if (selected) BorderStroke(width = 1.5.dp, color = accent) else null
    val effectiveAlpha = if (archived) 0.45f else 1f

    Surface(
        modifier = modifier
            .size(size)
            .alpha(effectiveAlpha)
            .testTag(CATEGORY_ICON_BADGE_TAG)
            .semantics {
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
            },
        shape = CircleShape,
        color = containerColor,
        border = border,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = CategoryIconCatalog.resolve(iconKey),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

private fun resolveCategoryColor(colorArgb: Long): Color {
    val normalized = if ((colorArgb ushr 24) == 0L) {
        colorArgb or OPAQUE_ALPHA_MASK
    } else {
        colorArgb
    }
    return Color(normalized)
}

private fun contrastingOnAccent(accent: Color): Color =
    if (accent.luminance() > 0.55f) Color(0xFF151A1E) else Color.White

private const val OPAQUE_ALPHA_MASK: Long = 0xFF000000L

const val CATEGORY_ICON_BADGE_TAG: String = "nullcost_category_icon_badge"
