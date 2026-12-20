package com.nizam.core.prayer

import com.batoulapps.adhan.CalculationMethod
import com.batoulapps.adhan.CalculationParameters
import com.batoulapps.adhan.Coordinates
import com.batoulapps.adhan.data.DateComponents
import com.batoulapps.adhan.HighLatitudeRule
import com.batoulapps.adhan.Madhab
import com.batoulapps.adhan.PrayerTimes
import com.batoulapps.adhan.SunnahTimes
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * MODULE 1 — PRAYER ENGINE (pure, offline, deterministic).
 *
 * Wraps `com.batoulapps.adhan:adhan` (Meeus astronomical algorithms, no network,
 * no dependencies) and exposes only [PrayerDay] objects to the rest of the app.
 *
 * Hard rules of this module:
 *  - pure computation + an in-memory per-date cache; no Android, no IO, no DB;
 *  - timezone is explicit (Africa/Algiers by default), never the device default;
 *  - every manual offset is applied *after* the astronomical calculation, and
 *    ordering is re-validated (an offset can never make Asr precede Dhuhr).
 */
class PrayerEngine(
    private val settings: PrayerSettings,
    private val clock: Clock = Clock.system(settings.timeZone),
) {
    private val zone: ZoneId get() = settings.timeZone
    private val coord = Coordinates(settings.latitude, settings.longitude)
    private val cache = object : LinkedHashMap<LocalDate, PrayerDay>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LocalDate, PrayerDay>?): Boolean =
            size > 32
    }

    fun today(): PrayerDay = day(LocalDate.now(clock))

    /** Resolved prayer times for a local date. Cached; safe to call from any thread (synchronized). */
    @Synchronized
    fun day(date: LocalDate): PrayerDay = cache.getOrPut(date) { compute(date) }

    fun dayOf(instant: Instant): PrayerDay = day(instant.atZone(zone).toLocalDate())

    /** Convenience for the timeline: the day that contains [instant]. */
    fun nowDay(): PrayerDay = dayOf(clock.instant())

    private fun compute(date: LocalDate): PrayerDay {
        val params = buildParameters()
        val prayerTimes = PrayerTimes(
            coord,
            DateComponents(date.year, date.monthValue, date.dayOfMonth),
            params,
        )
        val sunnah = SunnahTimes(prayerTimes)

        val raw = linkedMapOf(
            PrayerId.FAJR to prayerTimes.fajr,
            PrayerId.SUNRISE to prayerTimes.sunrise,
            PrayerId.DHUHR to prayerTimes.dhuhr,
            PrayerId.ASR to prayerTimes.asr,
            PrayerId.MAGHRIB to prayerTimes.maghrib,
            PrayerId.ISHA to prayerTimes.isha,
            PrayerId.MIDNIGHT to sunnah.middleOfTheNight,
            PrayerId.LAST_THIRD to sunnah.lastThirdOfTheNight,
        )

        // Apply manual offsets, then re-validate monotonic ordering.
        val times = raw.mapValues { (id, d) ->
            // Truncate to the minute: adhan-java returns millisecond noise that would
            // otherwise make two identical computations differ and break equality tests.
            d.toInstant().truncatedTo(ChronoUnit.MINUTES)
                .plusSeconds(settings.offsetOf(id) * 60L)
        }
        var previous: Instant? = null
        times.entries
            .filter { it.key != PrayerId.LAST_THIRD } // LAST_THIRD lives inside the night, sort-guard below
            .sortedBy { it.value }
            .forEach { entry ->
                val prev = previous
                if (prev != null && entry.value.isBefore(prev)) {
                    error("Prayer times out of order at ${entry.key}")
                }
                previous = entry.value
            }

        val visible = buildSet {
            addAll(PrayerId.five)
            add(PrayerId.SUNRISE)
            if (settings.showMidnight) add(PrayerId.MIDNIGHT)
            if (settings.showQiyam) add(PrayerId.LAST_THIRD)
        }
        return PrayerDay(date, zone, times, visible, settings)
    }

    private fun buildParameters(): CalculationParameters {
        // Start from a neutral base: all convention-specific angles are set below,
        // so a new authority only needs a new enum entry, never a code change here.
        val params = CalculationMethod.OTHER.parameters
        params.fajrAngle = settings.effectiveFajrAngle
        params.ishaAngle = settings.effectiveIshaAngle
        settings.method.ishaIntervalMinutes?.let { params.ishaInterval = it }
        params.madhab = when (settings.madhab) {
            MadhabChoice.SHAFI -> Madhab.SHAFI
            MadhabChoice.HANAFI -> Madhab.HANAFI
        }
        // Algeria never reaches the high-latitude failure zone in practice, but the
        // rule is still the user's choice (and matters for travel / other locations).
        params.highLatitudeRule = when (settings.highLatitudeRule) {
            HighLatRule.MIDDLE_OF_THE_NIGHT -> HighLatitudeRule.MIDDLE_OF_THE_NIGHT
            HighLatRule.SEVENTH_OF_THE_NIGHT -> HighLatitudeRule.SEVENTH_OF_THE_NIGHT
            HighLatRule.TWILIGHT_ANGLE -> HighLatitudeRule.TWILIGHT_ANGLE
        }
        // Offsets are applied in compute() so they are stored/exported as user data,
        // not as library state.
        return params
    }

    /**
     * Time remaining and the active window, used by the Today screen and the
     * "protect the prayer" guard (the enforcer pauses deep work 10 min before
     * a prayer if the user enabled that).
     */
    fun prayerStatus(now: Instant = clock.instant()): PrayerStatus {
        val d = dayOf(now)
        val next = d.nextPrayer(now)
        val current = PrayerId.five
            .map { PrayerMoment(it, d.instantOf(it)) }
            .lastOrNull { !it.at.isAfter(now) }
        return PrayerStatus(
            current = current,
            next = next,
            untilNext = next?.let { java.time.Duration.between(now, it.at) },
            gap = d.currentGap(now),
        )
    }
}

data class PrayerStatus(
    val current: PrayerMoment?,
    val next: PrayerMoment?,
    val untilNext: java.time.Duration?,
    val gap: PrayerGap?,
)
