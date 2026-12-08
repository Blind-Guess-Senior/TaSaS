package io.github.blindguesssenior.tasas.ui.theme

import android.graphics.Color as AndroidColor
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.TagColorPalette
import io.github.blindguesssenior.tasas.data.repository.TagItem
import io.github.blindguesssenior.tasas.data.repository.TagSortOrder
import java.util.Locale

/**
 * Resolves effective display colors for color groups and tags:
 * - The 5 built-in default color groups (`isBuiltin && dynamicSlot in 0..4`) switch to
 *   live Material 3 wallpaper colors when [wallpaperMode] is enabled, and use their
 *   configured standard colors otherwise.
 * - Custom user-created color groups always keep their custom [ColorGroupItem.colorArgb].
 * - Legacy/unassigned tags with a non-zero [TagItem.colorArgb] always keep their color.
 */
object TagColorResolver {
    const val WALLPAPER_SLOT_COUNT = 5

    fun wallpaperSlotColor(slot: Int, colorScheme: ColorScheme): Color {
        return when (slot.mod(WALLPAPER_SLOT_COUNT)) {
            0 -> colorScheme.primary
            1 -> colorScheme.tertiary
            2 -> colorScheme.error
            3 -> colorScheme.secondary
            else -> colorScheme.inversePrimary
        }
    }

    fun resolveGroupColor(
        group: ColorGroupItem,
        wallpaperMode: Boolean,
        colorScheme: ColorScheme
    ): Color {
        if (wallpaperMode && group.isBuiltin && group.dynamicSlot in 0 until WALLPAPER_SLOT_COUNT) {
            return wallpaperSlotColor(group.dynamicSlot, colorScheme)
        }
        return if (group.colorArgb != TagColorPalette.NO_COLOR) {
            Color(group.colorArgb)
        } else {
            wallpaperSlotColor(group.dynamicSlot.coerceAtLeast(0), colorScheme)
        }
    }

    /**
     * Returns the resolved [Color] for [tag], or `null` if the tag has no color.
     */
    fun resolveTagColor(
        tag: TagItem,
        colorGroupsById: Map<Long, ColorGroupItem>,
        wallpaperMode: Boolean,
        colorScheme: ColorScheme
    ): Color? {
        val group = tag.colorGroupId?.let { colorGroupsById[it] }
        if (group != null) {
            return resolveGroupColor(group, wallpaperMode, colorScheme)
        }
        return if (tag.colorArgb != TagColorPalette.NO_COLOR) Color(tag.colorArgb) else null
    }

    /**
     * Stable color key used for grouping/filtering tags by color or color group.
     * Returns `null` for uncolored tags.
     */
    fun colorBucketKey(
        tag: TagItem,
        colorGroupsById: Map<Long, ColorGroupItem>
    ): String? {
        val group = tag.colorGroupId?.let { colorGroupsById[it] }
        if (group != null) return "group:${group.id}"
        return if (tag.colorArgb != TagColorPalette.NO_COLOR) "argb:${tag.colorArgb}" else null
    }

    fun sortTags(
        tags: List<TagItem>,
        sortOrder: TagSortOrder,
        colorGroupsById: Map<Long, ColorGroupItem>
    ): List<TagItem> {
        return when (sortOrder) {
            TagSortOrder.NAME_ASC -> tags.sortedBy { it.name.lowercase(Locale.ROOT) }
            TagSortOrder.CREATED_DESC -> tags.sortedWith(
                compareByDescending<TagItem> { it.createdAt }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            TagSortOrder.UPDATED_DESC -> tags.sortedWith(
                compareByDescending<TagItem> { it.updatedAt }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            TagSortOrder.COLOR -> tags.sortedWith(
                compareBy<TagItem>(
                    { tag ->
                        val group = tag.colorGroupId?.let { colorGroupsById[it] }
                        when {
                            group != null -> 0
                            tag.colorArgb != TagColorPalette.NO_COLOR -> 1
                            else -> 2
                        }
                    },
                    { tag ->
                        val group = tag.colorGroupId?.let { colorGroupsById[it] }
                        group?.sortOrder ?: Int.MAX_VALUE
                    },
                    { tag ->
                        if (tag.colorGroupId == null && tag.colorArgb != TagColorPalette.NO_COLOR) {
                            hueOf(tag.colorArgb)
                        } else {
                            0f
                        }
                    },
                    { it.name.lowercase(Locale.ROOT) }
                )
            )
        }
    }

    fun hueOf(argb: Int): Float {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(argb, hsv)
        return hsv[0]
    }

    fun toHex(color: Color): String {
        val argb = color.toArgb()
        return String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
    }
}
