package com.nizam.core.energy

import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerId
import com.nizam.core.prayer.PrayerSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Option E — the energy profile is user-editable and prayer-anchored.
 * These tests pin both properties: windows move with the prayer times (including
 * manual offsets) and the editor's values are validated in :core, not in the UI.
 */
class EnergyProfileTest {

    private val zone = ZoneId.of("Africa/Algiers")
    private val settings = PrayerSettings()
    private val date = LocalDate.of(2026, 12, 16)
    private val day: PrayerDay = PrayerEngine(settings).day(date)

    @Test
    fun `a window anchored after a prayer moves with that prayer's manual offset`() {
        val profile = EnergyProfile(
            listOf(
                EnergyWindowSpec(
                    anchor = EnergyAnchor.AfterPrayer(PrayerId.FAJR, 45),
                    durationMinutes = 60,
                    energy = Energy.HIGH,
                    labelAr = "ذروة الصباح",
                    labelEn = "Morning peak",
                ),
            ),
        )
        val shiftedSettings = settings.withOffset(PrayerId.FAJR, -10)
        val shiftedDay = PrayerEngine(shiftedSettings).day(date)

        val baseStart = profile.resolve(day).single().start
        val shiftedStart = profile.resolve(shiftedDay).single().start

        assertEquals(day.instantOf(PrayerId.FAJR).plusSeconds(45 * 60), baseStart)
        assertEquals(shiftedDay.instantOf(PrayerId.FAJR).plusSeconds(45 * 60), shiftedStart)
        assertEquals(baseStart.minusSeconds(10 * 60), shiftedStart)
    }

    @Test
    fun `a clock window resolves in the prayer day's time zone`() {
        val profile = EnergyProfile(
            listOf(
                EnergyWindowSpec(
                    anchor = EnergyAnchor.Clock(LocalTime.of(13, 0)),
                    durationMinutes = 120,
                    energy = Energy.LOW,
                    labelAr = "هبوط ما بعد الظهر",
                    labelEn = "Afternoon dip",
                ),
            ),
        )
        val resolved = profile.resolve(day).single()
        assertEquals(date.atTime(13, 0).atZone(zone).toInstant(), resolved.start)
        assertEquals(120L, java.time.Duration.between(resolved.start, resolved.end).toMinutes())
        assertEquals(Energy.LOW, profile.energyAt(day, resolved.start.plusSeconds(60)))
    }

    @Test
    fun `editing the window list changes what the profile reports`() {
        val base = EnergyProfile.default()
        val insideMorningPeak = day.instantOf(PrayerId.FAJR).plusSeconds((45 + 1) * 60L)
        assertEquals(Energy.HIGH, base.energyAt(day, insideMorningPeak))

        val edited = base.copy(windows = base.windows.filterNot { it.labelEn == "Morning peak" })
        assertNull(edited.energyAt(day, insideMorningPeak))
        assertTrue(edited.resolve(day).none { it.labelEn == "Morning peak" })
    }

    @Test
    fun `windows and prayer offsets are validated in core`() {
        assertThrows(IllegalArgumentException::class.java) {
            EnergyWindowSpec(EnergyAnchor.Clock(LocalTime.of(8, 0)), 0, Energy.HIGH, "x", "x")
        }
        assertThrows(IllegalArgumentException::class.java) {
            EnergyWindowSpec(EnergyAnchor.Clock(LocalTime.of(8, 0)), 1441, Energy.HIGH, "x", "x")
        }
        assertThrows(IllegalArgumentException::class.java) {
            EnergyWindowSpec(EnergyAnchor.Clock(LocalTime.of(8, 0)), 60, Energy.HIGH, "  ", "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            EnergyAnchor.AfterPrayer(PrayerId.FAJR, 721)
        }
        assertThrows(IllegalArgumentException::class.java) {
            EnergyAnchor.AfterPrayer(PrayerId.FAJR, -721)
        }
    }

    @Test
    fun `summer isha plus 120 crosses midnight into the next local day honestly`() {
        val summerDate = LocalDate.of(2026, 6, 21)
        val summerDay = PrayerEngine(settings).day(summerDate)
        val windDown = EnergyProfile.default().resolve(summerDay)
            .single { it.labelEn == "Night wind-down" }
        val ishaPlus120 = summerDay.instantOf(PrayerId.ISHA).plusSeconds(120 * 60L)
        assertEquals(ishaPlus120, windDown.start)
        assertTrue(
            windDown.end.atZone(zone).toLocalDate().isAfter(summerDate),
            "Night wind-down end should cross midnight in Algiers summer (start=${windDown.start.atZone(zone)}, end=${windDown.end.atZone(zone)})",
        )
        assertEquals(
            150L,
            java.time.Duration.between(windDown.start, windDown.end).toMinutes(),
        )
    }
}
