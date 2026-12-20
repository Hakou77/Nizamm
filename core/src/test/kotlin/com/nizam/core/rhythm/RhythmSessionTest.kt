package com.nizam.core.rhythm

import com.nizam.core.data.OverrideKind
import com.nizam.core.energy.BlockKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * Pins the session ledger and the process-restart path that closes a block as
 * INTEGRITY_GAP through `resumeAfterSuspension` (never through `tick`).
 */
class RhythmSessionTest {

    private val t0: Instant = Instant.parse("2026-12-16T06:00:00Z")
    private fun at(minutes: Long): Instant = t0.plusSeconds(minutes * 60)

    @Test
    fun `a full deep block records the capped focus time and no break debt`() {
        val e = RhythmEnforcer()
        val runtime = BlockRuntime("b1", BlockKind.DEEP_WORK, t0)
        e.startBlock(runtime)
        val events = mutableListOf<RhythmEvent>()
        events += e.drainEvents()
        var snap = e.snapshot(t0)
        for (minute in 1L..104L) {
            snap = e.tick(at(minute))
            events += e.drainEvents()
        }
        assertEquals(RhythmPhase.BLOCK_ENDED, snap.phase)
        val closeReason = RhythmSession.closeReasonOf(events)
        assertEquals(CloseReason.CAP_REACHED, closeReason)
        val closedAt = events.filterIsInstance<RhythmEvent.BlockClosed>().single().at
        assertEquals(at(100), closedAt)

        val session = RhythmSession.record(
            runtime = runtime,
            taskId = "t1",
            snapshot = snap,
            closeReason = closeReason!!,
            events = events,
            endedAt = closedAt,
        )
        assertNotNull(session)
        session!!
        assertEquals("t1", session.taskId)
        assertEquals("b1", session.blockId)
        assertEquals(t0, session.startedAt)
        assertEquals(closedAt, session.endedAt)
        assertEquals(100 * 60L, session.focusSeconds, "focus runs uninterrupted to the 100 min cap")
        assertEquals(0, session.breaksDue, "breaks are optional suggestions, never debt")
        assertEquals(0, session.breaksTaken)
        assertNull(session.overrideReason)
        assertNull(RhythmSession.overrideFor(closeReason, closedAt))
    }

    @Test
    fun `an early exit is recorded on the session and as an OverrideEvent`() {
        val e = RhythmEnforcer()
        val runtime = BlockRuntime("b1", BlockKind.DEEP_WORK, t0)
        e.startBlock(runtime)
        val events = mutableListOf<RhythmEvent>()
        events += e.drainEvents()
        e.tick(at(12))
        events += e.drainEvents()
        val snap = e.endBlockEarly(at(12))
        events += e.drainEvents()
        val reason = RhythmSession.closeReasonOf(events)!!
        assertEquals(CloseReason.USER_ENDED, reason)

        val session = RhythmSession.record(runtime, "t1", snap, reason, events, at(12))!!
        assertEquals(12 * 60L, session.focusSeconds)
        assertEquals(RhythmSession.REASON_USER_ENDED, session.overrideReason)
        assertEquals(0, session.breaksDue)

        val override = RhythmSession.overrideFor(reason, at(12), note = "b1")!!
        assertEquals(OverrideKind.BLOCK_ENDED_EARLY, override.kind)
        assertEquals(at(12), override.at)
        assertEquals("b1", override.note)
    }

    @Test
    fun `continuing past a suggested break and ending early keeps the real focus time`() {
        val e = RhythmEnforcer()
        val runtime = BlockRuntime("b1", BlockKind.DEEP_WORK, t0)
        e.startBlock(runtime)
        val events = mutableListOf<RhythmEvent>()
        events += e.drainEvents()
        e.tick(at(25))
        events += e.drainEvents()
        e.tick(at(26))
        val snap = e.endBlockEarly(at(26))
        events += e.drainEvents()

        val session = RhythmSession.record(
            runtime, "t1", snap, CloseReason.USER_ENDED, events, endedAt = at(26),
        )!!
        assertEquals(26 * 60L, session.focusSeconds)
        assertEquals(0, session.breaksDue)
        assertEquals(0, session.breaksTaken)
    }

    @Test
    fun `a rehydrated block older than tolerance closes via resumeAfterSuspension as INTEGRITY_GAP`() {
        val e = RhythmEnforcer()
        val persisted = BlockRuntime("b1", BlockKind.DEEP_WORK, t0)
        // Restart path: rebuild the active block from persisted state, drop the
        // synthetic FocusStarted, then ask the suspension hook to decide.
        e.startBlock(persisted.copy(isFirstDeepBlockOfDay = false))
        e.drainEvents()
        val snap = e.resumeAfterSuspension(at(10))
        assertEquals(RhythmPhase.BLOCK_ENDED, snap.phase)
        val events = e.drainEvents()
        val closed = events.filterIsInstance<RhythmEvent.BlockClosed>().single()
        assertEquals(CloseReason.INTEGRITY_GAP, closed.reason)
        assertEquals(at(10), closed.at)

        val session = RhythmSession.record(persisted, "t1", snap, closed.reason, events, closed.at)!!
        assertEquals(RhythmSession.REASON_INTEGRITY_GAP, session.overrideReason)
        assertEquals(0L, session.focusSeconds, "unknown gap focus is never invented")
        assertNull(RhythmSession.overrideFor(closed.reason, closed.at))
    }

    @Test
    fun `a rehydrated block within tolerance resumes focus and keeps ticking`() {
        val e = RhythmEnforcer()
        val persisted = BlockRuntime("b1", BlockKind.DEEP_WORK, t0)
        e.startBlock(persisted)
        e.drainEvents()
        val resumed = e.resumeAfterSuspension(at(2))
        assertEquals(RhythmPhase.FOCUS, resumed.phase)
        assertEquals(23 * 60L, resumed.phaseRemaining.seconds)
        val later = e.tick(at(25))
        assertEquals(RhythmPhase.FOCUS, later.phase, "suggestions never pause focus")
        assertEquals(25 * 60L, later.focusTotal.seconds)
    }

    @Test
    fun `a session without a chosen task is not invented`() {
        val e = RhythmEnforcer()
        val runtime = BlockRuntime("b1", BlockKind.SHALLOW_WORK, t0)
        e.startBlock(runtime)
        val events = mutableListOf<RhythmEvent>()
        events += e.drainEvents()
        e.tick(at(5))
        val snap = e.endBlockEarly(at(5))
        events += e.drainEvents()
        assertNull(RhythmSession.record(runtime, null, snap, CloseReason.USER_ENDED, events, at(5)))
    }

    @Test
    fun `a focus session with a label but no task is recorded honestly`() {
        val e = RhythmEnforcer()
        val runtime = BlockRuntime("focus-1", BlockKind.DEEP_WORK, t0)
        e.startBlock(runtime)
        val events = mutableListOf<RhythmEvent>()
        events += e.drainEvents()
        e.tick(at(25))
        val snap = e.completeAtTarget(at(25))
        events += e.drainEvents()

        val session = RhythmSession.record(
            runtime = runtime,
            taskId = null,
            snapshot = snap,
            closeReason = CloseReason.TARGET_REACHED,
            events = events,
            endedAt = at(25),
            label = "  قراءة  ",
        )
        assertNotNull(session)
        session!!
        assertNull(session.taskId)
        assertEquals("قراءة", session.label, "label is trimmed before storage")
        assertEquals(25 * 60L, session.focusSeconds)
        assertNull(session.overrideReason)
    }

    @Test
    fun `early exit reasons round-trip cleanly inside OverrideEvent note`() {
        val prayerNote = RhythmSession.exitNote(EarlyExitReason.FOR_PRAYER, "مراجعة")
        assertEquals("للصلاة · مراجعة", prayerNote)
        assertEquals(EarlyExitReason.FOR_PRAYER, RhythmSession.parseExitReason(prayerNote))
        assertEquals(EarlyExitReason.EMERGENCY, RhythmSession.parseExitReason("طارئ"))
        assertNull(RhythmSession.parseExitReason("legacy-block-id"))

        val events = listOf(
            RhythmSession.overrideFor(CloseReason.USER_ENDED, at(10), RhythmSession.exitNote(EarlyExitReason.FOR_PRAYER))!!,
            RhythmSession.overrideFor(CloseReason.USER_ENDED, at(20), RhythmSession.exitNote(EarlyExitReason.FOR_PRAYER, "كتلة الصباح"))!!,
            RhythmSession.overrideFor(CloseReason.USER_ENDED, at(30), RhythmSession.exitNote(EarlyExitReason.EMERGENCY))!!,
        )
        val summary = RhythmSession.summarizeExitReasons(events)
        assertEquals(2, summary[EarlyExitReason.FOR_PRAYER])
        assertEquals(1, summary[EarlyExitReason.EMERGENCY])
        assertEquals("2 للصلاة، 1 طارئ", RhythmSession.formatExitReasonSummary(summary))
    }
}
