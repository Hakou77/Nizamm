package com.nizam.core.planning

import com.nizam.core.data.SessionRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

class WeekTrendsTest {

    private val w1From = LocalDate.of(2026, 12, 12)
    private val w1To = LocalDate.of(2026, 12, 18)
    private val w2From = LocalDate.of(2026, 12, 19)
    private val w2To = LocalDate.of(2026, 12, 25)
    private val t0 = Instant.parse("2026-12-20T09:00:00Z")

    @Test
    fun `compare computes signed deltas for focus minutes, sessions, and done tasks`() {
        val prev = WeekStats(from = w1From, to = w1To, sessionCount = 4, focusSeconds = 120 * 60L, doneTaskCount = 5)
        val curr = WeekStats(from = w2From, to = w2To, sessionCount = 6, focusSeconds = 165 * 60L, doneTaskCount = 3)

        val delta = WeekTrends.compare(curr, prev)
        assertEquals(45L, delta.deltaFocusMinutes)
        assertEquals(2, delta.deltaSessions)
        assertEquals(-2, delta.deltaDoneTasks)
    }

    @Test
    fun `compare returns zeros for two empty weeks`() {
        val delta = WeekTrends.compare(
            WeekStats(from = w2From, to = w2To),
            WeekStats(from = w1From, to = w1To),
        )
        assertEquals(0L, delta.deltaFocusMinutes)
        assertEquals(0, delta.deltaSessions)
        assertEquals(0, delta.deltaDoneTasks)
    }

    @Test
    fun `formatDeltaAr renders positive, negative, and zero clearly`() {
        assertEquals("+20 د عن الأسبوع الماضي", WeekTrends.formatDeltaAr(20, "د"))
        assertEquals("-15 د عن الأسبوع الماضي", WeekTrends.formatDeltaAr(-15, "د"))
        assertEquals("مطابق للأسبوع الماضي", WeekTrends.formatDeltaAr(0, "د"))
    }

    @Test
    fun `formatSessionLabel prefers explicit label then task title then fallback`() {
        val s1 = SessionRecord(
            taskId = "t1",
            blockId = null,
            startedAt = t0,
            endedAt = t0.plusSeconds(600),
            focusSeconds = 600,
            label = "قراءة",
        )
        assertEquals("قراءة", WeekTrends.formatSessionLabel(s1, "مهمة أخرى"))

        val s2 = s1.copy(label = null)
        assertEquals("مهمة أخرى", WeekTrends.formatSessionLabel(s2, "مهمة أخرى"))

        val s3 = s1.copy(label = "  ")
        assertEquals("جلسة تركيز", WeekTrends.formatSessionLabel(s3, null))
    }

    @Test
    fun `formatSessionDurationAr handles zero, partial minute, and full minutes`() {
        assertEquals("0 د", WeekTrends.formatSessionDurationAr(0))
        assertEquals("أقل من دقيقة", WeekTrends.formatSessionDurationAr(42))
        assertEquals("25 د", WeekTrends.formatSessionDurationAr(25 * 60L))
    }

    @Test
    fun `formatSessionDurationAr clamps negative values to zero`() {
        assertEquals("0 د", WeekTrends.formatSessionDurationAr(-10))
    }
}
