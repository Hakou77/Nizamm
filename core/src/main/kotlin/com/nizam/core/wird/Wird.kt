package com.nizam.core.wird

import com.nizam.core.data.Ids
import com.nizam.core.data.SessionRecord
import com.nizam.core.prayer.PrayerId
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A user-authored commitment. Neither variant creates a task or a timeline entry. */
sealed interface Wird {
    val id: String
    val name: String
    val createdAt: Instant
    val position: Int
}

private fun validateHeader(id: String, name: String, position: Int) {
    require(id.isNotBlank()) { "commitment id required" }
    require(name.isNotBlank()) { "commitment name required" }
    require(position >= 0) { "commitment position cannot be negative" }
}

data class AnchoredWird(
    override val id: String = Ids.new(),
    override val name: String,
    val schedule: WirdSchedule,
    val requirement: WirdRequirement,
    val reminder: WirdReminder? = null,
    val notify: Boolean = false,
    override val createdAt: Instant,
    override val position: Int = 0,
) : Wird {
    init {
        validateHeader(id, name, position)
        require(!notify || reminder != null) { "an enabled reminder needs an explicit time" }
    }
}

data class QuotaWird(
    override val id: String = Ids.new(),
    override val name: String,
    val targetCount: Int,
    val cycle: WirdCycle,
    val cycleEndReminder: CycleEndReminder? = null,
    override val createdAt: Instant,
    override val position: Int = 0,
) : Wird {
    init {
        validateHeader(id, name, position)
        require(targetCount in 1..cycle.maxDays) { "quota target must be in 1..${cycle.maxDays}" }
    }
}

sealed interface WirdSchedule {
    data object Daily : WirdSchedule

    data class WeekDays(val days: Set<DayOfWeek>) : WirdSchedule {
        init {
            require(days.isNotEmpty()) { "choose at least one weekday" }
        }
    }

    data class HijriDays(val days: Set<Int>) : WirdSchedule {
        init {
            require(days.isNotEmpty() && days.all { it in 1..30 }) {
                "choose one or more Hijri days in 1..30"
            }
        }
    }
}

sealed interface WirdRequirement {
    data object CheckedOnly : WirdRequirement

    data class Timed(val minMinutes: Int) : WirdRequirement {
        init {
            require(minMinutes in 1..120) { "timed minimum must be in 1..120 minutes" }
        }
    }
}

sealed interface WirdReminder {
    data class AtClock(val time: LocalTime) : WirdReminder

    data class AfterPrayer(val prayerId: PrayerId, val offsetMinutes: Int = 0) : WirdReminder {
        init {
            require(offsetMinutes in -720..720) { "prayer offset must be in -720..720 minutes" }
        }
    }

    data class PreviousEvening(val prayerId: PrayerId, val offsetMinutes: Int = 0) : WirdReminder {
        init {
            require(prayerId == PrayerId.MAGHRIB || prayerId == PrayerId.ISHA) {
                "previous evening needs Maghrib or Isha"
            }
            require(offsetMinutes in 0..180) { "evening offset must be in 0..180 minutes" }
        }
    }
}

enum class WirdCycle(val maxDays: Int) {
    WEEK_SAT(7),
    MONTH_GREGORIAN(31),
    MONTH_HIJRI(30),
}

data class CycleEndReminder(val daysBeforeEnd: Int, val at: WirdReminder) {
    init {
        require(daysBeforeEnd in 1..7) { "cycle reminder must be in the final 1..7 days" }
    }
}

/** Both endpoints are inclusive. A null endpoint means the pause is still open. */
data class WirdPause(
    val id: String = Ids.new(),
    val commitmentId: String,
    val fromDate: LocalDate,
    val toDate: LocalDate? = null,
) {
    init {
        require(id.isNotBlank() && commitmentId.isNotBlank()) { "pause and commitment ids required" }
        require(toDate == null || toDate >= fromDate) { "pause ends before it starts" }
    }

    operator fun contains(date: LocalDate): Boolean =
        date >= fromDate && (toDate == null || date <= toDate)

    /** On an explicit resume, update this row, or delete it if no paused day elapsed. */
    fun resumedOn(today: LocalDate): WirdPause? = when {
        toDate != null && toDate < today -> this
        fromDate >= today -> null
        else -> copy(toDate = today.minusDays(1))
    }
}

enum class WirdActKind { MEASURED, DECLARED }

/** [date] is a stored civil date, not a projection recalculated from [at] on every read. */
data class WirdAct(
    val id: String = Ids.new(),
    val date: LocalDate,
    val at: Instant,
    val kind: WirdActKind,
    val focusSeconds: Long,
    val sessionId: String? = null,
    val note: String? = null,
) {
    init {
        require(id.isNotBlank()) { "act id required" }
        require(sessionId == null || sessionId.isNotBlank()) { "session id cannot be blank" }
        when (kind) {
            WirdActKind.MEASURED -> require(focusSeconds > 0L) { "measurement needs positive focus seconds" }
            WirdActKind.DECLARED -> require(focusSeconds == 0L) { "a declaration has no focus seconds" }
        }
    }

    companion object {
        /** A finished session is evidence of time, not of an intention. No credit is created here. */
        fun fromSession(session: SessionRecord, zone: ZoneId): WirdAct? {
            require(session.focusSeconds >= 0L) { "negative session focus seconds" }
            if (session.focusSeconds == 0L) return null
            return WirdAct(
                id = "session-${session.id}",
                date = session.endedAt.civilDate(zone),
                at = session.endedAt,
                kind = WirdActKind.MEASURED,
                focusSeconds = session.focusSeconds,
                sessionId = session.id,
                note = session.label,
            )
        }

        fun declared(at: Instant, zone: ZoneId, note: String? = null, id: String = Ids.new()): WirdAct =
            WirdAct(id, at.civilDate(zone), at, WirdActKind.DECLARED, 0L, note = note)
    }
}

/** The only association that gives an act meaning for a particular commitment. */
data class WirdCredit(val actId: String, val commitmentId: String, val intendedAt: Instant) {
    init {
        require(actId.isNotBlank() && commitmentId.isNotBlank()) { "credit needs both ids" }
    }
}

enum class WirdDayState { FULFILLED, PENDING, EMPTY, PAUSED, NOT_SCHEDULED }

data class WirdDayCell(
    val date: LocalDate,
    val state: WirdDayState,
    val hasExtraAct: Boolean,
    val totalMeasuredSeconds: Long,
    val fulfilledByDeclared: Boolean,
)
