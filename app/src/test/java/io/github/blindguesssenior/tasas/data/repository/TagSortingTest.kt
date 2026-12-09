package io.github.blindguesssenior.tasas.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagSortingTest {
    @Test
    fun sortsNamesIgnoringCase() {
        val tags = listOf(tag("zebra"), tag("beta"), tag("Alpha"))
        assertEquals(listOf("Alpha", "beta", "zebra"), sortedNames(tags, TagSortOrder.NAME_ASC))
    }

    @Test
    fun sortsGroupsByOrderThenDirectColorsByHueThenUncoloredTags() {
        val firstGroup = ColorGroupItem(id = 2, name = "Blue", colorArgb = blue, dynamicSlot = 0, sortOrder = 0)
        val secondGroup = ColorGroupItem(id = 1, name = "Red", colorArgb = red, dynamicSlot = 1, sortOrder = 1)
        val groups = listOf(firstGroup, secondGroup).associateBy { it.id }
        val tags = listOf(
            tag("aardvark"),
            tag("alpha blue", color = blue),
            tag("Z red", color = red),
            tag("B in first group", groupId = firstGroup.id),
            tag("A in second group", groupId = secondGroup.id),
            tag("c green", color = green),
            tag("a in first group", color = red, groupId = firstGroup.id),
            tag("b red", color = red),
            tag("Bob")
        )

        assertEquals(
            listOf(
                "a in first group", "B in first group", "A in second group",
                "b red", "Z red", "c green", "alpha blue", "aardvark", "Bob"
            ),
            sortedNames(tags, TagSortOrder.COLOR, groups)
        )
    }

    @Test
    fun sortsCreationAndUpdateTimesDescendingWithNameTieBreaks() {
        val tags = listOf(
            tag("zulu").copy(createdAt = 30, updatedAt = 10),
            tag("Beta").copy(createdAt = 10, updatedAt = 40),
            tag("alpha").copy(createdAt = 30, updatedAt = 40)
        )

        assertEquals(listOf("alpha", "zulu", "Beta"), sortedNames(tags, TagSortOrder.CREATED_DESC))
        assertEquals(listOf("alpha", "Beta", "zulu"), sortedNames(tags, TagSortOrder.UPDATED_DESC))
    }

    @Test
    fun usesKnownGroupBeforeDirectColorForBucketKeys() {
        val group = ColorGroupItem(id = 7, name = "Green", colorArgb = green, dynamicSlot = 0)
        val groups = mapOf(group.id to group)

        assertEquals("group:7", TagSorting.colorBucketKey(tag("Grouped", red, group.id), groups))
        assertEquals("argb:$red", TagSorting.colorBucketKey(tag("Direct", red), groups))
        assertEquals("argb:$red", TagSorting.colorBucketKey(tag("Unknown group", red, 99), groups))
        assertNull(TagSorting.colorBucketKey(tag("Uncolored"), groups))
        assertNull(TagSorting.colorBucketKey(tag("Unknown group without color", groupId = 99), groups))
    }

    private fun sortedNames(
        tags: List<TagItem>,
        order: TagSortOrder,
        groups: Map<Long, ColorGroupItem> = emptyMap()
    ) = TagSorting.sortTags(tags, order, groups).map { it.name }

    private var nextTagId = 1L

    private fun tag(name: String, color: Int = TagColorPalette.NO_COLOR, groupId: Long? = null) =
        TagItem(id = nextTagId++, name = name, colorArgb = color, colorGroupId = groupId)

    private companion object {
        val red = 0xFFFF0000.toInt()
        val green = 0xFF00FF00.toInt()
        val blue = 0xFF0000FF.toInt()
    }
}
