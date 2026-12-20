package com.nizam.core.wird

import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerId
import com.nizam.core.rhythm.RhythmPhase
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** [date] belongs to the commitment, even when the alarm fires on the previous evening. */
data class WirdReminderKey(val wirdId: String, val date: LocalDate)

data class WirdOccurrence(val key: WirdReminderKey, val at: Instant)

enum class WirdDelivery { SKIP, SILENT, ORDINARY }

/** Timing and delivery decisions only. PrayerDay is the sole source of prayer instants. */
object WirdReminders {
    private val adhanGuard = Duration.ofMinutes(2)

    private fun checkedDay(date: LocalDate, zone: ZoneId, dayFor: (LocalDate) -> PrayerDay): PrayerDay =
        dayFor(date).also {
            require(it.date == date && it.zone == zone) { "prayer day must match the requested date and zone" }
        }

    /** Requested time before adhan protection. Do not guess a substitute for a missing anchor. */
    fun resolve(
        reminder: WirdReminder,
        targetDate: LocalDate,
        zone: ZoneId,
        dayFor: (LocalDate) -> PrayerDay,
    ): Instant? {
        fun relative(date: LocalDate, id: PrayerId, minutes: Int): Instant? {
            val day = checkedDay(date, zone, dayFor)
            return if (day.has(id)) day.instantOf(id).plusSeconds(minutes * 60L) else null
        }
        return when (reminder) {
            is WirdReminder.AtClock -> targetDate.atTime(reminder.time).atZone(zone).toInstant()
            is WirdReminder.AfterPrayer -> relative(targetDate, reminder.prayerId, reminder.offsetMinutes)
            is WirdReminder.PreviousEvening ->
                relative(targetDate.minusDays(1), reminder.prayerId, reminder.offsetMinutes)
        }
    }

    /**
     * Include neighbouring prayer days: a two-minute guard can cross midnight.
     * At a planned collision use the first whole minute after the protected band.
     */
    private fun outsideAdhan(at: Instant, zone: ZoneId, dayFor: (LocalDate) -> PrayerDay): Instant {
        val civil = at.civilDate(zone)
        val prayers = (-1L..1L).flatMap { delta ->
            val day = checkedDay(civil.plusDays(delta), zone, dayFor)
            PrayerId.five.filter { day.has(it) }.map { day.instantOf(it) }
        }.sorted()
        var candidate = at
        for (prayer in prayers) {
            if (Duration.between(prayer, candidate).abs() <= adhanGuard) {
                candidate = prayer.plusSeconds(180)
            }
        }
        return candidate
    }

    /** Re-resolvable from the key alone after edits, a signature, a pause or a settings change. */
    fun occurrence(
        policy: WirdPolicy,
        key: WirdReminderKey,
        dayFor: (LocalDate) -> PrayerDay,
    ): WirdOccurrence? {
        val wird = policy.ledger.commitment(key.wirdId) ?: return null
        val date = key.date
        if (!policy.existsOn(wird, date) || policy.ledger.isPaused(wird.id, date)) return null

        val reminder: WirdReminder
        val cycleEnd: LocalDate?
        when (wird) {
            is AnchoredWird -> {
                if (!wird.notify || !policy.isScheduled(wird, date)) return null
                if (date <= policy.today && policy.cell(wird, date).state == WirdDayState.FULFILLED) return null
                reminder = wird.reminder ?: return null
                cycleEnd = null
            }
            is QuotaWird -> {
                val spec = wird.cycleEndReminder ?: return null
                cycleEnd = wird.cycle.periodOf(date, policy.hijri).endInclusive
                if (policy.today > cycleEnd || date != cycleEnd.minusDays(spec.daysBeforeEnd - 1L)) return null
                val progress = policy.quotaProgress(wird, maxOf(date, policy.today)) ?: return null
                if (progress.isMet) return null
                reminder = spec.at
            }
        }

        val requested = resolve(reminder, date, policy.zone, dayFor) ?: return null
        if (requested < wird.createdAt) return null
        val fire = outsideAdhan(requested, policy.zone, dayFor)
        val fireDate = fire.civilDate(policy.zone)
        if (policy.ledger.isPaused(wird.id, fireDate) || (cycleEnd != null && fireDate > cycleEnd)) return null
        return WirdOccurrence(key, fire)
    }

    /** Rolling window of actual fire times. A reboot never replays the past part of the window. */
    fun upcoming(
        policy: WirdPolicy,
        through: LocalDate,
        delivered: Set<WirdReminderKey>,
        dayFor: (LocalDate) -> PrayerDay,
    ): List<WirdOccurrence> {
        require(through >= policy.today) { "alarm window ends before today" }
        val until = through.plusDays(1).atStartOfDay(policy.zone).toInstant()
        val result = mutableListOf<WirdOccurrence>()
        // The nominal date may differ from the fire date (night anchor, offset, previous evening).
        var date = policy.today.minusDays(2)
        val last = through.plusDays(2)
        while (date <= last) {
            for (wird in policy.ledger.commitments) {
                val key = WirdReminderKey(wird.id, date)
                if (key in delivered) continue
                val event = occurrence(policy, key, dayFor) ?: continue
                if (event.at >= policy.now && event.at < until) result += event
            }
            date = date.plusDays(1)
        }
        return result.sortedWith(compareBy<WirdOccurrence> { it.at }.thenBy { it.key.wirdId }.thenBy { it.key.date })
    }

    /**
     * Recheck the current snapshot and the actual delivery time, not just the
     * originally planned minute. The executor must also claim the key atomically
     * before posting. A late broadcast colliding with an adhan is not posted.
     */
    fun delivery(
        policy: WirdPolicy,
        event: WirdOccurrence,
        alreadyDelivered: Boolean,
        phase: RhythmPhase?,
        dayFor: (LocalDate) -> PrayerDay,
    ): WirdDelivery {
        if (alreadyDelivered || policy.now < event.at || policy.today != event.at.civilDate(policy.zone)) {
            return WirdDelivery.SKIP
        }
        if (occurrence(policy, event.key, dayFor) != event) return WirdDelivery.SKIP
        if (outsideAdhan(policy.now, policy.zone, dayFor) != policy.now) return WirdDelivery.SKIP
        return if (phase == RhythmPhase.FOCUS) WirdDelivery.SILENT else WirdDelivery.ORDINARY
    }
}
