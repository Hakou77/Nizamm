package com.nizam.core.energy

import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerId
import com.nizam.core.prayer.PrayerSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * The contract under test: warnings only, never a move.
 */
class BlockValidatorTest {

    private val settings = PrayerSettings()
    private val day = PrayerEngine(settings).day(LocalDate.of(2026, 12, 16))
    private val profile = EnergyProfile.default()

    private fun block(from: Int, to: Int, kind: BlockKind = BlockKind.DEEP_WORK) =
        DayBlock("b1", day.date, kind, "", from, to)

    private fun task(energy: Energy, estimate: Int? = 50) =
        TaskEnergyView("t1", energy, estimate, "b1")

    private fun minutes(h: Int, m: Int) = h * 60 + m

    @Test
    fun `high energy task inside a low energy window is flagged`() {
        val warnings = BlockValidator.validate(
            task(Energy.HIGH),
            block(minutes(13, 45), minutes(14, 45)),
            profile, day,
        )
        assertTrue(warnings.any { it.code == "ENERGY_MISMATCH_HARD" })
        assertTrue(warnings.any { it.code == "DEEP_WORK_IN_DIP" })
    }

    @Test
    fun `high energy task in a high energy window is clean`() {
        // After Fajr + 45 the default profile declares a HIGH window.
        val fajrMinute = day.at(PrayerId.FAJR).toLocalTime().let { it.hour * 60 + it.minute }
        val warnings = BlockValidator.validate(
            task(Energy.HIGH),
            block(fajrMinute + 60, fajrMinute + 110),
            profile, day,
        ).filter { it.code == "ENERGY_MISMATCH_HARD" || it.code == "ENERGY_MISMATCH_SOFT" }
        assertTrue(warnings.isEmpty(), "unexpected energy warnings: $warnings")
    }

    @Test
    fun `low energy task in a high energy window is only informational`() {
        val fajrMinute = day.at(PrayerId.FAJR).toLocalTime().let { it.hour * 60 + it.minute }
        val warnings = BlockValidator.validate(
            task(Energy.LOW, estimate = 30),
            block(fajrMinute + 60, fajrMinute + 90),
            profile, day,
        )
        val soft = warnings.single { it.code == "ENERGY_MISMATCH_SOFT" }
        assertEquals(WarningSeverity.INFO, soft.severity)
    }

    @Test
    fun `a block overlapping a prayer is a blocking warning`() {
        val dhuhr = day.at(PrayerId.DHUHR).toLocalTime().let { it.hour * 60 + it.minute }
        val warnings = BlockValidator.validate(
            task(Energy.MEDIUM),
            block(dhuhr - 10, dhuhr + 40),
            profile, day,
        )
        val hit = warnings.single { it.code == "BLOCK_OVERLAPS_PRAYER" }
        assertEquals(WarningSeverity.BLOCK, hit.severity)
    }

    @Test
    fun `overloaded block is flagged against the sum of estimates`() {
        val warnings = BlockValidator.validate(
            task(Energy.HIGH, estimate = 60),
            block(minutes(8, 0), minutes(9, 0)),
            profile, day,
            siblingTasks = listOf(TaskEnergyView("t0", Energy.HIGH, 45, "b1")),
        )
        assertTrue(warnings.any { it.code == "BLOCK_OVERLOADED" })
    }

    @Test
    fun `a block longer than the ultradian cap is flagged at planning time`() {
        val warnings = BlockValidator.validate(
            task(Energy.HIGH),
            block(minutes(8, 0), minutes(11, 0)),
            profile, day,
        )
        assertTrue(warnings.any { it.code == "BLOCK_LONGER_THAN_ULTRADIAN_CAP" })
    }

    @Test
    fun `missing estimate is surfaced as information not as an error`() {
        val warnings = BlockValidator.validate(
            task(Energy.MEDIUM, estimate = null),
            block(minutes(8, 0), minutes(9, 0)),
            profile, day,
        )
        assertEquals(WarningSeverity.INFO, warnings.single { it.code == "NO_ESTIMATE" }.severity)
    }

    @Test
    fun `validation never mutates the placement`() {
        val b = block(minutes(13, 45), minutes(14, 45))
        val t = task(Energy.HIGH)
        val before = b.copy()
        BlockValidator.validate(t, b, profile, day)
        assertEquals(before, b, "the validator must not touch the block")
        assertEquals("b1", t.blockId, "the validator must not move the task")
        assertEquals(minutes(13, 45), b.startMinuteOfDay)
    }

    @Test
    fun `energy profile resolves relative to prayer times not to fixed clock times`() {
        val winter = PrayerEngine(settings).day(LocalDate.of(2026, 12, 16))
        val summer = PrayerEngine(settings).day(LocalDate.of(2026, 6, 21))
        val winterWindows = profile.resolve(winter)
        val summerWindows = profile.resolve(summer)
        val winterFajrPeak = winterWindows.first { it.labelEn == "Morning peak" }
        val summerFajrPeak = summerWindows.first { it.labelEn == "Morning peak" }
        assertEquals(winter.instantOf(PrayerId.FAJR).plusSeconds(45 * 60), winterFajrPeak.start)
        assertEquals(summer.instantOf(PrayerId.FAJR).plusSeconds(45 * 60), summerFajrPeak.start)
        assertTrue(summerFajrPeak.start.isBefore(winterFajrPeak.start))
    }

    @Test
    fun `undefined parts of the day return no energy instead of a guess`() {
        val empty = EnergyProfile(emptyList())
        assertFalse(empty.resolve(day).isNotEmpty())
        assertEquals(null, empty.energyAt(day, day.instantOf(PrayerId.ASR)))
    }

    @Test
    fun `block strictly crossing an adhan emits CROSSES_ADHAN read-only warning`() {
        val asr = day.at(PrayerId.ASR).toLocalTime().let { it.hour * 60 + it.minute }
        val b = block(asr - 20, asr + 20)
        val warnings = BlockValidator.validateBlock(b, day)
        val crosses = warnings.single { it.code == "CROSSES_ADHAN" }
        assertEquals(WarningSeverity.WARN, crosses.severity)
        assertTrue(crosses.messageAr.contains("العصر"))
        // Does not mutate block bounds.
        assertEquals(asr - 20, b.startMinuteOfDay)
        assertEquals(asr + 20, b.endMinuteOfDay)
    }

    @Test
    fun `block ending exactly at adhan or starting at adhan does not emit CROSSES_ADHAN`() {
        val asr = day.at(PrayerId.ASR).toLocalTime().let { it.hour * 60 + it.minute }
        assertTrue(BlockValidator.validateBlock(block(asr - 60, asr), day).none { it.code == "CROSSES_ADHAN" })
        assertTrue(BlockValidator.validateBlock(block(asr, asr + 40), day).none { it.code == "CROSSES_ADHAN" })
    }
}
