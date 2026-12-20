package com.nizam.core.planning

import com.nizam.core.data.OverrideEvent
import com.nizam.core.data.OverrideKind
import com.nizam.core.data.SessionRecord
import com.nizam.core.data.Task
import com.nizam.core.data.TaskStatus
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * P4 (inspired by TimeTune statistics) — read-only weekly review.
 * Only the user's planned blocks and recorded sessions/overrides are summed;
 * nothing is invented for empty days.
 */
class WeekReviewTest {

    private val zone = ZoneId.of("Africa/Algiers")
    // 2026-12-12 is Saturday; week is Sat 12 .. Fri 18 December 2026.
    private val week = (0L..6L).map { LocalDate.of(2026, 12, 12).plusDays(it) }
    private val now = Instant.parse("2026-12-16T10:00:00Z")

    private fun block(
        id: String,
        date: LocalDate,
        start: Int,
        end: Int,
        kind: BlockKind = BlockKind.DEEP_WORK,
    ) = DayBlock(id, date, kind, kind.ar, start, end)

    private fun task(id: String, blockId: String?, done: Boolean = false, status: TaskStatus? = null) = Task(
        id = id,
        title = "مهمة $id",
        energy = Energy.MEDIUM,
        blockId = blockId,
        status = status ?: if (done) TaskStatus.DONE else TaskStatus.OPEN,
        createdAt = now,
        updatedAt = now,
    )

    private fun session(
        id: String,
        startedAt: Instant,
        focusSeconds: Long = 1500,
        breaksDue: Int = 0,
        breaksTaken: Int = 0,
        reason: String? = null,
    ) = SessionRecord(
        id = id,
        taskId = "t1",
        blockId = "b1",
        startedAt = startedAt,
        endedAt = startedAt.plusSeconds(focusSeconds + 300),
        focusSeconds = focusSeconds,
        breaksDue = breaksDue,
        breaksTaken = breaksTaken,
        overrideReason = reason,
    )

    @Test
    fun `an empty week reports zeros and never invents a break ratio`() {
        val stats = WeekReview.build(week, emptyList(), emptyList(), emptyList(), emptyList(), zone)
        assertEquals(week.first(), stats.from)
        assertEquals(week.last(), stats.to)
        assertEquals(0, stats.blockCount)
        assertEquals(0, stats.totalPlannedMinutes)
        assertEquals(0, stats.taskCount)
        assertEquals(0, stats.doneTaskCount)
        assertEquals(0, stats.sessionCount)
        assertEquals(0L, stats.focusSeconds)
        assertEquals(0L, stats.focusMinutes)
        assertNull(stats.breaksKeptRatio)
        assertEquals(0, stats.totalOverrides)
    }

    @Test
    fun `planned minutes are summed per block kind and only for blocks inside the week`() {
        val blocks = listOf(
            block("b1", week[2], 480, 600, BlockKind.DEEP_WORK),        // 120
            block("b2", week[2], 600, 630, BlockKind.REST),              // 30
            block("b3", week[4], 540, 660, BlockKind.DEEP_WORK),         // 120
            block("b4", week[4], 660, 720, BlockKind.SHALLOW_WORK),      // 60
            block("out", LocalDate.of(2026, 12, 19), 480, 600),          // outside week
            block("prev", LocalDate.of(2026, 12, 11), 480, 600),         // outside week
        )
        val stats = WeekReview.build(week, blocks, emptyList(), emptyList(), emptyList(), zone)
        assertEquals(4, stats.blockCount)
        assertEquals(240, stats.plannedMinutesByKind[BlockKind.DEEP_WORK])
        assertEquals(30, stats.plannedMinutesByKind[BlockKind.REST])
        assertEquals(60, stats.plannedMinutesByKind[BlockKind.SHALLOW_WORK])
        assertNull(stats.plannedMinutesByKind[BlockKind.CHARGING])
        assertEquals(330, stats.totalPlannedMinutes)
    }

    @Test
    fun `task completion counts only non-dropped tasks placed in week blocks`() {
        val blocks = listOf(block("b1", week[1], 480, 600), block("out", LocalDate.of(2026, 12, 20), 480, 600))
        val tasks = listOf(
            task("t1", "b1", done = true),
            task("t2", "b1", done = false),
            task("t3", null, done = true),                                // inbox
            task("t4", "b1", status = TaskStatus.DROPPED),                // dropped
            task("t5", "out", done = true),                               // block outside week
        )
        val stats = WeekReview.build(week, blocks, tasks, emptyList(), emptyList(), zone)
        assertEquals(2, stats.taskCount)
        assertEquals(1, stats.doneTaskCount)
    }

    @Test
    fun `sessions are summed and classified by close reason`() {
        val blocks = listOf(block("b1", week[0], 480, 600))
        val sessions = listOf(
            session("s1", Instant.parse("2026-12-12T08:00:00Z"), focusSeconds = 1500, breaksDue = 1, breaksTaken = 1),
            session("s2", Instant.parse("2026-12-13T08:00:00Z"), focusSeconds = 1500, breaksDue = 1, breaksTaken = 1, reason = "USER_ENDED"),
            session("s3", Instant.parse("2026-12-14T08:00:00Z"), focusSeconds = 0, breaksDue = 0, breaksTaken = 0, reason = "INTEGRITY_GAP"),
            session("s4", Instant.parse("2026-12-14T09:00:00Z"), focusSeconds = 600, breaksDue = 1, breaksTaken = 0, reason = "USER_ENDED"),
        )
        val stats = WeekReview.build(week, blocks, emptyList(), sessions, emptyList(), zone)
        assertEquals(4, stats.sessionCount)
        assertEquals(3600L, stats.focusSeconds)
        assertEquals(60L, stats.focusMinutes)
        assertEquals(3, stats.breaksDue)
        assertEquals(2, stats.breaksTaken)
        assertEquals(2, stats.earlyEndedSessions)
        assertEquals(1, stats.integrityGapSessions)
        assertEquals(2.0 / 3.0, stats.breaksKeptRatio!!, 1e-9)
    }

    @Test
    fun `sessions and overrides are assigned to the local week in the explicit zone`() {
        val blocks = listOf(block("b1", week[0], 480, 600))
        // 2026-12-18T22:30Z = 23:30 local Dec 18 (inside week)
        // 2026-12-18T23:30Z = 00:30 local Dec 19 (outside week)
        val sessions = listOf(
            session("in", Instant.parse("2026-12-18T22:30:00Z"), focusSeconds = 1200),
            session("out", Instant.parse("2026-12-18T23:30:00Z"), focusSeconds = 1800),
            session("before", Instant.parse("2026-12-11T23:30:00Z"), focusSeconds = 1800), // 00:30 local Dec 12? 23:30Z + 1h = 00:30 Dec 12 -> inside!
        )
        val overrides = listOf(
            OverrideEvent(id = "o1", kind = OverrideKind.CHARGING_ESCAPE, at = Instant.parse("2026-12-15T10:00:00Z")),
            OverrideEvent(id = "o2", kind = OverrideKind.BLOCK_ENDED_EARLY, at = Instant.parse("2026-12-16T10:00:00Z")),
            OverrideEvent(id = "o3", kind = OverrideKind.CHARGING_ESCAPE, at = Instant.parse("2026-12-18T23:30:00Z")), // Dec 19 local
        )
        val stats = WeekReview.build(week, blocks, emptyList(), sessions, overrides, zone)
        // "before" is 00:30 on Dec 12 local -> inside week (boundary check).
        // "in" is inside, "out" is outside.
        assertEquals(2, stats.sessionCount)
        assertEquals(3000L, stats.focusSeconds)
        assertEquals(2, stats.totalOverrides)
        assertEquals(1, stats.overridesByKind[OverrideKind.CHARGING_ESCAPE])
        assertEquals(1, stats.overridesByKind[OverrideKind.BLOCK_ENDED_EARLY])
    }

    @Test
    fun `an ad-hoc focus session without a task still counts in the weekly review`() {
        val focusSession = SessionRecord(
            id = "f1",
            taskId = null,
            blockId = "focus-1",
            startedAt = Instant.parse("2026-12-15T08:00:00Z"),
            endedAt = Instant.parse("2026-12-15T08:30:00Z"),
            focusSeconds = 1500,
            breaksDue = 1,
            breaksTaken = 1,
            label = "قراءة",
        )
        val stats = WeekReview.build(week, emptyList(), emptyList(), listOf(focusSession), emptyList(), zone)
        assertEquals(1, stats.sessionCount)
        assertEquals(1500L, stats.focusSeconds)
        assertEquals(25L, stats.focusMinutes)
        assertEquals(1, stats.breaksDue)
        assertEquals(1, stats.breaksTaken)
        assertEquals(1.0, stats.breaksKeptRatio!!, 1e-9)
        assertEquals(0, stats.earlyEndedSessions)
    }

    @Test
    fun `overrides of every kind are counted only inside the week`() {
        val overrides = listOf(
            OverrideEvent(id = "o1", kind = OverrideKind.CHARGING_ESCAPE, at = Instant.parse("2026-12-12T07:00:00Z")),
            OverrideEvent(id = "o2", kind = OverrideKind.CHARGING_ESCAPE, at = Instant.parse("2026-12-13T07:00:00Z")),
            OverrideEvent(id = "o3", kind = OverrideKind.BLOCK_ENDED_EARLY, at = Instant.parse("2026-12-14T07:00:00Z")),
            OverrideEvent(id = "o4", kind = OverrideKind.ADHAN_MISSED, at = Instant.parse("2026-12-20T07:00:00Z")),
        )
        val stats = WeekReview.build(week, emptyList(), emptyList(), emptyList(), overrides, zone)
        assertEquals(3, stats.totalOverrides)
        assertEquals(2, stats.overridesByKind[OverrideKind.CHARGING_ESCAPE])
        assertEquals(1, stats.overridesByKind[OverrideKind.BLOCK_ENDED_EARLY])
        assertNull(stats.overridesByKind[OverrideKind.ADHAN_MISSED])
    }

    @Test
    fun `early exit reasons are summarized from BLOCK_ENDED_EARLY overrides only`() {
        val overrides = listOf(
            OverrideEvent("o1", OverrideKind.BLOCK_ENDED_EARLY, Instant.parse("2026-12-12T08:00:00Z"), "للصلاة"),
            OverrideEvent("o2", OverrideKind.BLOCK_ENDED_EARLY, Instant.parse("2026-12-13T08:00:00Z"), "للصلاة · قراءة"),
            OverrideEvent("o3", OverrideKind.BLOCK_ENDED_EARLY, Instant.parse("2026-12-14T08:00:00Z"), "طارئ"),
            OverrideEvent("o4", OverrideKind.CHARGING_ESCAPE, Instant.parse("2026-12-15T08:00:00Z"), "com.instagram.android"),
        )
        val stats = WeekReview.build(week, emptyList(), emptyList(), emptyList(), overrides, zone)
        assertEquals(4, stats.totalOverrides)
        assertEquals(2, stats.earlyExitReasons[com.nizam.core.rhythm.EarlyExitReason.FOR_PRAYER])
        assertEquals(1, stats.earlyExitReasons[com.nizam.core.rhythm.EarlyExitReason.EMERGENCY])
        assertNull(stats.earlyExitReasons[com.nizam.core.rhythm.EarlyExitReason.NONE])
    }
}
