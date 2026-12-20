package com.nizam.core.rhythm

import com.nizam.core.data.SessionRecord
import com.nizam.core.energy.BlockKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * Focus mode is deliberately not a second enforcer: it is the existing rhythm
 * machine with a user-chosen *net focus* target. These tests pin the rules
 * that make it honest:
 *  - the target counts focus seconds only, never wall-clock minutes;
 *  - breaks are optional suggestions and never pause or delay the target.
 */
class FocusModeTest {

    private val t0: Instant = Instant.parse("2026-12-16T06:00:00Z")
    private fun at(minutes: Long): Instant = t0.plusSeconds(minutes * 60)

    private fun focusEnforcer() = RhythmEnforcer(
        policy = RhythmPolicy(deepWorkCap = Duration.ofMinutes(120)),
    )

    @Test
    fun `the three presets are valid focus targets`() {
        assertEquals(listOf(25, 50, 90), FocusMode.presets)
        FocusMode.presets.forEach { FocusMode.validateTarget(it) }
        FocusMode.validateTarget(FocusMode.MIN_TARGET_MINUTES)
        FocusMode.validateTarget(FocusMode.MAX_TARGET_MINUTES)
        assertThrows(IllegalArgumentException::class.java) { FocusMode.validateTarget(9) }
        assertThrows(IllegalArgumentException::class.java) { FocusMode.validateTarget(121) }
    }

    @Test
    fun `a 25 minute target completes at minute 25 with no break wait`() {
        val e = RhythmEnforcer()
        e.startBlock(BlockRuntime("focus-1", BlockKind.DEEP_WORK, t0))
        e.drainEvents()

        val atBoundary = e.tick(at(25))
        assertEquals(RhythmPhase.FOCUS, atBoundary.phase)
        assertTrue(FocusMode.targetReached(atBoundary, 25))

        val done = e.completeAtTarget(at(25))
        assertEquals(RhythmPhase.BLOCK_ENDED, done.phase)
        assertEquals(25 * 60L, done.focusTotal.seconds)
    }

    @Test
    fun `completing at target twice is a no-op and records one closure`() {
        val e = RhythmEnforcer()
        e.startBlock(BlockRuntime("focus-1", BlockKind.DEEP_WORK, t0))
        e.drainEvents()
        e.tick(at(25))
        val done = e.completeAtTarget(at(25))
        assertEquals(RhythmPhase.BLOCK_ENDED, done.phase)
        e.drainEvents()
        val again = e.completeAtTarget(at(26))
        assertEquals(RhythmPhase.BLOCK_ENDED, again.phase)
        assertEquals(Duration.ofMinutes(25), again.focusTotal)
        assertTrue(e.drainEvents().isEmpty())
    }

    @Test
    fun `remaining focus never goes negative`() {
        val e = RhythmEnforcer()
        e.startBlock(BlockRuntime("focus-1", BlockKind.DEEP_WORK, t0))
        e.drainEvents()
        val early = e.snapshot(at(10))
        assertEquals(Duration.ofMinutes(40), FocusMode.remainingFocus(early, 50))

        e.tick(at(25))
        e.tick(at(50))
        val reached = e.snapshot(at(50))
        assertEquals(Duration.ZERO, FocusMode.remainingFocus(reached, 50))
        e.tick(at(60))
        val beyond = e.snapshot(at(60))
        assertEquals(Duration.ZERO, FocusMode.remainingFocus(beyond, 50))
    }

    @Test
    fun `a 90 minute target is reached at minute 90 inside the 120 minute cap and records no override`() {
        val e = focusEnforcer()
        val runtime = BlockRuntime("focus-1", BlockKind.DEEP_WORK, t0)
        e.startBlock(runtime)
        val events = mutableListOf<RhythmEvent>()
        events += e.drainEvents()

        var reachedAt: Instant? = null
        var snapshot = e.snapshot(t0)
        for (minute in 1L..120L) {
            snapshot = e.tick(at(minute))
            events += e.drainEvents()
            if (FocusMode.targetReached(snapshot, 90)) {
                reachedAt = at(minute)
                break
            }
        }
        assertEquals(at(90), reachedAt, "uninterrupted focus reaches 90 minutes at minute 90")
        assertEquals(90 * 60L, snapshot.focusTotal.seconds)

        val done = e.completeAtTarget(at(90))
        events += e.drainEvents()
        val reason = RhythmSession.closeReasonOf(events)
        assertEquals(CloseReason.TARGET_REACHED, reason)
        assertNull(RhythmSession.overrideFor(reason!!, at(90)))

        val session: SessionRecord? = RhythmSession.record(
            runtime = runtime,
            taskId = null,
            snapshot = done,
            closeReason = reason,
            events = events,
            endedAt = at(90),
            label = "مراجعة الفصل",
        )
        assertNotNull(session)
        session!!
        assertNull(session.taskId)
        assertEquals("مراجعة الفصل", session.label)
        assertEquals(90 * 60L, session.focusSeconds)
        assertEquals(0, session.breaksDue)
        assertEquals(0, session.breaksTaken)
        assertNull(session.overrideReason)
    }

    @Test
    fun `a 50 minute target completes at 50 focused minutes without waiting for breaks`() {
        val e = RhythmEnforcer()
        e.startBlock(BlockRuntime("focus-1", BlockKind.DEEP_WORK, t0))
        e.drainEvents()
        e.tick(at(49))
        assertFalse(FocusMode.targetReached(e.snapshot(at(49)), 50))
        e.tick(at(50))
        val ready = e.snapshot(at(50))
        assertTrue(FocusMode.targetReached(ready, 50))
        assertEquals(50 * 60L, ready.focusTotal.seconds)
    }
}
