package io.github.blindguesssenior.tasas.data.repository

import java.util.Locale

object TagSorting {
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
            TagSortOrder.SELECTION_FREQ_DESC -> tags.sortedWith(
                compareByDescending<TagItem> { it.selectionCount }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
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
        val red = (argb ushr 16) and 0xFF
        val green = (argb ushr 8) and 0xFF
        val blue = argb and 0xFF
        val max = maxOf(red, green, blue)
        val delta = (max - minOf(red, green, blue)).toFloat()
        if (delta == 0f) return 0f

        val hue = 60f * when (max) {
            red -> (green - blue) / delta
            green -> 2f + (blue - red) / delta
            else -> 4f + (red - green) / delta
        }
        return if (hue < 0f) hue + 360f else hue
    }
}
