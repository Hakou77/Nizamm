package com.nizam.core.planning

import com.nizam.core.data.OverrideEvent
import com.nizam.core.data.OverrideKind
import com.nizam.core.data.SessionRecord
import com.nizam.core.data.Task
import com.nizam.core.data.TaskStatus
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.rhythm.EarlyExitReason
import com.nizam.core.rhythm.RhythmSession
import java.time.LocalDate
import java.time.ZoneId

/**
 * Read-only weekly review numbers. Everything here is a sum or a count of what
 * the user actually planned and recorded: missing data stays zero/null and is
 * never extrapolated or scored.
 */
data class WeekStats(
    val from: LocalDate,
    val to: LocalDate,
    val blockCount: Int = 0,
    val plannedMinutesByKind: Map<BlockKind, Int> = emptyMap(),
    val totalPlannedMinutes: Int = 0,
    val taskCount: Int = 0,
    val doneTaskCount: Int = 0,
    val sessionCount: Int = 0,
    val focusSeconds: Long = 0,
    val breaksDue: Int = 0,
    val breaksTaken: Int = 0,
    val earlyEndedSessions: Int = 0,
    val integrityGapSessions: Int = 0,
    val overridesByKind: Map<OverrideKind, Int> = emptyMap(),
    val earlyExitReasons: Map<EarlyExitReason, Int> = emptyMap(),
) {
    val focusMinutes: Long get() = focusSeconds / 60
    val totalOverrides: Int get() = overridesByKind.values.sum()

    /** null when no break was due yet — never invented. */
    val breaksKeptRatio: Double?
        get() = if (breaksDue == 0) null else breaksTaken.toDouble() / breaksDue
}

object WeekReview {

    /**
     * Aggregates one week. Blocks are matched by their date, sessions and overrides
     * by their local date in [zone] (the week is explicit, so timezone bugs stay
     * visible instead of silently shifting a session into the wrong week).
     */
    fun build(
        weekDates: List<LocalDate>,
        blocks: List<DayBlock>,
        tasks: List<Task>,
        sessions: List<SessionRecord>,
        overrides: List<OverrideEvent>,
        zone: ZoneId,
    ): WeekStats {
        require(weekDates.isNotEmpty()) { "week needs at least one date" }
        val dates = weekDates.toSet()
        val from = weekDates.minOrNull()!!
        val to = weekDates.maxOrNull()!!

        val weekBlocks = blocks.filter { it.date in dates }
        val blockIds = weekBlocks.map { it.id }.toSet()
        val plannedByKind = weekBlocks
            .groupBy { it.kind }
            .mapValues { (_, list) -> list.sumOf { it.lengthMinutes } }

        val weekTasks = tasks.filter { task ->
            task.status != TaskStatus.DROPPED && task.blockId != null && task.blockId in blockIds
        }
        val weekSessions = sessions.filter { it.startedAt.atZone(zone).toLocalDate() in dates }
        val weekOverrides = overrides.filter { it.at.atZone(zone).toLocalDate() in dates }

        return WeekStats(
            from = from,
            to = to,
            blockCount = weekBlocks.size,
            plannedMinutesByKind = plannedByKind,
            totalPlannedMinutes = plannedByKind.values.sum(),
            taskCount = weekTasks.size,
            doneTaskCount = weekTasks.count { it.isDone },
            sessionCount = weekSessions.size,
            focusSeconds = weekSessions.sumOf { it.focusSeconds.coerceAtLeast(0L) },
            breaksDue = weekSessions.sumOf { it.breaksDue },
            breaksTaken = weekSessions.sumOf { it.breaksTaken },
            earlyEndedSessions = weekSessions.count { it.overrideReason == RhythmSession.REASON_USER_ENDED },
            integrityGapSessions = weekSessions.count { it.overrideReason == RhythmSession.REASON_INTEGRITY_GAP },
            overridesByKind = weekOverrides.groupingBy { it.kind }.eachCount(),
            earlyExitReasons = RhythmSession.summarizeExitReasons(weekOverrides),
        )
    }
}
