package com.nizam.core.wird

import com.nizam.core.data.SessionRecord
import com.nizam.core.planning.WeekPlanner
import com.nizam.core.planning.WeekReview
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WirdCreditTest : WirdTestFixture() {
    @Test
    fun `one declared fast on Hijri thirteen fills only the two explicitly signed commitments`() {
        val cal = HijriCalendar(-1)
        val day = cal.toCivil(1448, 9, 13)
        val w = anchored(WirdSchedule.HijriDays(setOf(13, 14, 15)), created = day.minusDays(15))
        val q = quota(1, WirdCycle.MONTH_HIJRI, day.minusDays(15))
        val fast = declared("fast", day)
        val initial = WirdLedger(listOf(w, q), acts = listOf(fast))
        assertTrue(initial.initialSelection(null).isEmpty())
        assertEquals(setOf(w.id), initial.initialSelection(w.id))
        assertTrue(initial.credits.isEmpty())
        val onlyAnchored = initial.sign(fast.id, w.id, fast.at)
        assertEquals(0, view(day, onlyAnchored, cal).quotaProgress(q)!!.distinctDays)
        val both = onlyAnchored.sign(fast.id, q.id, fast.at.plusSeconds(20))
        val p = view(day, both, cal)
        assertEquals(listOf(fast), both.acts)
        assertEquals(setOf(w.id, q.id), both.intendedIds(fast.id))
        assertTrue(p.cell(w, day).fulfilledByDeclared)
        assertTrue(p.quotaProgress(q)!!.isMet)
        assertEquals(0L, p.cell(w, day).totalMeasuredSeconds)
    }

    @Test
    fun `short early session has one measurement and two intentions never double weekly focus`() {
        val start = at(sat, 23, 58)
        val session = SessionRecord(
            id = "s1", taskId = null, blockId = "focus-1", startedAt = start, endedAt = start.plusSeconds(300),
            focusSeconds = 180L, overrideReason = "USER_ENDED", label = "قراءة",
        )
        val act = WirdAct.fromSession(session, zone)!!
        val sunday = sat.plusDays(1)
        val w = anchored(requirement = WirdRequirement.Timed(3))
        val q = quota(1)
        val initial = WirdLedger(listOf(w, q)).record(act)
        assertEquals(sunday, act.date)
        assertEquals(WirdActKind.MEASURED, act.kind)
        assertEquals(180L, act.focusSeconds)
        assertEquals(session.id, act.sessionId)
        assertTrue(initial.intendedIds(act.id).isEmpty())
        assertEquals(WirdDayState.PENDING, view(sunday, initial).cell(w, sunday).state)
        val signed = initial.sign(act.id, w.id, act.at).sign(act.id, q.id, act.at)
        val p = view(sunday, signed)
        assertEquals(180L, p.cell(w, sunday).totalMeasuredSeconds)
        assertTrue(p.quotaProgress(q)!!.isMet)
        val week = WeekReview.build(WeekPlanner.weekOf(sunday), emptyList(), emptyList(), listOf(session), emptyList(), zone)
        assertEquals(1, week.sessionCount)
        assertEquals(180L, week.focusSeconds)
        assertEquals(1, signed.acts.size)
    }

    @Test
    fun `withdrawing the final signature keeps either kind of act available to sign again`() {
        val w = anchored()
        for (act in listOf(measured("m", sat, 90), declared("d", sat))) {
            val original = signed(w, listOf(act))
            val released = original.withdraw(act.id, w.id)
            assertEquals(listOf(act), released.acts)
            assertTrue(released.intendedIds(act.id).isEmpty())
            assertEquals(WirdDayState.PENDING, view(sat, released).cell(w, sat).state)
            val later = at(sat.plusDays(1))
            val again = released.sign(act.id, w.id, later)
            assertEquals(later, again.credits.single().intendedAt)
            assertEquals(WirdDayState.FULFILLED, view(sat.plusDays(1), again).cell(w, sat).state)
        }
    }

    @Test
    fun `deletion removes only newly orphaned declarations and cascades only the deleted links and pauses`() {
        val w = anchored()
        val q = quota()
        val acts = listOf(declared("only", sat), declared("shared", sat), measured("m", sat, 5), declared("loose", sat))
        val ledger = WirdLedger(
            listOf(w, q), listOf(WirdPause("pa", w.id, sat), WirdPause("pq", q.id, sat)), acts,
        ).sign("only", w.id, at(sat)).sign("shared", w.id, at(sat))
            .sign("shared", q.id, at(sat)).sign("m", w.id, at(sat))
        assertEquals(setOf("only"), ledger.orphanedDeclarationsOnDelete(w.id))
        val left = ledger.withoutCommitment(w.id)
        assertEquals(listOf(q), left.commitments)
        assertEquals(listOf("pq"), left.pauses.map { it.id })
        assertEquals(setOf("shared", "loose", "m"), left.acts.map { it.id }.toSet())
        assertEquals(listOf(WirdCredit("shared", q.id, at(sat))), left.credits)
        assertEquals(setOf("m", "loose"), left.withoutCommitment(q.id).acts.map { it.id }.toSet())
    }

    @Test
    fun `two signed sessions accumulate seconds before any rounding and only on the same date`() {
        val w = anchored(requirement = WirdRequirement.Timed(5))
        val m1 = measured("m1", sat, 179)
        val m2 = measured("m2", sat, 121)
        val next = measured("next", sat.plusDays(1), 121)
        val first = signed(w, listOf(m1, next)).record(m2)
        assertEquals(WirdDayState.EMPTY, view(sat.plusDays(1), first).cell(w, sat).state)
        val p = view(sat.plusDays(1), first.sign(m2.id, w.id, m2.at))
        assertEquals(WirdDayCell(sat, WirdDayState.FULFILLED, false, 300L, false), p.cell(w, sat))
        assertEquals(WirdDayState.PENDING, p.cell(w, next.date).state)
    }

    @Test
    fun `declaration can fulfill a timed day but cannot supply minutes to its minimum`() {
        val w = anchored(requirement = WirdRequirement.Timed(10))
        val sunday = sat.plusDays(1)
        val p = view(sunday, signed(w, listOf(declared("d", sat), measured("part", sat, 180), measured("ok", sunday, 780))))
        val day = p.cell(w, sat)
        assertEquals(WirdDayState.FULFILLED, day.state)
        assertTrue(day.fulfilledByDeclared)
        assertEquals(180L, day.totalMeasuredSeconds)
        val declaredOnly = WirdStats.anchored(p, w, listOf(sat))
        assertNull(declaredOnly.minFulfilledMinutes)
        assertEquals(1, declaredOnly.declaredFulfilledDays)
        val both = WirdStats.anchored(p, w, listOf(sat, sunday))
        assertEquals(1, both.measuredFulfilledDays)
        assertEquals(13L, both.minFulfilledMinutes)
    }

    @Test
    fun `credit identity is the pair not the timestamp and neither endpoint may dangle`() {
        val w = anchored()
        val m = measured("m", sat, 42)
        val ledger = signed(w, listOf(m))
        val again = ledger.sign(m.id, w.id, m.at.plusSeconds(60))
        assertEquals(ledger.credits, again.credits)
        assertThrows(IllegalArgumentException::class.java) { ledger.sign("missing", w.id, m.at) }
        assertThrows(IllegalArgumentException::class.java) { ledger.sign(m.id, "missing", m.at) }
        val duplicate = ledger.credits.single().copy(intendedAt = m.at.plusSeconds(1))
        assertThrows(IllegalArgumentException::class.java) {
            WirdLedger(listOf(w), acts = listOf(m), credits = ledger.credits + duplicate)
        }
    }

    @Test
    fun `a session can produce only one act whereas multiple null session ids are valid`() {
        val w = anchored()
        val m = measured("m1", sat, 180)
        val ledger = signed(w, listOf(m))
        val replay = ledger.record(m)
        assertEquals(listOf(m), replay.acts)
        assertEquals(ledger.credits, replay.credits)
        assertThrows(IllegalArgumentException::class.java) { ledger.record(m.copy(id = "m2")) }
        assertThrows(IllegalArgumentException::class.java) { ledger.record(m.copy(focusSeconds = 1L)) }
        val untied = ledger.record(m.copy(id = "other", sessionId = null)).record(declared("d", sat))
        assertEquals(2, untied.acts.count { it.sessionId == null })
    }

    @Test
    fun `act kinds reject invented seconds and a session with zero focus yields no measurement`() {
        assertThrows(IllegalArgumentException::class.java) { measured("zero", sat, 0) }
        assertThrows(IllegalArgumentException::class.java) { measured("negative", sat, -1) }
        assertThrows(IllegalArgumentException::class.java) { declared("d", sat).copy(focusSeconds = 1) }
        assertThrows(IllegalArgumentException::class.java) { measured("bad", sat, 1).copy(sessionId = " ") }
        val session = SessionRecord("s", null, null, at(sat), at(sat).plusSeconds(90), 0L, label = "قراءة")
        assertNull(WirdAct.fromSession(session, zone))
        val positive = session.copy(focusSeconds = 1L)
        assertEquals(WirdAct.fromSession(positive, zone), WirdAct.fromSession(positive, zone))
        assertFalse(WirdLedger().initialSelection("deleted-id").isNotEmpty())
    }
}
