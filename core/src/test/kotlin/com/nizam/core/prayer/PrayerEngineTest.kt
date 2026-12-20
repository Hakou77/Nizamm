package com.nizam.core.prayer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.assertThrows

class PrayerEngineTest {

    private val zone = ZoneId.of("Africa/Algiers")
    private val settings = PrayerSettings()
    private val engine = PrayerEngine(
        settings,
        Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), zone),
    )

    @Test
    fun `all anchors resolved and strictly ordered for a winter day`() {
        val day = engine.day(LocalDate.of(2026, 12, 16))
        val anchors = day.anchors()
        assertEquals(8, anchors.size)
        anchors.zipWithNext().forEach { (a, b) ->
            assertTrue(a.at.isBefore(b.at), "${a.id} must precede ${b.id}")
        }
        PrayerId.five.forEach { assertTrue(day.has(it)) }
    }

    @Test
    fun `Algerian winter times are sane for Tizi Ouzou`() {
        val day = engine.day(LocalDate.of(2026, 12, 16))
        val fajr = day.at(PrayerId.FAJR).toLocalTime()
        val dhuhr = day.at(PrayerId.DHUHR).toLocalTime()
        val maghrib = day.at(PrayerId.MAGHRIB).toLocalTime()
        // Coarse but non-trivial assertions: solar noon near 12:39 (lon 4.05, UTC+1),
        // Fajr at 18 degrees in December -> ~06:1x, Maghrib mirrors sunrise.
        assertTrue(fajr.hour in 5..6, "fajr was $fajr")
        assertTrue(dhuhr.hour == 12 && dhuhr.minute in 20..59, "dhuhr was $dhuhr")
        assertTrue(maghrib.hour == 17, "maghrib was $maghrib")
    }

    @Test
    fun `hanafi asr is later than shafi asr`() {
        val shafi = PrayerEngine(settings.copy(madhab = MadhabChoice.SHAFI))
            .day(LocalDate.of(2026, 12, 16)).at(PrayerId.ASR)
        val hanafi = PrayerEngine(settings.copy(madhab = MadhabChoice.HANAFI))
            .day(LocalDate.of(2026, 12, 16)).at(PrayerId.ASR)
        assertTrue(hanafi.isAfter(shafi))
    }

    @Test
    fun `manual offsets shift only their own anchor`() {
        val base = PrayerEngine(settings).day(LocalDate.of(2026, 12, 16))
        val shiftedSettings = settings.withOffset(PrayerId.FAJR, -7).withOffset(PrayerId.ISHA, 5)
        val shifted = PrayerEngine(shiftedSettings).day(LocalDate.of(2026, 12, 16))

        assertEquals(
            base.instantOf(PrayerId.FAJR).minusSeconds(7 * 60),
            shifted.instantOf(PrayerId.FAJR),
        )
        assertEquals(
            base.instantOf(PrayerId.ISHA).plusSeconds(5 * 60),
            shifted.instantOf(PrayerId.ISHA),
        )
        assertEquals(base.instantOf(PrayerId.DHUHR), shifted.instantOf(PrayerId.DHUHR))
    }

    @Test
    fun `offsets are bounded`() {
        assertThrows(IllegalArgumentException::class.java) { PrayerSettings().withOffset(PrayerId.FAJR, 90) }
    }

    @Test
    fun `next prayer and remaining time are correct`() {
        val day = engine.day(LocalDate.of(2026, 12, 16))
        val justAfterDhuhr = day.instantOf(PrayerId.DHUHR).plusSeconds(60)
        assertEquals(PrayerId.ASR, day.nextPrayer(justAfterDhuhr)!!.id)
        val status = engine.prayerStatus(justAfterDhuhr)
        assertEquals(PrayerId.DHUHR, status.current!!.id)
        assertEquals(PrayerId.ASR, status.next!!.id)
        assertNotNull(status.gap)
        assertEquals(PrayerId.DHUHR, status.gap!!.from.id)
        assertEquals(PrayerId.ASR, status.gap!!.to.id)
    }

    @Test
    fun `no prayer is reported before fajr of the same day`() {
        val day = engine.day(LocalDate.of(2026, 12, 16))
        val beforeFajr = day.instantOf(PrayerId.FAJR).minusSeconds(3600)
        assertEquals(PrayerId.FAJR, day.nextPrayer(beforeFajr)!!.id)
    }

    @Test
    fun `gaps partition the visible day and never overlap`() {
        val day = engine.day(LocalDate.of(2026, 12, 21))
        val gaps = day.gaps()
        assertEquals(day.anchors().size - 1, gaps.size)
        gaps.forEach { assertTrue(it.duration.toMinutes() > 0) }
        gaps.zipWithNext().forEach { (a, b) -> assertEquals(a.to.at, b.from.at) }
    }

    @Test
    fun `midnight and last third are consistent with the night split`() {
        val day = engine.day(LocalDate.of(2026, 12, 16))
        val maghrib = day.instantOf(PrayerId.MAGHRIB)
        val fajr = day.instantOf(PrayerId.FAJR)
        val midnight = day.instantOf(PrayerId.MIDNIGHT)
        val lastThird = day.instantOf(PrayerId.LAST_THIRD)
        // Night = maghrib -> next fajr (~12h48m in December); midnight is its midpoint,
        // the last third starts 2/3 of the way through the night.
        val nextFajr = fajr.plusSeconds(24 * 3600)
        val nightSeconds = nextFajr.epochSecond - maghrib.epochSecond
        val midnightOffset = midnight.epochSecond - maghrib.epochSecond
        assertTrue(kotlin.math.abs(midnightOffset - nightSeconds / 2) < 120)
        assertTrue(lastThird.isAfter(midnight))
    }

    @Test
    fun `toggling derived anchors hides them from the timeline`() {
        val minimal = PrayerEngine(
            settings.copy(showMidnight = false, showQiyam = false),
        ).day(LocalDate.of(2026, 12, 16))
        assertEquals(6, minimal.anchors().size) // 5 prayers + sunrise
        assertFalse(minimal.anchors().any { it.id == PrayerId.MIDNIGHT })
    }

    @Test
    fun `engine is deterministic and cached per date`() {
        val a = engine.day(LocalDate.of(2026, 12, 16))
        val b = engine.day(LocalDate.of(2026, 12, 16))
        assertTrue(a === b, "per-date cache should return the same instance")
    }

    @Test
    fun `custom method uses the custom angles while other methods ignore them`() {
        val date = LocalDate.of(2026, 12, 16)
        val custom = PrayerEngine(
            settings.copy(method = PrayerMethod.CUSTOM, customFajrAngle = 15.0, customIshaAngle = 15.0),
        ).day(date)
        val isna = PrayerEngine(settings.copy(method = PrayerMethod.NORTH_AMERICA)).day(date)
        val algeria = engine.day(date)

        assertEquals(isna.instantOf(PrayerId.FAJR), custom.instantOf(PrayerId.FAJR))
        assertEquals(isna.instantOf(PrayerId.ISHA), custom.instantOf(PrayerId.ISHA))
        // 15 degrees is a lower Fajr angle than the Algerian 18 -> later Fajr.
        assertTrue(custom.instantOf(PrayerId.FAJR).isAfter(algeria.instantOf(PrayerId.FAJR)))

        // Custom angles may be stored while another method is active, and must not leak into it.
        val algeriaWithStoredCustomAngles = PrayerEngine(
            settings.copy(customFajrAngle = 15.0, customIshaAngle = 15.0),
        ).day(date)
        assertEquals(algeria.instantOf(PrayerId.FAJR), algeriaWithStoredCustomAngles.instantOf(PrayerId.FAJR))
        assertEquals(algeria.instantOf(PrayerId.ISHA), algeriaWithStoredCustomAngles.instantOf(PrayerId.ISHA))
    }

    @Test
    fun `location moves solar noon in the expected direction`() {
        val date = LocalDate.of(2026, 12, 16)
        val tizi = engine.day(date).instantOf(PrayerId.DHUHR)
        val tamanrasset = PrayerEngine(
            PrayerSettings(latitude = 22.785, longitude = 5.5228),
        ).day(date).instantOf(PrayerId.DHUHR)

        // Tamanrasset is ~1.5 degrees east of Tizi Ouzou -> solar noon ~6 minutes earlier.
        assertTrue(tamanrasset.isBefore(tizi), "eastern longitude must have earlier solar noon")
        val diffMinutes = java.time.Duration.between(tamanrasset, tizi).toMinutes()
        assertTrue(diffMinutes in 4..8, "expected about 6 minutes, got $diffMinutes")
    }

    @Test
    fun `returning an offset to zero removes it from the settings`() {
        val cleared = settings.withOffset(PrayerId.FAJR, -7).withOffset(PrayerId.FAJR, 0)
        assertTrue(cleared.manualOffsetsMinutes.isEmpty())
        assertEquals(settings, cleared)
    }

    @Test
    fun `high latitude rule is applied to the calculation`() {
        val london = PrayerSettings(
            latitude = 51.5074,
            longitude = -0.1278,
            timeZone = ZoneId.of("Europe/London"),
        )
        val summer = LocalDate.of(2026, 6, 21)
        val seventh = PrayerEngine(london.copy(highLatitudeRule = HighLatRule.SEVENTH_OF_THE_NIGHT)).day(summer)
        val middle = PrayerEngine(london.copy(highLatitudeRule = HighLatRule.MIDDLE_OF_THE_NIGHT)).day(summer)
        assertFalse(
            seventh.instantOf(PrayerId.FAJR) == middle.instantOf(PrayerId.FAJR),
            "different high-latitude rules must produce different Fajr times at 51 degrees north",
        )
    }

    @Test
    fun `settings reject out-of-range coordinates and custom angles`() {
        assertThrows(IllegalArgumentException::class.java) { PrayerSettings(latitude = 95.0) }
        assertThrows(IllegalArgumentException::class.java) { PrayerSettings(longitude = 181.0) }
        assertThrows(IllegalArgumentException::class.java) { PrayerSettings(customFajrAngle = 5.0) }
        assertThrows(IllegalArgumentException::class.java) { PrayerSettings(customIshaAngle = 25.0) }
        assertThrows(IllegalArgumentException::class.java) { PrayerSettings(preAdhanMinutes = 90) }
    }
}
