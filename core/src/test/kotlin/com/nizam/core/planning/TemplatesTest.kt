package com.nizam.core.planning

import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/**
 * P4 (inspired by TimeTune templates) — user-authored block templates.
 * Nothing here generates blocks: saving snapshots the user's own day, and
 * applying is explicit, all-or-nothing and refuses overlaps.
 */
class TemplatesTest {

    private val date = LocalDate.of(2026, 12, 16)
    private val otherDate = LocalDate.of(2026, 12, 17)
    private val now = Instant.parse("2026-12-16T10:00:00Z")

    private fun block(
        id: String,
        title: String,
        start: Int,
        end: Int,
        kind: BlockKind = BlockKind.DEEP_WORK,
        energy: Energy? = null,
        date: LocalDate = this.date,
    ) = DayBlock(id, date, kind, title, start, end, energy)

    @Test
    fun `saving a day snapshots its blocks sorted with trimmed name and attributes`() {
        val dayBlocks = listOf(
            block("b2", "راحة", 600, 630, BlockKind.REST),
            block("b1", "عمل عميق", 480, 600, BlockKind.DEEP_WORK, Energy.HIGH),
        )
        val template = BlockTemplates.fromDay(name = "  روتين الصباح  ", blocks = dayBlocks, now = now, id = "tpl1")

        assertEquals("tpl1", template.id)
        assertEquals("روتين الصباح", template.name)
        assertEquals(now, template.createdAt)
        assertEquals(2, template.blocks.size)
        assertEquals("عمل عميق", template.blocks[0].title)
        assertEquals(480, template.blocks[0].startMinuteOfDay)
        assertEquals(600, template.blocks[0].endMinuteOfDay)
        assertEquals(Energy.HIGH, template.blocks[0].energy)
        assertEquals("راحة", template.blocks[1].title)
        assertEquals(BlockKind.REST, template.blocks[1].kind)
        assertEquals(150, template.totalMinutes)
    }

    @Test
    fun `saving refuses a blank name or an empty day`() {
        val blocks = listOf(block("b1", "عمل", 480, 600))
        assertThrows(IllegalArgumentException::class.java) {
            BlockTemplates.fromDay(name = "   ", blocks = blocks)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BlockTemplates.fromDay(name = "فارغ", blocks = emptyList())
        }
    }

    @Test
    fun `applying a template materialises blocks on the chosen date with fresh ids`() {
        val template = BlockTemplates.fromDay(
            name = "صباح",
            blocks = listOf(
                block("b1", "عمل عميق", 480, 600, BlockKind.DEEP_WORK, Energy.HIGH),
                block("b2", "راحة", 600, 630, BlockKind.REST),
            ),
            id = "tpl1",
        )
        var counter = 0
        val result = BlockTemplates.apply(
            template = template,
            date = otherDate,
            existingBlocks = listOf(block("x1", "كتلة قديمة", 480, 600, date = date)),
            idFactory = { "new${++counter}" },
        )
        val applied = assertInstanceOf(TemplateApplyResult.Applied::class.java, result)
        assertEquals(2, applied.blocks.size)
        assertEquals(listOf("new1", "new2"), applied.blocks.map { it.id })
        assertTrue(applied.blocks.all { it.date == otherDate })
        assertEquals("عمل عميق", applied.blocks[0].title)
        assertEquals(Energy.HIGH, applied.blocks[0].energy)
        assertEquals(600, applied.blocks[0].endMinuteOfDay)
        assertEquals(BlockKind.REST, applied.blocks[1].kind)
        // existing block on another date did not block the application
        assertEquals(480, applied.blocks[0].startMinuteOfDay)
    }

    @Test
    fun `a conflict with an existing block refuses the whole template and creates nothing`() {
        val template = BlockTemplates.fromDay(
            name = "صباح",
            blocks = listOf(
                block("b1", "عمل عميق", 480, 600),
                block("b2", "راحة", 600, 630, BlockKind.REST),
            ),
        )
        // overlaps only the second template block (600..630), not the first (480..600)
        val existing = block("e1", "موعد", 610, 640, BlockKind.SHALLOW_WORK)
        val result = BlockTemplates.apply(template, date, listOf(existing))
        val conflict = assertInstanceOf(TemplateApplyResult.Conflict::class.java, result)
        assertEquals("راحة", conflict.templateBlock.title)
        assertEquals("موعد", conflict.existingBlock.title)
        assertEquals("e1", conflict.existingBlock.id)
    }

    @Test
    fun `applying to an empty day succeeds and template blocks never overlap each other`() {
        val template = BlockTemplates.fromDay(
            name = "مساء",
            blocks = listOf(
                block("b1", "قراءة", 1200, 1260, BlockKind.REST),
                block("b2", "عمل سطحي", 1260, 1320, BlockKind.SHALLOW_WORK),
            ),
        )
        val result = BlockTemplates.apply(template, otherDate, emptyList())
        val applied = assertInstanceOf(TemplateApplyResult.Applied::class.java, result)
        assertEquals(2, applied.blocks.size)
        assertTrue(applied.blocks[0].endMinuteOfDay <= applied.blocks[1].startMinuteOfDay)
        assertEquals(setOf("قراءة", "عمل سطحي"), applied.blocks.map { it.title }.toSet())
    }

    @Test
    fun `template blocks reject invalid bounds and blank titles`() {
        assertThrows(IllegalArgumentException::class.java) {
            TemplateBlock(BlockKind.DEEP_WORK, " ", 480, 600)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TemplateBlock(BlockKind.DEEP_WORK, "عمل", 600, 600)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TemplateBlock(BlockKind.DEEP_WORK, "عمل", 0, 1441)
        }
    }
}
