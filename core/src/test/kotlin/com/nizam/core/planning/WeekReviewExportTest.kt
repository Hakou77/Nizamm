package com.nizam.core.planning

import com.nizam.core.data.EstimateAccuracySummary
import com.nizam.core.data.Task
import com.nizam.core.data.TaskSource
import com.nizam.core.data.TaskStatus
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.Energy
import com.nizam.core.wird.AnchoredWirdStats
import com.nizam.core.wird.QuotaCycleStats
import com.nizam.core.wird.WirdWeekStats
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class WeekReviewExportTest {

    private val zone: ZoneId = ZoneId.of("Africa/Algiers")
    private val generatedAt: Instant = Instant.parse("2026-12-20T12:00:00Z")
    private val from: LocalDate = LocalDate.of(2026, 12, 19)
    private val to: LocalDate = LocalDate.of(2026, 12, 25)

    @Test
    fun `weekReviewMarkdown closes front-matter and reports empty week honestly`() {
        val md = WeekReviewExport.weekReviewMarkdown(
            stats = WeekStats(from = from, to = to),
            zone = zone,
            generatedAt = generatedAt,
        )
        val fences = md.lines().count { it == "---" }
        assertTrue(fences == 2)
        assertTrue(md.contains("لا كتل مخططة في هذا الأسبوع."))
        assertTrue(md.contains("لا جلسات تركيز مسجلة في هذا الأسبوع."))
    }

    @Test
    fun `weekReviewMarkdown includes estimate accuracy and wird sections when provided`() {
        val stats = WeekStats(
            from = from,
            to = to,
            blockCount = 2,
            plannedMinutesByKind = mapOf(BlockKind.DEEP_WORK to 180),
            totalPlannedMinutes = 180,
            taskCount = 3,
            doneTaskCount = 2,
            sessionCount = 2,
            focusSeconds = 5400,
        )
        val accuracy = EstimateAccuracySummary(
            measuredTaskCount = 2,
            totalEstimatedMinutes = 60,
            totalActualMinutes = 75,
            totalDeltaMinutes = 15,
            medianDeltaMinutes = 7.5,
            overCount = 1,
            underCount = 0,
            exactCount = 1,
        )
        val wird = WirdWeekStats(
            from = from,
            to = to,
            anchored = AnchoredWirdStats(
                measuredFulfilledDays = 3,
                declaredFulfilledDays = 2,
                emptyDays = 1,
                pausedDays = 1,
                minFulfilledMinutes = 15,
            ),
            quotas = QuotaCycleStats(completedCycles = 1, activeCycles = 1),
        )
        val md = WeekReviewExport.weekReviewMarkdown(stats, accuracy, wird, zone, generatedAt)
        assertTrue(md.contains("## التقدير مقابل الفعلي"))
        assertTrue(md.contains("+15 د"))
        assertTrue(md.contains("## الأوراد والعهود"))
        assertTrue(md.contains("دام 5 من 6 (1 موقوفة)"))
        assertTrue(md.contains("دورات النصاب المكتملة: 1 من 1"))
    }

    @Test
    fun `weekReviewMarkdown omits optional sections when null`() {
        val md = WeekReviewExport.weekReviewMarkdown(
            stats = WeekStats(from = from, to = to),
            estimateAccuracy = null,
            wirdStats = null,
            zone = zone,
            generatedAt = generatedAt,
        )
        assertFalse(md.contains("## التقدير مقابل الفعلي"))
        assertFalse(md.contains("## الأوراد والعهود"))
    }

    @Test
    fun `tasksCsv escapes commas and double quotes per RFC 4180`() {
        val task = Task(
            id = "t-1",
            title = "مراجعة، \"الفصل الأول\"",
            energy = Energy.HIGH,
            energyReviewPending = true,
            estimateMinutes = 45,
            status = TaskStatus.OPEN,
            tags = listOf("قراءة", "بحث"),
            source = TaskSource.SHARE_INTENT,
            actualFocusSeconds = 1800,
        )
        val csv = WeekReviewExport.tasksCsv(listOf(task))
        val lines = csv.trimEnd().lines()
        assertTrue(lines.size == 2)
        assertTrue(lines[0].startsWith("id,title,status,energy"))
        assertTrue(lines[1].contains("\"مراجعة، \"\"الفصل الأول\"\"\""))
        assertTrue(lines[1].contains("true,45,1800"))
        assertTrue(lines[1].contains("قراءة;بحث,SHARE_INTENT"))
    }

    @Test
    fun `tasksCsv outputs header only for empty list`() {
        val csv = WeekReviewExport.tasksCsv(emptyList())
        assertTrue(csv.trimEnd().lines().size == 1)
    }

    @Test
    fun `tasksCsv escapes embedded newlines inside title`() {
        val task = Task(id = "t-2", title = "سطر أول\nسطر ثاني")
        val csv = WeekReviewExport.tasksCsv(listOf(task))
        assertTrue(csv.contains("\"سطر أول\nسطر ثاني\""))
    }
}
