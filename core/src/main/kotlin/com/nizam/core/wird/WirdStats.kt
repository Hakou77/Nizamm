package com.nizam.core.wird

import com.nizam.core.planning.WeekPlanner
import java.time.LocalDate

data class AnchoredWirdStats(
    val measuredFulfilledDays: Int,
    val declaredFulfilledDays: Int,
    val emptyDays: Int,
    val pausedDays: Int,
    val minFulfilledMinutes: Long?,
) {
    val fulfilledDays: Int get() = measuredFulfilledDays + declaredFulfilledDays
    val activeDays: Int get() = fulfilledDays + emptyDays
    val ratio: Double? get() = if (activeDays == 0) null else fulfilledDays.toDouble() / activeDays
}

data class QuotaCycleStats(val completedCycles: Int, val activeCycles: Int) {
    val ratio: Double? get() = if (activeCycles == 0) null else completedCycles.toDouble() / activeCycles
}

/** Beside WeekStats, not inside it. The two units are commitment-days and closed commitment-cycles. */
data class WirdWeekStats(
    val from: LocalDate,
    val to: LocalDate,
    val anchored: AnchoredWirdStats,
    val quotas: QuotaCycleStats,
)

object WirdStats {
    fun board30(
        policy: WirdPolicy,
        wird: AnchoredWird,
        endingOn: LocalDate = policy.today,
    ): List<WirdDayCell> {
        require(endingOn <= policy.today) { "the observation panel cannot end in the future" }
        val first = endingOn.minusDays(29)
        return (0L..29L).map { policy.cell(wird, first.plusDays(it)) }
    }

    fun anchored(policy: WirdPolicy, wird: AnchoredWird, dates: Iterable<LocalDate>): AnchoredWirdStats =
        summarize(policy, listOf(wird), dates)

    private fun summarize(
        policy: WirdPolicy,
        commitments: List<AnchoredWird>,
        dates: Iterable<LocalDate>,
    ): AnchoredWirdStats {
        val observed = dates.filter { it <= policy.today }.distinct()
        var measured = 0
        var declared = 0
        var empty = 0
        var paused = 0
        var minimum: Long? = null
        for (wird in commitments) {
            for (date in observed) {
                val cell = policy.cell(wird, date)
                when (cell.state) {
                    WirdDayState.FULFILLED -> if (cell.fulfilledByDeclared) {
                        declared++
                    } else {
                        measured++
                        if (wird.requirement is WirdRequirement.Timed) {
                            val minutes = cell.totalMeasuredSeconds / 60L
                            minimum = minOf(minimum ?: minutes, minutes)
                        }
                    }
                    WirdDayState.EMPTY -> empty++
                    WirdDayState.PAUSED -> paused++
                    WirdDayState.PENDING, WirdDayState.NOT_SCHEDULED -> Unit
                }
            }
        }
        return AnchoredWirdStats(measured, declared, empty, paused, minimum)
    }

    /** Includes only whole, closed cycles whose end date falls within the requested interval. */
    fun quotaHistory(
        policy: WirdPolicy,
        wird: QuotaWird,
        endsFrom: LocalDate = wird.createdAt.civilDate(policy.zone),
        endsThrough: LocalDate = policy.today,
    ): QuotaCycleStats {
        val created = wird.createdAt.civilDate(policy.zone)
        val lastClosed = minOf(endsThrough, policy.today.minusDays(1))
        var cursor = maxOf(endsFrom, created)
        var active = 0
        var completed = 0
        while (cursor <= lastClosed) {
            val period = wird.cycle.periodOf(cursor, policy.hijri)
            if (period.endInclusive > lastClosed) break
            if (period.start >= created && period.dates().any { !policy.ledger.isPaused(wird.id, it) }) {
                active++
                if (policy.quotaProgress(wird, period.endInclusive)!!.isMet) completed++
            }
            cursor = period.endInclusive.plusDays(1)
        }
        return QuotaCycleStats(completed, active)
    }

    fun week(policy: WirdPolicy, containing: LocalDate): WirdWeekStats {
        val dates = WeekPlanner.weekOf(containing)
        val commitments = policy.ledger.commitments
        val cycles = commitments.filterIsInstance<QuotaWird>().map {
            quotaHistory(policy, it, dates.first(), dates.last())
        }
        return WirdWeekStats(
            from = dates.first(),
            to = dates.last(),
            anchored = summarize(policy, commitments.filterIsInstance<AnchoredWird>(), dates),
            quotas = QuotaCycleStats(cycles.sumOf { it.completedCycles }, cycles.sumOf { it.activeCycles }),
        )
    }
}
