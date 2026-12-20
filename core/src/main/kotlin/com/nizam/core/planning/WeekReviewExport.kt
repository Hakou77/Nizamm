package com.nizam.core.planning

import com.nizam.core.data.EstimateAccuracySummary
import com.nizam.core.data.OverrideKind
import com.nizam.core.data.Task
import com.nizam.core.energy.BlockKind
import com.nizam.core.rhythm.RhythmSession
import com.nizam.core.wird.WirdWeekStats
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Pure Markdown/CSV export helpers for the weekly review and task list.
 * Honest mirror: prints only recorded numbers, never scores or extrapolates.
 */
object WeekReviewExport {

    fun weekReviewMarkdown(
        stats: WeekStats,
        estimateAccuracy: EstimateAccuracySummary? = null,
        wirdStats: WirdWeekStats? = null,
        zone: ZoneId,
        generatedAt: Instant,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("type: nizam_week_review")
        sb.appendLine("from: ${stats.from}")
        sb.appendLine("to: ${stats.to}")
        sb.appendLine("timezone: ${zone.id}")
        sb.appendLine("generated_at: $generatedAt")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# مراجعة الأسبوع (${stats.from} — ${stats.to})")
        sb.appendLine()
        sb.appendLine("## الخطة")
        if (stats.blockCount == 0) {
            sb.appendLine("- لا كتل مخططة في هذا الأسبوع.")
        } else {
            sb.appendLine("- عدد الكتل: ${stats.blockCount}")
            sb.appendLine("- إجمالي الدقائق المخططة: ${stats.totalPlannedMinutes}")
            BlockKind.entries.forEach { kind ->
                val minutes = stats.plannedMinutesByKind[kind] ?: 0
                if (minutes > 0) sb.appendLine("- ${kind.ar}: $minutes دقيقة")
            }
        }
        sb.appendLine()
        sb.appendLine("## المهام")
        if (stats.taskCount == 0) {
            sb.appendLine("- لا مهام موضوعة في كتل هذا الأسبوع.")
        } else {
            sb.appendLine("- المهام في الكتل: ${stats.taskCount}")
            sb.appendLine("- المنجزة: ${stats.doneTaskCount} من ${stats.taskCount}")
        }
        sb.appendLine()
        sb.appendLine("## التركيز الفعلي")
        if (stats.sessionCount == 0) {
            sb.appendLine("- لا جلسات تركيز مسجلة في هذا الأسبوع.")
        } else {
            sb.appendLine("- الجلسات المسجلة: ${stats.sessionCount}")
            sb.appendLine("- دقائق التركيز الفعلي: ${stats.focusMinutes}")
            sb.appendLine("- جلسات أُنهيت مبكراً: ${stats.earlyEndedSessions}")
            sb.appendLine("- انقطاع تتبّع — أُغلق التطبيق: ${stats.integrityGapSessions}")
        }
        sb.appendLine()
        sb.appendLine("## قرارات الخروج")
        if (stats.totalOverrides == 0) {
            sb.appendLine("- لا قرارات خروج مسجلة في هذا الأسبوع.")
        } else {
            val summary = RhythmSession.formatExitReasonSummary(stats.earlyExitReasons)
            if (summary.isNotEmpty()) sb.appendLine("- الأسباب: $summary")
            OverrideKind.entries.forEach { kind ->
                val count = stats.overridesByKind[kind] ?: 0
                if (count > 0) sb.appendLine("- ${kind.ar}: $count")
            }
        }
        if (estimateAccuracy != null) {
            val totalSign = if (estimateAccuracy.totalDeltaMinutes > 0) "+" else ""
            val med = estimateAccuracy.medianDeltaMinutes.roundToInt()
            val medSign = if (med > 0) "+" else ""
            sb.appendLine()
            sb.appendLine("## التقدير مقابل الفعلي")
            sb.appendLine("- مهام مُقاسة بتقدير: ${estimateAccuracy.measuredTaskCount}")
            sb.appendLine("- المقدَّر: ${estimateAccuracy.totalEstimatedMinutes} د")
            sb.appendLine("- الفعلي: ${estimateAccuracy.totalActualMinutes} د")
            sb.appendLine("- الفرق الإجمالي: $totalSign${estimateAccuracy.totalDeltaMinutes} د")
            sb.appendLine("- وسيط الفرق: $medSign$med د")
            sb.appendLine("- أطول: ${estimateAccuracy.overCount} · أقصر: ${estimateAccuracy.underCount} · مطابق: ${estimateAccuracy.exactCount}")
        }
        if (wirdStats != null) {
            sb.appendLine()
            sb.appendLine("## الأوراد والعهود")
            val a = wirdStats.anchored
            if (a.activeDays == 0 && a.pausedDays == 0) {
                sb.appendLine("- لا أيام مجدولة للأوراد المقيّدة هذا الأسبوع.")
            } else {
                val ratioText = a.ratio?.let { " (${(it * 100).roundToInt()}%)" }.orEmpty()
                sb.appendLine("- المقيّدة: دام ${a.fulfilledDays} من ${a.activeDays} (${a.pausedDays} موقوفة)$ratioText")
                sb.appendLine("- مقاسة: ${a.measuredFulfilledDays} · إمضاء: ${a.declaredFulfilledDays}")
                a.minFulfilledMinutes?.let { sb.appendLine("- أدنى يوم مقاس: $it د") }
            }
            val q = wirdStats.quotas
            if (q.activeCycles > 0) {
                sb.appendLine("- دورات النصاب المكتملة: ${q.completedCycles} من ${q.activeCycles}")
            }
        }
        return sb.toString().trimEnd() + "\n"
    }

    /** RFC-4180 CSV export of tasks (offline, deterministic header). */
    fun tasksCsv(tasks: List<Task>): String {
        val sb = StringBuilder()
        sb.appendLine("id,title,status,energy,energy_review_pending,estimate_minutes,actual_focus_seconds,block_id,tags,source")
        tasks.forEach { task ->
            val fields = listOf(
                task.id,
                task.title,
                task.status.name,
                task.energy.name,
                task.energyReviewPending.toString(),
                task.estimateMinutes?.toString().orEmpty(),
                task.actualFocusSeconds.toString(),
                task.blockId.orEmpty(),
                task.tags.joinToString(";"),
                task.source.name,
            )
            sb.appendLine(fields.joinToString(",") { csvCell(it) })
        }
        return sb.toString()
    }

    private fun csvCell(raw: String): String {
        val needsQuotes = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        return if (!needsQuotes) raw else "\"" + raw.replace("\"", "\"\"") + "\""
    }
}
