package com.nizam.core.rhythm

import com.nizam.core.energy.BlockKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * These tests are the specification of the biological rules. If a rule is not
 * asserted here, it is not enforced.
 */
class RhythmEnforcerTest {

    private val t0: Instant = Instant.parse("2026-12-16T06:00:00Z")
    private fun at(minutes: Long): Instant = t0.plusSeconds(minutes * 60)

    private fun deep(id: String = "b1", first: Boolean = false) =
        RhythmEnforcer().apply {
            startBlock(BlockRuntime(id, BlockKind.DEEP_WORK, t0, isFirstDeepBlockOfDay = first))
            drainEvents()
        }

    // ------------------------------------------------------------- pomodoro core

    @Test
    fun `focus runs 25 minutes then suggests a 5 minute break while focus continues`() {
        val e = deep()
        val during = e.tick(at(24))
        assertEquals(RhythmPhase.FOCUS, during.phase)
        assertEquals(60, during.phaseRemaining.seconds)

        val after = e.tick(at(25))
        assertEquals(RhythmPhase.FOCUS, after.phase)
        assertEquals(Duration.ofMinutes(25), after.phaseRemaining)
        val suggestion = e.drainEvents().filterIsInstance<RhythmEvent.ShortBreakSuggested>().single()
        assertEquals(5, suggestion.minutes)
    }

    @Test
    fun `the 20-20-20 eye rule is suggested at every cycle boundary`() {
        val e = deep()
        e.tick(at(25))
        val events = e.drainEvents()
        val eye = events.filterIsInstance<RhythmEvent.EyeRuleDue>().single()
        assertEquals(20, eye.seconds)
        assertEquals(20, eye.feet)
        assertTrue(events.any { it is RhythmEvent.ShortBreakSuggested && it.at == at(25) })
    }

    @Test
    fun `continuing through a suggested break is seamless and unpenalised`() {
        val e = deep()
        e.tick(at(25))
        e.drainEvents()
        listOf(26L, 27L, 28L, 29L, 30L).forEach { minute ->
            val s = e.tick(at(minute))
            assertEquals(RhythmPhase.FOCUS, s.phase, "focus paused at $minute")
            assertEquals(Duration.ofMinutes(minute), s.focusTotal)
        }
    }

    @Test
    fun `second suggestion arrives at 50 minutes and focus time is uninterrupted`() {
        val e = deep()
        e.tick(at(25))
        e.drainEvents()
        val s = e.tick(at(50))
        assertEquals(RhythmPhase.FOCUS, s.phase)
        assertEquals(Duration.ofMinutes(50), s.focusTotal)
        assertTrue(e.drainEvents().any { it is RhythmEvent.ShortBreakSuggested && it.at == at(50) })
    }

    @Test
    fun `posture prompt fires every 20 minutes of focus`() {
        val e = deep()
        e.tick(at(19))
        assertTrue(e.drainEvents().none { it is RhythmEvent.PostureCheckDue })
        e.tick(at(20))
        assertEquals(1, e.drainEvents().count { it is RhythmEvent.PostureCheckDue })
    }

    // ------------------------------------------------------- ultradian hard cap

    @Test
    fun `third cycle suggests a big 18 minute recovery break but focus continues`() {
        val e = deep()
        val s = e.tick(at(75))
        val events = e.drainEvents()
        val big = events.filterIsInstance<RhythmEvent.BigBreakSuggested>().single()
        assertEquals(at(75), big.at)
        assertEquals(18, big.minutes)
        assertEquals(RhythmPhase.FOCUS, s.phase)
        assertEquals(Duration.ofMinutes(75), s.focusTotal)
    }

    @Test
    fun `suggestions never interrupt work and the full cap is counted as focus`() {
        val e = deep()
        e.tick(at(85))
        e.drainEvents()
        val s = e.tick(at(101))
        assertEquals(RhythmPhase.BLOCK_ENDED, s.phase)
        assertEquals(Duration.ofMinutes(100), s.focusTotal)
        val closed = e.drainEvents().filterIsInstance<RhythmEvent.BlockClosed>().single()
        assertEquals(at(100), closed.at)
        assertEquals(CloseReason.CAP_REACHED, closed.reason)
    }

    @Test
    fun `deep work block is hard-stopped at the ultradian cap`() {
        val e = deep()
        val s = e.tick(at(104))
        assertEquals(RhythmPhase.BLOCK_ENDED, s.phase)
        val events = e.drainEvents()
        assertTrue(events.any { it is RhythmEvent.BlockCapReached })
        val closed = events.filterIsInstance<RhythmEvent.BlockClosed>().single()
        assertEquals(CloseReason.CAP_REACHED, closed.reason)
        assertEquals(at(100), closed.at)
    }

    @Test
    fun `focus time is accumulated and never exceeds the cap`() {
        val e = deep()
        var snap = e.tick(at(85))
        assertTrue(snap.focusTotal <= snap.cap)
        assertEquals(Duration.ofMinutes(85), snap.focusTotal)
        snap = e.tick(at(104))
        assertTrue(snap.focusTotal <= RhythmPolicy().deepWorkCap)
        assertEquals(Duration.ofMinutes(100), snap.focusTotal) // capped at 100 min
    }

    @Test
    fun `cap is configurable only inside the 90 to 120 minute band`() {
        assertThrows(IllegalArgumentException::class.java) {
            RhythmPolicy(deepWorkCap = Duration.ofMinutes(150))
        }
        assertThrows(IllegalArgumentException::class.java) {
            RhythmPolicy(deepWorkCap = Duration.ofMinutes(60))
        }
        assertThrows(IllegalArgumentException::class.java) {
            RhythmPolicy(shortBreak = Duration.ofMinutes(2))
        }
        // 120 is allowed: it buys one more cycle.
        val wide = RhythmEnforcer(RhythmPolicy(deepWorkCap = Duration.ofMinutes(120)))
        wide.startBlock(BlockRuntime("b", BlockKind.DEEP_WORK, t0))
        val s = wide.tick(at(116))
        assertEquals(RhythmPhase.FOCUS, s.phase)
    }

    // ---------------------------------------------------------- recovery gating

    @Test
    fun `no deep block can start during the post-block recovery window`() {
        val e = deep()
        e.tick(at(104))
        assertFalse(e.canStartNewDeepBlock(at(110)))
        assertThrows(IllegalArgumentException::class.java) {
            e.startBlock(BlockRuntime("b2", BlockKind.DEEP_WORK, at(110)))
        }
        assertTrue(e.canStartNewDeepBlock(at(120)))
        e.startBlock(BlockRuntime("b2", BlockKind.DEEP_WORK, at(120)))
        assertEquals(RhythmPhase.FOCUS, e.snapshot(at(121)).phase)
    }

    @Test
    fun `shallow work is not blocked by the deep recovery window`() {
        val e = deep()
        e.tick(at(104))
        e.startBlock(BlockRuntime("s1", BlockKind.SHALLOW_WORK, at(106)))
        assertEquals(RhythmPhase.FOCUS, e.snapshot(at(107)).phase)
    }

    @Test
    fun `shallow work uses its own longer cap`() {
        val e = RhythmEnforcer()
        e.startBlock(BlockRuntime("s1", BlockKind.SHALLOW_WORK, t0))
        val s = e.tick(at(120))
        assertEquals(RhythmPhase.FOCUS, s.phase) // still going, 180 min cap
        assertEquals(Duration.ofMinutes(180), s.cap)
    }

    // ------------------------------------------------------------- integrity

    @Test
    fun `a process suspension gap invalidates the block via the resume hook`() {
        val clock = com.nizam.core.MutableClock(t0)
        val e = RhythmEnforcer(clock = clock)
        e.startBlock(BlockRuntime("b1", BlockKind.DEEP_WORK, t0))
        clock.set(at(10))
        e.tick()
        e.drainEvents()
        clock.set(at(40)) // the service was not running for 30 minutes
        val s = e.resumeAfterSuspension()
        assertEquals(RhythmPhase.BLOCK_ENDED, s.phase)
        val closed = e.drainEvents().filterIsInstance<RhythmEvent.BlockClosed>().single()
        assertEquals(CloseReason.INTEGRITY_GAP, closed.reason)
    }

    @Test
    fun `tick cadence alone never invalidates the block`() {
        val e = deep()
        e.tick(at(10))
        e.tick(at(13)) // coarse ticks are an implementation detail
        e.resumeAfterSuspension(at(14)) // within tolerance, so the block survives
        assertEquals(RhythmPhase.FOCUS, e.snapshot(at(14)).phase)
    }

    @Test
    fun `early exit is recorded with a reason and starts recovery`() {
        val e = deep()
        e.tick(at(12))
        e.drainEvents()
        val s = e.endBlockEarly(at(12))
        assertEquals(RhythmPhase.BLOCK_ENDED, s.phase)
        assertEquals(at(27), s.recoveryEndsAt)
        assertTrue(e.drainEvents().any { it is RhythmEvent.BlockClosed && it.reason == CloseReason.USER_ENDED })
    }

    // ------------------------------------------------------------- coffee rule

    @Test
    fun `coffee reminder fires at the start of the first deep block only`() {
        val e = RhythmEnforcer()
        e.startBlock(BlockRuntime("b1", BlockKind.DEEP_WORK, t0, isFirstDeepBlockOfDay = true))
        val first = e.drainEvents()
        assertTrue(first.any { it is RhythmEvent.CoffeeReminderDue }, "coffee prompt missing at block start")

        e.tick(at(104))
        e.drainEvents()
        e.startBlock(BlockRuntime("b2", BlockKind.DEEP_WORK, at(120), isFirstDeepBlockOfDay = false))
        assertTrue(e.drainEvents().none { it is RhythmEvent.CoffeeReminderDue })
    }

    @Test
    fun `shallow blocks never trigger the coffee prompt`() {
        val e = RhythmEnforcer()
        e.startBlock(BlockRuntime("s1", BlockKind.SHALLOW_WORK, t0, isFirstDeepBlockOfDay = true))
        assertTrue(e.drainEvents().none { it is RhythmEvent.CoffeeReminderDue })
    }

    // ---------------------------------------------------------------- sanity

    @Test
    fun `snapshot exposes a countdown the UI can render`() {
        val e = deep()
        val s = e.tick(at(7))
        assertNotNull(s.phaseEndsAt)
        assertEquals(18 * 60L, s.phaseRemaining.seconds)
        assertEquals(93 * 60L, s.capRemaining.seconds)
        assertEquals(3, s.cyclesUntilBigBreak)
    }

    @Test
    fun `ticking twice with the same instant is idempotent`() {
        val e = deep()
        val a = e.tick(at(20))
        val b = e.tick(at(20))
        assertEquals(a.phase, b.phase)
        assertEquals(a.phaseRemaining, b.phaseRemaining)
        assertEquals(a.focusTotal, b.focusTotal)
    }

    @Test
    fun `coffee reminder is muted after coffeeCutoffTime in explicit time zone`() {
        val zone = java.time.ZoneId.of("Africa/Algiers")
        val policy = RhythmPolicy(
            coffeeCutoffTime = java.time.LocalTime.of(14, 0),
            timeZone = zone,
        )
        // 16:00Z = 17:00 Africa/Algiers -> past cutoff
        val late = Instant.parse("2026-12-16T16:00:00Z")
        val eLate = RhythmEnforcer(policy)
        eLate.startBlock(BlockRuntime("b-late", BlockKind.DEEP_WORK, late, isFirstDeepBlockOfDay = true))
        assertTrue(eLate.drainEvents().none { it is RhythmEvent.CoffeeReminderDue })

        // 08:00Z = 09:00 Africa/Algiers -> before cutoff
        val early = Instant.parse("2026-12-16T08:00:00Z")
        val eEarly = RhythmEnforcer(policy)
        eEarly.startBlock(BlockRuntime("b-early", BlockKind.DEEP_WORK, early, isFirstDeepBlockOfDay = true))
        assertTrue(eEarly.drainEvents().any { it is RhythmEvent.CoffeeReminderDue })
    }
}
