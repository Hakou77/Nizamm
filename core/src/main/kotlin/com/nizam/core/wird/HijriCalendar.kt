package com.nizam.core.wird

import com.nizam.core.planning.WeekPlanner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.chrono.HijrahChronology
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit

fun Instant.civilDate(zone: ZoneId): LocalDate = atZone(zone).toLocalDate()

/**
 * Umm al-Qura, with a user-selected display offset. Positive one means that the
 * displayed Hijri date is one day ahead of the unadjusted date. The inverse
 * subtracts the same offset. Neither operation modifies an act or a pause.
 */
data class HijriCalendar(val hijriDayOffset: Int = 0) {
    init {
        require(hijriDayOffset in -2..2) { "Hijri day offset must be in -2..2" }
    }

    fun toHijri(civil: LocalDate): HijrahDate =
        HijrahChronology.INSTANCE.date(civil.plusDays(hijriDayOffset.toLong()))

    fun dayOfMonth(civil: LocalDate): Int = toHijri(civil).get(ChronoField.DAY_OF_MONTH)

    fun toCivil(hijri: HijrahDate): LocalDate =
        LocalDate.ofEpochDay(hijri.toEpochDay()).minusDays(hijriDayOffset.toLong())

    fun toCivil(year: Int, month: Int, dayOfMonth: Int): LocalDate =
        toCivil(HijrahChronology.INSTANCE.date(year, month, dayOfMonth))
}

/** One whole calendar cycle, including its first and last civil dates. */
data class WirdPeriod(val start: LocalDate, val endInclusive: LocalDate) {
    init {
        require(ChronoUnit.DAYS.between(start, endInclusive) in 0L..30L) {
            "a wird cycle must contain 1..31 civil days"
        }
    }

    val actualDaysInCycle: Int get() = ChronoUnit.DAYS.between(start, endInclusive).toInt() + 1

    fun dates(): Sequence<LocalDate> =
        (0 until actualDaysInCycle).asSequence().map { start.plusDays(it.toLong()) }
}

fun WirdCycle.periodOf(date: LocalDate, calendar: HijriCalendar): WirdPeriod = when (this) {
    WirdCycle.WEEK_SAT -> {
        val week = WeekPlanner.weekOf(date)
        WirdPeriod(week.first(), week.last())
    }
    WirdCycle.MONTH_GREGORIAN -> WirdPeriod(date.withDayOfMonth(1), date.withDayOfMonth(date.lengthOfMonth()))
    WirdCycle.MONTH_HIJRI -> {
        val hijri = calendar.toHijri(date)
        val start = date.minusDays(hijri.get(ChronoField.DAY_OF_MONTH) - 1L)
        WirdPeriod(start, start.plusDays(hijri.lengthOfMonth() - 1L))
    }
}
