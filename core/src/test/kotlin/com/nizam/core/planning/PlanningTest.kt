package com.nizam.core.planning

import com.nizam.core.data.Task
import com.nizam.core.data.TaskSource
import com.nizam.core.data.TaskStatus
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerId
import com.nizam.core.prayer.PrayerSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

/**
 * P2 — calendar + manual entry. Everything the screen decides (input parsing,
 * validation, timeline order, week boundaries, counts) is pinned here.
 */
class PlanningTest {

    private val date = LocalDate.of(2026, 12, 16) // Wednesday
    private val now = Instant.parse("2026-12-16T10:00:00Z")
    private val settings = PrayerSettings()
    private val day = PrayerEngine(settings).day(date)

    // ------------------------------------------------------------- input parsing

    @Test
    fun `clock parsing accepts 24h text and arabic-indic digits`() {
        assertEquals(8 * 60, ManualEntry.parseClock("08:00"))
        assertEquals(8 * 60 + 30, ManualEntry.parseClock("8:30"))
        assertEquals(8 * 60 + 30, ManualEntry.parseClock(" ٨:٣٠ "))
        assertEquals(14 * 60 + 5, ManualEntry.parseClock("١٤:٠٥"))
        assertEquals(1440, ManualEntry.parseClock("24:00"))
        assertEquals(1440, ManualEntry.parseClock("٢٤:٠٠"))
        assertEquals("08:05", ManualEntry.formatClock(8 * 60 + 5))
        assertEquals("24:00", ManualEntry.formatClock(1440))
        assertEquals("08:05", ManualEntry.normalizeDigits("٠٨:٠٥"))
        assertEquals("2026-12-16", ManualEntry.normalizeDigits("٢٠٢٦-١٢-١٦"))
    }

    @Test
    fun `clock parsing rejects malformed or out-of-range times`() {
        assertNull(ManualEntry.parseClock(""))
        assertNull(ManualEntry.parseClock("8"))
        assertNull(ManualEntry.parseClock("8:0"))
        assertNull(ManualEntry.parseClock("25:00"))
        assertNull(ManualEntry.parseClock("24:30"))
        assertNull(ManualEntry.parseClock("12:60"))
        assertNull(ManualEntry.parseClock("ab:cd"))
        assertNull(ManualEntry.parseClock("12:00:00"))
        assertNull(ManualEntry.parseClock("-1:00"))
    }

    @Test
    fun `estimate parses blank as none and rejects non-positive or non-numeric input`() {
        assertNull(ManualEntry.parseEstimateOrNull(""))
        assertNull(ManualEntry.parseEstimateOrNull("   "))
        assertEquals(45, ManualEntry.parseEstimateOrNull("45"))
        assertEquals(45, ManualEntry.parseEstimateOrNull("٤٥"))
        assertThrows(IllegalArgumentException::class.java) { ManualEntry.parseEstimateOrNull("0") }
        assertThrows(IllegalArgumentException::class.java) { ManualEntry.parseEstimateOrNull("-5") }
        assertThrows(IllegalArgumentException::class.java) { ManualEntry.parseEstimateOrNull("نصف ساعة") }
        assertThrows(IllegalArgumentException::class.java) { ManualEntry.parseEstimateOrNull("1441") }
    }

    // ------------------------------------------------------------- manual creation

    @Test
    fun `manual task creation trims the title and keeps the user's energy and estimate`() {
        val task = ManualEntry.newTask("  مراجعة الفصل  ", Energy.HIGH, 40, now)
        assertEquals("مراجعة الفصل", task.title)
        assertEquals(Energy.HIGH, task.energy)
        assertEquals(40, task.estimateMinutes)
        assertNull(task.blockId)
        assertEquals(0, task.positionInBlock)
        assertEquals(now, task.createdAt)
        assertEquals(now, task.updatedAt)
        assertEquals(TaskSource.MANUAL, task.source)
        assertFalse(task.energyReviewPending)
    }

    @Test
    fun `manual task creation refuses a blank title or non-positive estimate`() {
        assertThrows(IllegalArgumentException::class.java) {
            ManualEntry.newTask("   ", Energy.MEDIUM, null, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManualEntry.newTask("مهمة", Energy.MEDIUM, 0, now)
        }
        // No estimate is a valid manual choice, never guessed.
        val noEstimate = ManualEntry.newTask("مهمة", Energy.LOW, null, now)
        assertNull(noEstimate.estimateMinutes)
    }

    @Test
    fun `manual block creation defaults the blank title to the kind label and checks its bounds`() {
        val block = ManualEntry.newBlock(
            date = date, kind = BlockKind.DEEP_WORK, title = "  ",
            startMinute = 8 * 60, endMinute = 10 * 60, energy = Energy.HIGH, id = "b1",
        )
        assertEquals(BlockKind.DEEP_WORK.ar, block.title)
        assertEquals(480, block.startMinuteOfDay)
        assertEquals(600, block.endMinuteOfDay)
        assertEquals(Energy.HIGH, block.energy)
        assertFalse(block.isTemplateFrame)

        val named = ManualEntry.newBlock(date, BlockKind.REST, " استراحة ", 13 * 60, 14 * 60, id = "b2")
        assertEquals("استراحة", named.title)

        assertThrows(IllegalArgumentException::class.java) {
            ManualEntry.newBlock(date, BlockKind.DEEP_WORK, "x", 600, 600, id = "b3")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManualEntry.newBlock(date, BlockKind.DEEP_WORK, "x", 600, 599, id = "b4")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManualEntry.newBlock(date, BlockKind.DEEP_WORK, "x", 1440, 1460, id = "b5")
        }
    }

    @Test
    fun `overlapping block is reported and next position appends after existing tasks`() {
        val morning = ManualEntry.newBlock(date, BlockKind.DEEP_WORK, "صباح", 8 * 60, 10 * 60, id = "b1")
        val candidate = ManualEntry.newBlock(date, BlockKind.REST, "راحة", 9 * 60, 11 * 60, id = "b2")
        val clean = ManualEntry.newBlock(date, BlockKind.SHALLOW_WORK, "مساء", 16 * 60, 17 * 60, id = "b3")

        assertEquals(morning, ManualEntry.overlappingBlock(candidate, listOf(morning)))
        // A candidate never conflicts with itself (used when editing an existing block).
        assertNull(ManualEntry.overlappingBlock(morning, listOf(morning)))
        assertNull(ManualEntry.overlappingBlock(clean, listOf(morning)))
        // Touching edges are not an overlap.
        val adjacent = ManualEntry.newBlock(date, BlockKind.REST, "بعد", 10 * 60, 11 * 60, id = "b4")
        assertNull(ManualEntry.overlappingBlock(adjacent, listOf(morning)))

        assertEquals(0, ManualEntry.nextPosition(emptyList()))
        val tasks = listOf(
            Task(title = "أ", positionInBlock = 0),
            Task(title = "ب", positionInBlock = 4),
            Task(title = "ج", positionInBlock = 2),
        )
        assertEquals(5, ManualEntry.nextPosition(tasks))
    }

    // ------------------------------------------------------------- timeline

    @Test
    fun `timeline interleaves the eight anchors, gaps and user blocks in order`() {
        val morning = DayBlock("b1", date, BlockKind.DEEP_WORK, "عمل عميق", 8 * 60, 10 * 60)
        val evening = DayBlock("b2", date, BlockKind.SHALLOW_WORK, "عمل سطحي", 19 * 60, 20 * 60)

        val entries = DayTimeline.build(day, listOf(evening, morning))

        val anchors = entries.filterIsInstance<TimelineEntry.Anchor>()
        val gaps = entries.filterIsInstance<TimelineEntry.Gap>()
        val blocks = entries.filterIsInstance<TimelineEntry.Block>()
        assertEquals(8, anchors.size, "all eight visible anchors must be on the timeline")
        assertEquals(7, gaps.size, "a gap between every pair of consecutive anchors")
        assertEquals(listOf("b1", "b2"), blocks.map { it.block.id })

        // Chronological order, including anchors after midnight (LAST_THIRD).
        val starts = entries.map { it.startMinute }
        assertEquals(starts.sorted(), starts)
        assertTrue(anchors.any { it.moment.id == PrayerId.LAST_THIRD && it.startMinute >= 1440 })

        // Every gap is positive and starts exactly at its anchor.
        assertTrue(gaps.all { it.lengthMinutes > 0 })
        assertTrue(gaps.zipWithNext().all { (a, b) -> a.endMinute == b.startMinute })
    }

    @Test
    fun `timeline creates nothing when the user created no blocks`() {
        val entries = DayTimeline.build(day, emptyList())
        assertTrue(entries.none { it is TimelineEntry.Block })
        assertFalse(entries.isEmpty())
        // And the morning block lands between the Fajr anchor and the Dhuhr anchor.
        val withBlock = DayTimeline.build(
            day,
            listOf(DayBlock("b1", date, BlockKind.DEEP_WORK, "عمل عميق", 8 * 60, 10 * 60)),
        )
        val blockIndex = withBlock.indexOfFirst { it is TimelineEntry.Block }
        val fajrIndex = withBlock.indexOfFirst {
            it is TimelineEntry.Anchor && it.moment.id == PrayerId.FAJR
        }
        val dhuhrIndex = withBlock.indexOfFirst {
            it is TimelineEntry.Anchor && it.moment.id == PrayerId.DHUHR
        }
        assertTrue(blockIndex > fajrIndex && blockIndex < dhuhrIndex)
    }

    // ------------------------------------------------------------- week

    @Test
    fun `week starts on Saturday and contains the given date`() {
        val week = WeekPlanner.weekOf(date) // Wednesday 2026-12-16
        assertEquals(7, week.size)
        assertEquals(LocalDate.of(2026, 12, 12), week.first())
        assertEquals(DayOfWeek.SATURDAY, week.first().dayOfWeek)
        assertEquals(LocalDate.of(2026, 12, 18), week.last())
        assertTrue(date in week)
        assertEquals(week, WeekPlanner.weekOf(week.first()))
        assertEquals(week, WeekPlanner.weekOf(week.last()))
        val sunday = LocalDate.of(2026, 12, 13)
        assertEquals(LocalDate.of(2026, 12, 12), WeekPlanner.weekOf(sunday).first())
    }

    @Test
    fun `week summary counts only blocks and tasks the user placed on each date`() {
        val week = WeekPlanner.weekOf(date)
        val tomorrow = date.plusDays(1)
        val b1 = DayBlock("b1", date, BlockKind.DEEP_WORK, "عمل عميق", 8 * 60, 10 * 60)
        val b2 = DayBlock("b2", tomorrow, BlockKind.REST, "راحة", 13 * 60, 14 * 60)
        val tasks = listOf(
            Task(title = "في كتلة اليوم", blockId = "b1", positionInBlock = 0),
            Task(title = "في كتلة الغد", blockId = "b2", positionInBlock = 0),
            Task(title = "ملغاة", blockId = "b2", status = TaskStatus.DROPPED),
            Task(title = "في الصندوق", blockId = null),
        )

        val summaries = WeekPlanner.summarize(week, today = date, blocks = listOf(b1, b2), tasks = tasks)
        assertEquals(7, summaries.size)
        val todayCell = summaries.single { it.date == date }
        val tomorrowCell = summaries.single { it.date == tomorrow }

        assertEquals("الأربعاء", todayCell.weekdayName)
        assertEquals("أربعاء", todayCell.shortWeekdayName)
        assertTrue(todayCell.isToday)
        assertFalse(todayCell.isTomorrow)
        assertEquals(1, todayCell.blockCount)
        assertEquals(1, todayCell.taskCount)

        assertTrue(tomorrowCell.isTomorrow)
        assertFalse(tomorrowCell.isToday)
        assertEquals(1, tomorrowCell.blockCount)
        assertEquals(1, tomorrowCell.taskCount, "dropped tasks are not counted")

        val untouched = summaries.single { it.date == LocalDate.of(2026, 12, 14) }
        assertEquals(0, untouched.blockCount)
        assertEquals(0, untouched.taskCount)
    }

    @Test
    fun `arabic calendar labels use algerian month names`() {
        assertEquals("الأربعاء 16 ديسمبر 2026", ArabicCalendar.longDate(date))
        assertEquals("ديسمبر 2026", ArabicCalendar.monthYear(date))
        assertEquals("جويلية", ArabicCalendar.monthName(LocalDate.of(2026, 7, 5)))
        assertEquals("1س 33د", ArabicCalendar.formatDuration(93))
        assertEquals("2س", ArabicCalendar.formatDuration(120))
        assertEquals("45د", ArabicCalendar.formatDuration(45))
        assertNotNull(ArabicCalendar.longDate(LocalDate.of(2026, 1, 1)))
    }
}
