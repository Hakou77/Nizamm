package com.nizam.core.planning

import com.nizam.core.data.Ids
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import java.time.Instant
import java.time.LocalDate

/**
 * One block inside a reusable, user-authored template. There is no date: times
 * are wall-clock minutes, so the same routine can be applied to any chosen day.
 */
data class TemplateBlock(
    val kind: BlockKind,
    val title: String,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val energy: Energy? = null,
) {
    init {
        require(title.isNotBlank()) { "template block title required" }
        require(startMinuteOfDay in 0..1439) { "template block start must be within the day" }
        require(endMinuteOfDay in 1..1440) { "template block end must be within the day" }
        require(endMinuteOfDay > startMinuteOfDay) { "template block must end after it starts" }
    }

    val lengthMinutes: Int get() = endMinuteOfDay - startMinuteOfDay
}

/**
 * A named group of blocks the user saved from one of their own days.
 *
 * Applying it is always an explicit tap on a chosen date: nothing applies
 * templates automatically, nothing is generated, and an empty day stays empty
 * until the user applies one.
 */
data class BlockTemplate(
    val id: String = Ids.new(),
    val name: String,
    val blocks: List<TemplateBlock>,
    val createdAt: Instant = Instant.EPOCH,
) {
    init {
        require(name.isNotBlank()) { "template name required" }
        require(blocks.isNotEmpty()) { "a template needs at least one block" }
    }

    val totalMinutes: Int get() = blocks.sumOf { it.lengthMinutes }
}

sealed interface TemplateApplyResult {
    data class Applied(val blocks: List<DayBlock>) : TemplateApplyResult
    data class Conflict(
        val templateBlock: TemplateBlock,
        val existingBlock: DayBlock,
    ) : TemplateApplyResult
}

/**
 * Pure template logic. Saving snapshots only the user's own blocks; applying is
 * all-or-nothing and refuses overlaps with the target day's existing blocks.
 */
object BlockTemplates {

    /** Snapshots the user's own blocks of one day into a reusable template (sorted by start). */
    fun fromDay(
        name: String,
        blocks: List<DayBlock>,
        now: Instant = Instant.EPOCH,
        id: String = Ids.new(),
    ): BlockTemplate {
        val clean = name.trim()
        require(clean.isNotBlank()) { "template name required" }
        require(blocks.isNotEmpty()) { "cannot save an empty day as a template" }
        val ordered = blocks.sortedWith(
            compareBy<DayBlock> { it.startMinuteOfDay }.thenBy { it.endMinuteOfDay },
        )
        // Blocks of one valid day never overlap; check defensively so a corrupt
        // list cannot become a template that would conflict with itself.
        for (i in ordered.indices) {
            for (j in i + 1 until ordered.size) {
                require(ordered[i].endMinuteOfDay <= ordered[j].startMinuteOfDay) {
                    "template blocks overlap"
                }
            }
        }
        val templateBlocks = ordered.map {
            TemplateBlock(
                kind = it.kind,
                title = it.title,
                startMinuteOfDay = it.startMinuteOfDay,
                endMinuteOfDay = it.endMinuteOfDay,
                energy = it.energy,
            )
        }
        return BlockTemplate(id = id, name = clean, blocks = templateBlocks, createdAt = now)
    }

    /**
     * Materialises [template] on [date] only if every template block fits without
     * overlapping the day's existing blocks (or another block of the template).
     * All-or-nothing: a conflict creates nothing and reports both blocks.
     */
    fun apply(
        template: BlockTemplate,
        date: LocalDate,
        existingBlocks: List<DayBlock>,
        idFactory: () -> String = { Ids.new() },
    ): TemplateApplyResult {
        val existing = existingBlocks.filter { it.date == date }.sortedBy { it.startMinuteOfDay }
        val accepted = mutableListOf<DayBlock>()
        for (block in template.blocks) {
            val probe = DayBlock(
                id = "",
                date = date,
                kind = block.kind,
                title = block.title,
                startMinuteOfDay = block.startMinuteOfDay,
                endMinuteOfDay = block.endMinuteOfDay,
                energy = block.energy,
            )
            val conflict = (existing + accepted).firstOrNull { it.overlaps(probe) }
            if (conflict != null) return TemplateApplyResult.Conflict(block, conflict)
            accepted += probe.copy(id = idFactory())
        }
        return TemplateApplyResult.Applied(accepted)
    }
}
