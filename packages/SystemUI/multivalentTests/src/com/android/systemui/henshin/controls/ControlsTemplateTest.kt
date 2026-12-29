/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.controls

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ControlsTemplateTest {
    private val links = setOf("wifi", "bt")

    private fun tiles(count: Int) = listOf("wifi", "bt") + (0 until count).map { "t$it" }

    @Test
    fun everyTemplate_hasAllBlocksAndTiles_inTheirOrder() {
        for (template in ControlsTemplate.entries) for (count in 0..24) {
            val layout = template.layout(tiles(count), links)
            for (id in ControlsLayout.SPECIAL) assertNotNull("$template $id", layout[id])
            assertEquals("$template", (0 until count).map { "t$it" }, layout.tiles)
            assertNull(layout["wifi"])
            check("$template $count", layout)
        }
    }

    @Test
    fun templates_differ_andOnlyUseSizesOfTheEditor() {
        val layouts = ControlsTemplate.entries.map { it.layout(tiles(8), links) }
        assertEquals(4, layouts.map { it.blocks.toSet() }.toSet().size)
        for (layout in layouts) for (block in layout.blocks) {
            assertTrue("$block", block.size in ControlsLayout.sizesOf(block.id))
        }
    }

    @Test
    fun templates_stayAsTheyAre_whenTheyAreCompacted() {
        for (template in ControlsTemplate.entries) for (count in listOf(4, 8, 12, 16)) {
            val layout = template.layout(tiles(count), links)
            assertEquals("$template $count", layout.blocks.toSet(), layout.compacted().blocks.toSet())
        }
    }

    @Test
    fun wide_neverNeedsMoreThanThreeLines_forTheLargeBlocks() {
        for (template in ControlsTemplate.entries) for (left in 12..24) for (count in 0..12) {
            checkWide("$template $left $count", template.layout(tiles(count), links), left)
        }
    }

    @Test
    fun wide_isAsGood_afterAnyChangeOfTheUser() {
        val random = Random(5)
        for (template in ControlsTemplate.entries) {
            var now = template.layout(tiles(8), links)
            repeat(5000) {
                val block = now.blocks.random(random)
                now =
                    when (random.nextInt(8)) {
                        0 -> now.tidy()
                        1,
                        2,
                        3 -> now.resized(block.id, ControlsLayout.sizesOf(block.id).random(random))
                        4 -> now.removed(block.id).added(block.id)
                        else -> {
                            val x = random.nextFloat() * 14 - 1
                            now.dropped(block, x, random.nextFloat() * 30 - 1)
                        }
                    }
                check("$template", now)
                checkWide("$template $now", now, random.nextInt(12, 25))
            }
        }
    }

    @Test
    fun wide_leavesNoGap_betweenTheLargeBlocks() {
        // With 24 units or more, which only a tablet has, two full bars are above each other.
        for (template in ControlsTemplate.entries) for (left in 12 until 24) {
            val large = template.layout(tiles(8), links).wide(left).blocks.filter { !it.isTile }
            val area = large.sumOf { it.size.width * it.size.height }
            assertEquals("$template $left $large", left * large.maxOf { it.bottom }, area)
        }
    }

    private fun checkWide(name: String, layout: ControlsLayout, left: Int) {
        val wide = layout.wide(left)
        assertEquals(name, layout.blocks.map { it.id }.toSet(), wide.blocks.map { it.id }.toSet())
        for ((i, a) in wide.blocks.withIndex()) {
            assertTrue("$name $a", a.x >= 0 && a.y >= 0 && a.right <= wide.columns)
            for (b in wide.blocks.drop(i + 1)) assertFalse("$name $a $b", a.overlaps(b))
        }
        val large = wide.blocks.filter { !it.isTile }
        assertTrue("$name ${large.maxOf { it.bottom }}", large.all { it.bottom <= 9 })
    }

    private fun check(name: String, layout: ControlsLayout) {
        for ((i, a) in layout.blocks.withIndex()) {
            assertTrue("$name $a", a.x >= 0 && a.y >= 0 && a.right <= ControlsLayout.COLUMNS)
            for (b in layout.blocks.drop(i + 1)) assertFalse("$name $a $b", a.overlaps(b))
        }
    }
}
