package com.nizam.core.planning

import com.nizam.core.data.SessionRecord

/**
 * Pure factual week-over-week comparison (current - previous).
 * Mirror only: never computes a score, streak, or recommendation.
 */
data class WeekDelta(
    val currentFocusMinutes: Long,
    val previousFocusMinutes: Long,
    val deltaFocusMinutes: Long,
    val currentSessions: Int,
    val previousSessions: Int,
    val deltaSessions: Int,
    val currentDoneTasks: Int,
    val previousDoneTasks: Int,
    val deltaDoneTasks: Int,
)

object WeekTrends {

    fun compare(current: WeekStats, previous: WeekStats): WeekDelta = WeekDelta(
        currentFocusMinutes = current.focusMinutes,
        previousFocusMinutes = previous.focusMinutes,
        deltaFocusMinutes = current.focusMinutes - previous.focusMinutes,
        currentSessions = current.sessionCount,
        previousSessions = previous.sessionCount,
        deltaSessions = current.sessionCount - previous.sessionCount,
        currentDoneTasks = current.doneTaskCount,
        previousDoneTasks = previous.doneTaskCount,
        deltaDoneTasks = current.doneTaskCount - previous.doneTaskCount,
    )

    fun formatDeltaAr(delta: Long, unit: String): String = when {
        delta > 0L -> "+$delta $unit عن الأسبوع الماضي"
        delta < 0L -> "$delta $unit عن الأسبوع الماضي"
        else -> "مطابق للأسبوع الماضي"
    }

    fun formatSessionLabel(session: SessionRecord, taskTitle: String?): String =
        session.label?.takeIf { it.isNotBlank() }
            ?: taskTitle?.takeIf { it.isNotBlank() }
            ?: "جلسة تركيز"

    fun formatSessionDurationAr(focusSeconds: Long): String {
        val safe = focusSeconds.coerceAtLeast(0L)
        return when {
            safe == 0L -> "0 د"
            safe < 60L -> "أقل من دقيقة"
            else -> "${safe / 60L} د"
        }
    }
}
