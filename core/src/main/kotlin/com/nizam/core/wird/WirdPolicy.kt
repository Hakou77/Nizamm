package com.nizam.core.wird

import com.nizam.core.rhythm.FocusMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class QuotaProgress(
    val period: WirdPeriod,
    val distinctDays: Int,
    val effectiveTarget: Int,
    val remainingDaysInCycle: Int,
    val isPartialFirstCycle: Boolean,
    val paused: Boolean,
) {
    val isMet: Boolean get() = distinctDays >= effectiveTarget
}

/** Data for the existing focus setup form, never a start command or a signature. */
data class WirdFocusPrefill(val wirdId: String, val label: String, val targetMinutes: Int?)

fun Wird.focusPrefill(): WirdFocusPrefill {
    val timed = (this as? AnchoredWird)?.requirement as? WirdRequirement.Timed
    val target = timed?.minMinutes?.takeIf { it in FocusMode.MIN_TARGET_MINUTES..FocusMode.MAX_TARGET_MINUTES }
    return WirdFocusPrefill(id, name, target)
}

/** Read-only view. Sample the clock once so a single report cannot straddle two different "todays". */
class WirdPolicy(
    val ledger: WirdLedger,
    val zone: ZoneId,
    val now: Instant,
    val hijri: HijriCalendar = HijriCalendar(),
) {
    constructor(
        ledger: WirdLedger,
        zone: ZoneId,
        clock: Clock,
        hijri: HijriCalendar = HijriCalendar(),
    ) : this(ledger, zone, clock.instant(), hijri)

    val today: LocalDate = now.civilDate(zone)

    fun existsOn(wird: Wird, date: LocalDate): Boolean = date >= wird.createdAt.civilDate(zone)

    /** Can also be queried for a future reminder. Does not manufacture an observed day. */
    fun isScheduled(wird: AnchoredWird, date: LocalDate): Boolean =
        existsOn(wird, date) && when (val schedule = wird.schedule) {
            WirdSchedule.Daily -> true
            is WirdSchedule.WeekDays -> date.dayOfWeek in schedule.days
            is WirdSchedule.HijriDays -> hijri.dayOfMonth(date) in schedule.days
        }

    /**
     * An observation, not a forecast. A paused day counts as a paused slot only
     * if the slot would otherwise exist. An off-schedule signature is still visible.
     */
    fun cell(wird: AnchoredWird, date: LocalDate): WirdDayCell {
        require(date <= today) { "future dates have no observed day cell" }
        val signed = ledger.signedActs(wird.id, date)
        val seconds = signed.fold(0L) { total, act -> Math.addExact(total, act.focusSeconds) }
        val measured = when (val requirement = wird.requirement) {
            WirdRequirement.CheckedOnly -> seconds > 0L
            is WirdRequirement.Timed -> seconds >= requirement.minMinutes * 60L
        }
        val declared = signed.any { it.kind == WirdActKind.DECLARED }
        val state = when {
            !isScheduled(wird, date) -> WirdDayState.NOT_SCHEDULED
            ledger.isPaused(wird.id, date) -> WirdDayState.PAUSED
            measured || declared -> WirdDayState.FULFILLED
            date == today -> WirdDayState.PENDING
            else -> WirdDayState.EMPTY
        }
        return WirdDayCell(
            date = date,
            state = state,
            hasExtraAct = signed.isNotEmpty() &&
                (state == WirdDayState.PAUSED || state == WirdDayState.NOT_SCHEDULED),
            totalMeasuredSeconds = seconds,
            fulfilledByDeclared = state == WirdDayState.FULFILLED && !measured && declared,
        )
    }

    /**
     * Counts dates, not sessions, and never supplies per-day quota slots.
     * [on] selects the cycle and the reference date for its remaining days.
     * A preview cannot count evidence dated later than today.
     */
    fun quotaProgress(wird: QuotaWird, on: LocalDate = today): QuotaProgress? {
        val created = wird.createdAt.civilDate(zone)
        if (on < created) return null
        val period = wird.cycle.periodOf(on, hijri)
        val through = minOf(today, on)
        val count = period.dates().count { date ->
            date >= created && date <= through && !ledger.isPaused(wird.id, date) &&
                ledger.signedActs(wird.id, date).isNotEmpty()
        }
        return QuotaProgress(
            period = period,
            distinctDays = count,
            effectiveTarget = minOf(wird.targetCount, period.actualDaysInCycle),
            remainingDaysInCycle = ChronoUnit.DAYS.between(on, period.endInclusive).toInt() + 1,
            isPartialFirstCycle = created > period.start,
            paused = ledger.isPaused(wird.id, on),
        )
    }
}
