package com.nizam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.app.R
import com.nizam.core.data.EstimateAccuracySummary
import com.nizam.core.data.OverrideKind
import com.nizam.core.data.SessionRecord
import com.nizam.core.energy.BlockKind
import com.nizam.core.planning.ArabicCalendar
import com.nizam.core.planning.WeekDelta
import com.nizam.core.planning.WeekStats
import com.nizam.core.planning.WeekTrends
import com.nizam.core.rhythm.RhythmSession
import com.nizam.core.wird.WirdWeekStats
import java.time.ZoneId

private val RevBg = Color(0xFF0B1512)
private val RevSurface = Color(0xFF12241D)
private val RevAccent = Color(0xFF64D2A0)
private val RevMuted = Color(0xFFB7E4D0)
private val RevFaint = Color(0x88FFFFFF)

/**
 * Read-only weekly review (inspired by TimeTune statistics): counts and sums
 * only what the user actually planned and recorded. No score, no advice, no
 * extrapolation — an empty week stays visibly empty.
 */
@Composable
fun WeekReviewScreen(
    stats: WeekStats?,
    previousStats: WeekStats? = null,
    sessions: List<SessionRecord> = emptyList(),
    sessionTaskTitles: Map<String, String> = emptyMap(),
    zone: ZoneId = ZoneId.systemDefault(),
    onPrevWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onBack: () -> Unit,
    onExportMarkdown: () -> Unit = {},
    wirdStats: WirdWeekStats? = null,
    estimateAccuracy: EstimateAccuracySummary? = null,
) {
    val colors = darkColorScheme(
        primary = RevAccent,
        onPrimary = Color(0xFF06140F),
        background = RevBg,
        surface = RevSurface,
        onSurface = Color.White,
        onSurfaceVariant = RevMuted,
        outline = Color(0xFF4E6B5E),
    )

    MaterialTheme(colorScheme = colors) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(RevBg)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("مراجعة الأسبوع", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onExportMarkdown,
                        enabled = stats != null,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(stringResource(R.string.review_export_md), color = RevAccent, fontSize = 12.sp)
                    }
                    TextButton(onClick = onBack) {
                        Text("رجوع إلى اليوم", color = RevMuted, fontSize = 13.sp)
                    }
                }
            }

            if (stats == null) {
                Text("جارٍ تحميل الأسبوع…", color = RevFaint, fontSize = 13.sp)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onPrevWeek,
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text("السابق", color = RevMuted, fontSize = 12.sp) }
                    Text(
                        "${stats.from.dayOfMonth} ${ArabicCalendar.monthName(stats.from)} — " +
                            "${stats.to.dayOfMonth} ${ArabicCalendar.monthName(stats.to)} ${stats.to.year}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    TextButton(
                        onClick = onNextWeek,
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text("التالي", color = RevMuted, fontSize = 12.sp) }
                }
                Text(
                    "أرقام فقط من خططك وجلساتك المسجلة — لا تقييم ولا تقدير لما لم يُسجَّل.",
                    color = RevFaint,
                    fontSize = 12.sp,
                )

                ReviewCard(title = "الخطة") {
                    if (stats.blockCount == 0) {
                        Text("لا كتل مخططة في هذا الأسبوع.", color = RevFaint, fontSize = 12.sp)
                    } else {
                        StatRow("الكتل المخططة", "${stats.blockCount}")
                        StatRow("إجمالي الدقائق المخططة", ArabicCalendar.formatDuration(stats.totalPlannedMinutes))
                        BlockKind.entries.forEach { kind ->
                            stats.plannedMinutesByKind[kind]?.let { minutes ->
                                if (minutes > 0) {
                                    StatRow(kind.ar, ArabicCalendar.formatDuration(minutes))
                                }
                            }
                        }
                    }
                }

                ReviewCard(title = "المهام") {
                    if (stats.taskCount == 0) {
                        Text("لا مهام موضوعة في كتل هذا الأسبوع.", color = RevFaint, fontSize = 12.sp)
                    } else {
                        StatRow("المهام في الكتل", "${stats.taskCount}")
                        StatRow("المنجزة", "${stats.doneTaskCount} من ${stats.taskCount}")
                    }
                }

                ReviewCard(title = "التركيز الفعلي") {
                    if (stats.sessionCount == 0) {
                        Text("لا جلسات تركيز مسجلة في هذا الأسبوع.", color = RevFaint, fontSize = 12.sp)
                    } else {
                        StatRow("الجلسات المسجلة", "${stats.sessionCount}")
                        StatRow(
                            "دقائق التركيز الفعلي",
                            if (stats.focusSeconds > 0 && stats.focusMinutes == 0L) "أقل من دقيقة"
                            else "${stats.focusMinutes} دقيقة",
                        )
                        StatRow("جلسات أُنهيت مبكراً", "${stats.earlyEndedSessions}")
                        StatRow("انقطاع تتبّع — أُغلق التطبيق", "${stats.integrityGapSessions}")
                    }
                }

                val exitTitle = if (stats.totalOverrides > 0) {
                    "قرارات خروج (${stats.totalOverrides})"
                } else {
                    "قرارات خروج"
                }
                ReviewCard(title = exitTitle) {
                    if (stats.totalOverrides == 0) {
                        Text("لا قرارات خروج مسجلة في هذا الأسبوع.", color = RevFaint, fontSize = 12.sp)
                    } else {
                        val reasonSummary = RhythmSession.formatExitReasonSummary(stats.earlyExitReasons)
                        if (reasonSummary.isNotEmpty()) {
                            Text(
                                "قرارات خروج (${stats.earlyExitReasons.values.sum()}): $reasonSummary",
                                color = RevMuted,
                                fontSize = 12.sp,
                            )
                        }
                        OverrideKind.entries.forEach { kind ->
                            stats.overridesByKind[kind]?.let { count ->
                                if (count > 0) StatRow(kind.ar, "$count")
                            }
                        }
                    }
                }

                WirdWeekReviewCard(wirdStats)
                EstimateAccuracyCard(estimateAccuracy)

                if (previousStats != null) {
                    val delta = WeekTrends.compare(stats, previousStats)
                    WeekTrendsCard(delta)
                }

                FocusSessionsListCard(
                    sessions = sessions,
                    taskTitles = sessionTaskTitles,
                    zone = zone,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ReviewCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(RevSurface, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = RevMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun WeekTrendsCard(delta: WeekDelta) {
    ReviewCard(title = stringResource(R.string.review_trends_title)) {
        StatRow("دقائق التركيز", WeekTrends.formatDeltaAr(delta.deltaFocusMinutes, "د"))
        StatRow("عدد الجلسات", WeekTrends.formatDeltaAr(delta.deltaSessions.toLong(), "جلسة"))
        StatRow("المهام المنجزة", WeekTrends.formatDeltaAr(delta.deltaDoneTasks.toLong(), "مهمة"))
    }
}

@Composable
private fun FocusSessionsListCard(
    sessions: List<SessionRecord>,
    taskTitles: Map<String, String>,
    zone: ZoneId,
) {
    val title = if (sessions.isEmpty()) {
        stringResource(R.string.review_sessions_title)
    } else {
        "${stringResource(R.string.review_sessions_title)} (${sessions.size})"
    }
    ReviewCard(title = title) {
        if (sessions.isEmpty()) {
            Text("لا جلسات مسجلة هذا الأسبوع.", color = RevFaint, fontSize = 12.sp)
        } else {
            sessions.sortedByDescending { it.startedAt }.forEach { session ->
                val localStart = session.startedAt.atZone(zone)
                val dateStr = "${localStart.dayOfMonth}/${localStart.monthValue}"
                val timeStr = localStart.toLocalTime().toString().take(5)
                val label = WeekTrends.formatSessionLabel(session, session.taskId?.let { taskTitles[it] })
                val statusTag = when (session.overrideReason) {
                    RhythmSession.REASON_USER_ENDED -> " · إنهاء مبكر"
                    RhythmSession.REASON_INTEGRITY_GAP -> " · انقطاع تتبّع"
                    else -> ""
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0E1B17), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("$dateStr · $timeStr$statusTag", color = RevFaint, fontSize = 11.sp)
                    }
                    Text(
                        WeekTrends.formatSessionDurationAr(session.focusSeconds),
                        color = RevAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
