package io.github.blindguesssenior.tasas.ui.theme

import android.graphics.Color as AndroidColor
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.blindguesssenior.tasas.data.repository.ColorGroupItem
import io.github.blindguesssenior.tasas.data.repository.TagColorPalette
import io.github.blindguesssenior.tasas.data.repository.TagDisplayMode
import io.github.blindguesssenior.tasas.data.repository.TagItem

/**
 * Resolves the effective display color for a tag or color group under either:
 * - Custom color mode (preset colors, custom HSV color picker, or custom-colored group)
 * - Wallpaper dynamic color mode (all colors drawn strictly from live Material 3 wallpaper slots)
 */
object TagColorResolver {
    const val WALLPAPER_SLOT_COUNT = 6

    fun wallpaperSlotColor(slot: Int, colorScheme: ColorScheme): Color {
        return when (slot.mod(WALLPAPER_SLOT_COUNT)) {
            0 -> colorScheme.primary
            1 -> colorScheme.tertiary
            2 -> colorScheme.secondary
            3 -> colorScheme.error
            4 -> colorScheme.inversePrimary
            else -> colorScheme.outline
        }
    }

    fun resolveGroupColor(
        group: ColorGroupItem,
        wallpaperMode: Boolean,
        colorScheme: ColorScheme
    ): Color {
        return if (wallpaperMode) {
            wallpaperSlotColor(group.dynamicSlot, colorScheme)
        } else if (group.colorArgb != TagColorPalette.NO_COLOR) {
            Color(group.colorArgb)
        } else {
            wallpaperSlotColor(group.dynamicSlot, colorScheme)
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
        if (wallpaperMode) {
            // In wallpaper mode, only tags belonging to a named ColorGroup are colored
            return group?.let { wallpaperSlotColor(it.dynamicSlot, colorScheme) }
        }
        if (group != null) {
            return resolveGroupColor(group, wallpaperMode = false, colorScheme = colorScheme)
        }
        return if (tag.colorArgb != TagColorPalette.NO_COLOR) Color(tag.colorArgb) else null
    }

    /**
     * Stable color key used for grouping/filtering tags by color or color group.
     * Returns `null` for uncolored tags.
     */
    fun colorBucketKey(
        tag: TagItem,
        colorGroupsById: Map<Long, ColorGroupItem>,
        wallpaperMode: Boolean
    ): String? {
        val group = tag.colorGroupId?.let { colorGroupsById[it] }
        if (wallpaperMode) {
            return group?.let { "group:${it.id}" }
        }
        if (group != null) return "group:${group.id}"
        return if (tag.colorArgb != TagColorPalette.NO_COLOR) "argb:${tag.colorArgb}" else null
    }

    fun sortTags(
        tags: List<TagItem>,
        mode: TagDisplayMode,
        colorGroupsById: Map<Long, ColorGroupItem>,
        wallpaperMode: Boolean
    ): List<TagItem> {
        if (mode == TagDisplayMode.NAME) {
            return tags.sortedBy { it.name.lowercase() }
        }
        return tags.sortedWith(
            compareBy<TagItem>(
                { tag ->
                    val group = tag.colorGroupId?.let { colorGroupsById[it] }
                    when {
                        group != null -> 0
                        !wallpaperMode && tag.colorArgb != TagColorPalette.NO_COLOR -> 1
                        else -> 2
                    }
                },
                { tag ->
                    val group = tag.colorGroupId?.let { colorGroupsById[it] }
                    group?.sortOrder ?: Int.MAX_VALUE
                },
                { tag ->
                    if (!wallpaperMode && tag.colorGroupId == null && tag.colorArgb != TagColorPalette.NO_COLOR) {
                        hueOf(tag.colorArgb)
                    } else {
                        0f
                    }
                },
                { it.name.lowercase() }
            )
        )
    }

    fun hueOf(argb: Int): Float {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(argb, hsv)
        return hsv[0]
    }

    fun toHex(color: Color): String {
        val argb = color.toArgb()
        return String.format("#%06X", argb and 0xFFFFFF)
    }
}
