package com.nizam.core.charging

import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerId
import com.nizam.core.prayer.PrayerSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class ChargingModeTest {

    private val settings = PrayerSettings()
    private val day = PrayerEngine(settings).day(LocalDate.of(2026, 12, 16))
    private val fajr = day.instantOf(PrayerId.FAJR)
    private fun at(minAfterFajr: Long): Instant = fajr.plusSeconds(minAfterFajr * 60)

    @Test
    fun `window starts at fajr and lasts the configured 30-45 minutes`() {
        val c = ChargingModeController()
        val w = c.windowFor(day)
        assertEquals(fajr, w.start)
        assertEquals(Duration.ofMinutes(40), w.duration)
        assertThrows(IllegalArgumentException::class.java) {
            ChargingPolicy(durationMinutes = 20)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChargingPolicy(durationMinutes = 90)
        }
    }

    @Test
    fun `distracting apps are blocked inside the window`() {
        val c = ChargingModeController()
        listOf("com.instagram.android", "com.zhiliaoapp.musically", "com.google.android.youtube")
            .forEach { pkg ->
                val decision = c.evaluate(pkg, day, at(10))
                assertTrue(decision is AppDecision.Block, "$pkg should be blocked")
            }
    }

    @Test
    fun `an emergency call is always possible even inside the window`() {
        val c = ChargingModeController()
        listOf("com.android.dialer", "com.android.server.telecom", "com.android.emergency")
            .forEach { pkg ->
                assertEquals(AppDecision.Allow, c.evaluate(pkg, day, at(10)), "$pkg must never be blocked")
            }
    }

    @Test
    fun `the app itself and the system UI are never blocked`() {
        val c = ChargingModeController(ownPackageName = "com.nizam.app")
        assertEquals(AppDecision.Allow, c.evaluate("com.nizam.app", day, at(10)))
        assertEquals(AppDecision.Allow, c.evaluate("com.android.systemui", day, at(10)))
    }

    @Test
    fun `outside the window everything is allowed`() {
        val c = ChargingModeController()
        assertEquals(AppDecision.Allow, c.evaluate("com.instagram.android", day, at(45)))
        assertEquals(AppDecision.Allow, c.evaluate("com.instagram.android", day, at(-5)))
    }

    @Test
    fun `disabling the lock disables the blocking but keeps the window`() {
        val c = ChargingModeController(ChargingPolicy(hardLock = false))
        assertEquals(AppDecision.Allow, c.evaluate("com.instagram.android", day, at(10)))
        assertEquals(ChargingStatus.DISABLED, c.status(day, at(10)))
    }

    @Test
    fun `status moves from upcoming to active to finished`() {
        val c = ChargingModeController()
        assertEquals(ChargingStatus.UPCOMING, c.status(day, at(-10)))
        assertEquals(ChargingStatus.ACTIVE, c.status(day, at(1)))
        assertEquals(ChargingStatus.FINISHED, c.status(day, at(41)))
    }

    @Test
    fun `escaping the lock requires a full 10 second hold`() {
        val c = ChargingModeController(ChargingPolicy(escapeHold = Duration.ofSeconds(10)))
        val press = at(10)
        c.beginEscape(press)
        assertFalse(c.confirmEscape(press.plusSeconds(5)))
        assertEquals(0.5, c.escapeHoldProgress(press.plusSeconds(5)), 0.01)
        c.beginEscape(press.plusSeconds(5)) // repeated presses must not restart the timer
        assertTrue(c.confirmEscape(press.plusSeconds(10)))
        assertFalse(c.confirmEscape(press.plusSeconds(11)), "escape is single-use")
    }

    @Test
    fun `cancelling the escape resets the hold`() {
        val c = ChargingModeController()
        c.beginEscape(at(10))
        c.cancelEscape()
        assertEquals(0.0, c.escapeHoldProgress(at(15)))
        assertFalse(c.confirmEscape(at(30)))
    }

    @Test
    fun `wake override re-anchors the window`() {
        val c = ChargingModeController()
        val lateWake = fajr.plusSeconds(90 * 60) // user woke 90 min after fajr
        assertEquals(lateWake, c.windowFor(day, lateWake).start)
        assertEquals(AppDecision.Allow, c.evaluate("com.instagram.android", day, at(60), lateWake))
        assertTrue(c.evaluate("com.instagram.android", day, at(100), lateWake) is AppDecision.Block)
    }

    @Test
    fun `blocked screen suggests a charging action instead of the app`() {
        val c = ChargingModeController()
        val decision = c.evaluate("com.instagram.android", day, at(10)) as AppDecision.Block
        assertEquals(ChargingAction.SUNLIGHT, decision.openableAction)
        assertTrue(decision.reasonAr.isNotBlank())
    }

    @Test
    fun `exactly four charging actions, two of them optional`() {
        val actions = ChargingAction.entries
        assertEquals(4, actions.size)
        assertEquals(2, actions.count { it.optional })
    }

    @Test
    fun `winter morning before sunrise gives honest soft-light guidance with sunrise time`() {
        val c = ChargingModeController()
        val guidance = c.sunlightGuidance(day, at(10)) // Fajr ~06:17, sunrise ~07:50
        assertTrue(guidance.beforeSunrise)
        assertTrue(guidance.textAr.contains(guidance.sunriseTimeText))
        assertTrue(guidance.textAr.contains("ضوء هادئ"))
    }

    @Test
    fun `at or after sunrise sunlight guidance switches to direct sunlight`() {
        val c = ChargingModeController()
        val sunrise = day.instantOf(PrayerId.SUNRISE)
        val guidance = c.sunlightGuidance(day, sunrise)
        assertFalse(guidance.beforeSunrise)
        assertEquals(ChargingAction.SUNLIGHT.ar, guidance.textAr)
    }

    @Test
    fun `extraAllowedPackages permits user-chosen Quran app while still blocking social apps`() {
        val c = ChargingModeController(ChargingPolicy(extraAllowedPackages = setOf("com.example.quran")))
        assertEquals(AppDecision.Allow, c.evaluate("com.example.quran", day, at(10)))
        assertTrue(c.evaluate("com.instagram.android", day, at(10)) is AppDecision.Block)
    }

    @Test
    fun `manual wake time overrides the prayer anchor cleanly`() {
        val manual = ChargingModeController.manualWakeInstant(
            day.date,
            java.time.LocalTime.of(8, 0),
            day.zone,
        )
        val c = ChargingModeController()
        val w = c.windowFor(day, manual)
        assertEquals(manual, w.start)
        assertEquals(Duration.ofMinutes(40), w.duration)
    }
}
