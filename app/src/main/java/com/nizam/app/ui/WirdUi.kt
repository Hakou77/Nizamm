package com.nizam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.core.planning.ManualEntry
import com.nizam.core.prayer.PrayerId
import com.nizam.core.wird.AnchoredWird
import com.nizam.core.wird.CycleEndReminder
import com.nizam.core.wird.QuotaProgress
import com.nizam.core.wird.QuotaWird
import com.nizam.core.wird.Wird
import com.nizam.core.wird.WirdAct
import com.nizam.core.wird.WirdActKind
import com.nizam.core.wird.WirdCycle
import com.nizam.core.wird.WirdDayCell
import com.nizam.core.wird.WirdDayState
import com.nizam.core.wird.WirdFocusPrefill
import com.nizam.core.wird.WirdReminder
import com.nizam.core.wird.WirdRequirement
import com.nizam.core.wird.WirdSchedule
import com.nizam.core.wird.WirdWeekStats
import com.nizam.core.wird.focusPrefill
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlin.math.roundToInt

private val WirdSurface = Color(0xFF12241D)
private val WirdAccent = Color(0xFF64D2A0)
private val WirdMuted = Color(0xFFB7E4D0)
private val WirdFaint = Color(0x88FFFFFF)
private val WirdWarn = Color(0xFFE8C468)
private val WirdDanger = Color(0xFFFF8A80)

/** Snapshot rendered outside DayTimeline on TodayScreen. */
data class WirdTodayUi(
    val anchored: List<Pair<AnchoredWird, WirdDayCell>> = emptyList(),
    val quotas: List<Pair<QuotaWird, QuotaProgress>> = emptyList(),
    val allCommitments: List<Wird> = emptyList(),
    val actsToday: List<Pair<WirdAct, Set<String>>> = emptyList(),
) {
    val isEmpty: Boolean get() = anchored.isEmpty() && quotas.isEmpty() && actsToday.isEmpty()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WirdTodayCard(
    ui: WirdTodayUi,
    onStartFocus: (WirdFocusPrefill) -> Unit,
    onDeclare: (selectedIds: Set<String>) -> Unit,
    onToggleSign: (actId: String, commitmentId: String, signed: Boolean) -> Unit,
    onDeleteDeclaredAct: (actId: String) -> Unit,
    onPause: (commitmentId: String) -> Unit,
    onResume: (commitmentId: String) -> Unit,
) {
    if (ui.anchored.isEmpty() && ui.quotas.isEmpty() && ui.actsToday.isEmpty()) return

    var signDialogFor by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WirdSurface, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("وِرد اليوم", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)

        ui.anchored.forEach { (wird, cell) ->
            val stateLabel = when (cell.state) {
                WirdDayState.FULFILLED -> if (cell.fulfilledByDeclared) "أُدّي (إمضاء)" else "أُدّي"
                WirdDayState.PENDING -> "معلّق"
                WirdDayState.EMPTY -> "فارغ"
                WirdDayState.PAUSED -> "موقوف"
                WirdDayState.NOT_SCHEDULED -> "غير مجدول"
            }
            val stateColor = when (cell.state) {
                WirdDayState.FULFILLED -> WirdAccent
                WirdDayState.PAUSED -> WirdWarn
                else -> WirdMuted
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E1B17), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(wird.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(stateLabel, color = stateColor, fontSize = 12.sp)
                }
                if (wird.requirement is WirdRequirement.Timed) {
                    val req = (wird.requirement as WirdRequirement.Timed).minMinutes
                    Text(
                        "${cell.totalMeasuredSeconds / 60} / $req د",
                        color = WirdFaint,
                        fontSize = 11.sp,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { onStartFocus(wird.focusPrefill()) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) { Text("ابدأ الآن", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { signDialogFor = wird.id },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) { Text("إمضاء", fontSize = 11.sp) }
                    if (cell.state == WirdDayState.PAUSED) {
                        TextButton(onClick = { onResume(wird.id) }) {
                            Text("استئناف", color = WirdAccent, fontSize = 11.sp)
                        }
                    } else {
                        TextButton(onClick = { onPause(wird.id) }) {
                            Text("إيقاف مؤقت", color = WirdMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Quota commitments: NO per-day cells — cycle summary only.
        ui.quotas.forEach { (wird, progress) ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E1B17), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(wird.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (progress.paused) "موقوف" else "${progress.distinctDays} من ${progress.effectiveTarget} · بقي ${progress.remainingDaysInCycle} أيام",
                        color = if (progress.isMet) WirdAccent else WirdMuted,
                        fontSize = 12.sp,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { signDialogFor = wird.id },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) { Text("إمضاء", fontSize = 11.sp) }
                    if (progress.paused) {
                        TextButton(onClick = { onResume(wird.id) }) {
                            Text("استئناف", color = WirdAccent, fontSize = 11.sp)
                        }
                    } else {
                        TextButton(onClick = { onPause(wird.id) }) {
                            Text("إيقاف مؤقت", color = WirdMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        if (ui.actsToday.isNotEmpty()) {
            Text("أفعال اليوم", color = WirdMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            ui.actsToday.forEach { (act, signedIds) ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0E1B17), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (act.kind == WirdActKind.MEASURED) {
                                "جلسة مقاسة: ${act.focusSeconds / 60} د" + (act.note?.let { " · $it" } ?: "")
                            } else {
                                "إمضاء صريح" + (act.note?.let { " · $it" } ?: "")
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                        if (act.kind == WirdActKind.DECLARED) {
                            TextButton(
                                onClick = { onDeleteDeclaredAct(act.id) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) { Text("حذف", color = WirdDanger, fontSize = 11.sp) }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ui.allCommitments.forEach { wird ->
                            val isSigned = wird.id in signedIds
                            FilterChip(
                                selected = isSigned,
                                onClick = { onToggleSign(act.id, wird.id, !isSigned) },
                                label = { Text(wird.name, fontSize = 11.sp) },
                            )
                        }
                    }
                }
            }
        }
    }

    // Multi-intention dialog: ONLY the opened commitment is pre-selected.
    signDialogFor?.let { openedId ->
        var selected by remember(openedId) { mutableStateOf(setOf(openedId)) }
        AlertDialog(
            onDismissRequest = { signDialogFor = null },
            title = { Text("إمضاء فعل اليوم", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "لا يُستنتج أي عهد آخر: اختر العهود التي تنويها صراحة.",
                        color = WirdFaint,
                        fontSize = 12.sp,
                    )
                    ui.allCommitments.forEach { wird ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = wird.id in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + wird.id else selected - wird.id
                                },
                            )
                            Text(wird.name, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (selected.isNotEmpty()) onDeclare(selected)
                        signDialogFor = null
                    },
                    enabled = selected.isNotEmpty(),
                ) { Text("تأكيد الإمضاء", color = WirdAccent) }
            },
            dismissButton = {
                TextButton(onClick = { signDialogFor = null }) { Text("إلغاء") }
            },
        )
    }
}

/** Compact mirror-only Wird section displayed beside WeekStats in WeekReviewScreen. */
@Composable
fun WirdWeekReviewCard(stats: WirdWeekStats?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WirdSurface, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("الأوراد والعهود", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        if (stats == null) {
            Text("لا بيانات أوراد لهذا الأسبوع.", color = WirdFaint, fontSize = 12.sp)
        } else {
            val a = stats.anchored
            val anchoredLine = if (a.activeDays == 0 && a.pausedDays == 0) {
                "لا أيام مجدولة للأوراد المقيّدة هذا الأسبوع."
            } else {
                val ratioText = a.ratio?.let { " (${(it * 100).roundToInt()}٪)" }.orEmpty()
                "دام ${a.fulfilledDays} من ${a.activeDays} (${a.pausedDays} موقوفة)$ratioText"
            }
            Text(anchoredLine, color = WirdMuted, fontSize = 13.sp)
            if (a.fulfilledDays > 0) {
                Text(
                    "مقاسة: ${a.measuredFulfilledDays} · إمضاء: ${a.declaredFulfilledDays}" +
                        (a.minFulfilledMinutes?.let { " · أدنى يوم مقاس: $it د" } ?: ""),
                    color = WirdFaint,
                    fontSize = 11.sp,
                )
            }
            val q = stats.quotas
            if (q.activeCycles > 0) {
                Text(
                    "دورات النصاب المكتملة: ${q.completedCycles} من ${q.activeCycles}",
                    color = WirdMuted,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

/** Editor section embedded directly inside SettingsScreen (no 6th tab). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WirdSettingsSection(
    hijriDayOffset: Int,
    onHijriOffsetChange: (Int) -> Unit,
    commitments: List<Wird>,
    onSaveWird: (Wird) -> Unit,
    onDeleteWird: (String) -> Unit,
) {
    var editorOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Wird?>(null) }
    var deleteTarget by remember { mutableStateOf<Wird?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WirdSurface, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("التقويم الهجري والأوراد", color = WirdMuted, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("إزاحة اليوم الهجري (أم القرى): ‎-2 إلى +2", color = WirdFaint, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (-2..2).forEach { offset ->
                FilterChip(
                    selected = hijriDayOffset == offset,
                    onClick = { onHijriOffsetChange(offset) },
                    label = { Text(if (offset > 0) "+$offset" else "$offset") },
                )
            }
        }

        commitments.forEach { wird ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E1B17), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(wird.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when (wird) {
                            is AnchoredWird -> "مقيّد بموعد"
                            is QuotaWird -> "نصاب (${wird.targetCount} في ${wird.cycle.arabicLabel()})"
                        },
                        color = WirdFaint,
                        fontSize = 11.sp,
                    )
                }
                TextButton(onClick = { editing = wird; editorOpen = true }) {
                    Text("تعديل", color = WirdAccent, fontSize = 12.sp)
                }
                TextButton(onClick = { deleteTarget = wird }) {
                    Text("حذف", color = WirdDanger, fontSize = 12.sp)
                }
            }
        }

        OutlinedButton(
            onClick = { editing = null; editorOpen = true },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("＋ إضافة وِرد") }
    }

    if (editorOpen) {
        WirdEditorDialog(
            initial = editing,
            nextPosition = commitments.size,
            onSave = { wird ->
                onSaveWird(wird)
                editorOpen = false
            },
            onDismiss = { editorOpen = false },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("حذف «${target.name}»؟") },
            text = {
                Text(
                    "سيُحذف العهد وفترات إيقافه وربوطه. الإمضاءات الصريحة المرتبطة به وحده ستُحذف؛ الجلسات المقاسة والأفعال المشتركة تبقى.",
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteWird(target.id)
                    deleteTarget = null
                }) { Text("حذف", color = WirdDanger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("إلغاء") }
            },
        )
    }
}

private fun WirdCycle.arabicLabel(): String = when (this) {
    WirdCycle.WEEK_SAT -> "أسبوع (السبت)"
    WirdCycle.MONTH_GREGORIAN -> "شهر ميلادي"
    WirdCycle.MONTH_HIJRI -> "شهر هجري"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WirdEditorDialog(
    initial: Wird?,
    nextPosition: Int,
    onSave: (Wird) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var isQuota by remember { mutableStateOf(initial is QuotaWird) }
    var scheduleKind by remember {
        mutableStateOf(
            when ((initial as? AnchoredWird)?.schedule) {
                is WirdSchedule.WeekDays -> "WEEK"
                is WirdSchedule.HijriDays -> "HIJRI"
                else -> "DAILY"
            },
        )
    }
    var weekDays by remember {
        mutableStateOf(((initial as? AnchoredWird)?.schedule as? WirdSchedule.WeekDays)?.days ?: setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))
    }
    var hijriDaysText by remember {
        mutableStateOf(
            (((initial as? AnchoredWird)?.schedule as? WirdSchedule.HijriDays)?.days ?: setOf(13, 14, 15))
                .sorted().joinToString(","),
        )
    }
    var timed by remember { mutableStateOf((initial as? AnchoredWird)?.requirement is WirdRequirement.Timed) }
    var minMinutesText by remember {
        mutableStateOf((((initial as? AnchoredWird)?.requirement as? WirdRequirement.Timed)?.minMinutes ?: 15).toString())
    }
    var notify by remember { mutableStateOf((initial as? AnchoredWird)?.notify ?: false) }
    val initialReminder: WirdReminder? =
        (initial as? AnchoredWird)?.reminder ?: (initial as? QuotaWird)?.cycleEndReminder?.at
    var remType by remember {
        mutableStateOf(
            when (initialReminder) {
                is WirdReminder.AfterPrayer -> "PRAYER"
                is WirdReminder.PreviousEvening -> "EVENING"
                else -> "CLOCK"
            },
        )
    }
    var clockText by remember {
        val t = (initialReminder as? WirdReminder.AtClock)?.time ?: LocalTime.of(6, 0)
        mutableStateOf(ManualEntry.formatClock(t.hour * 60 + t.minute))
    }
    var prayerId by remember {
        val p = (initialReminder as? WirdReminder.AfterPrayer)?.prayerId
            ?: (initialReminder as? WirdReminder.PreviousEvening)?.prayerId
            ?: PrayerId.FAJR
        mutableStateOf(p)
    }
    var offsetText by remember {
        val o = (initialReminder as? WirdReminder.AfterPrayer)?.offsetMinutes
            ?: (initialReminder as? WirdReminder.PreviousEvening)?.offsetMinutes ?: 0
        mutableStateOf(o.toString())
    }
    var cycle by remember { mutableStateOf((initial as? QuotaWird)?.cycle ?: WirdCycle.MONTH_HIJRI) }
    var targetText by remember { mutableStateOf(((initial as? QuotaWird)?.targetCount ?: 3).toString()) }
    var quotaRemind by remember { mutableStateOf((initial as? QuotaWird)?.cycleEndReminder != null) }
    var daysBeforeText by remember {
        mutableStateOf(((initial as? QuotaWird)?.cycleEndReminder?.daysBeforeEnd ?: 3).toString())
    }
    var error by remember { mutableStateOf<String?>(null) }

    fun buildReminder(): WirdReminder? = when (remType) {
        "CLOCK" -> {
            val m = ManualEntry.parseClock(clockText) ?: return null
            WirdReminder.AtClock(LocalTime.of(m / 60, m % 60))
        }
        "PRAYER" -> WirdReminder.AfterPrayer(prayerId, ManualEntry.normalizeDigits(offsetText).toIntOrNull() ?: 0)
        else -> {
            val p = if (prayerId == PrayerId.MAGHRIB || prayerId == PrayerId.ISHA) prayerId else PrayerId.ISHA
            WirdReminder.PreviousEvening(p, ManualEntry.normalizeDigits(offsetText).toIntOrNull() ?: 0)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "إضافة وِرد" else "تعديل وِرد", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                error?.let { Text(it, color = WirdDanger, fontSize = 12.sp) }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم الوِرد") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !isQuota, onClick = { isQuota = false }, label = { Text("مقيّد بموعد") })
                    FilterChip(selected = isQuota, onClick = { isQuota = true }, label = { Text("نصاب في دورة") })
                }
                if (!isQuota) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = scheduleKind == "DAILY", onClick = { scheduleKind = "DAILY" }, label = { Text("يومي") })
                        FilterChip(selected = scheduleKind == "WEEK", onClick = { scheduleKind = "WEEK" }, label = { Text("أيام أسبوع") })
                        FilterChip(selected = scheduleKind == "HIJRI", onClick = { scheduleKind = "HIJRI" }, label = { Text("أيام هجرية") })
                    }
                    if (scheduleKind == "WEEK") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            DayOfWeek.values().forEach { d ->
                                FilterChip(
                                    selected = d in weekDays,
                                    onClick = { weekDays = if (d in weekDays) weekDays - d else weekDays + d },
                                    label = { Text(d.name.take(3), fontSize = 10.sp) },
                                )
                            }
                        }
                    } else if (scheduleKind == "HIJRI") {
                        OutlinedTextField(
                            value = hijriDaysText,
                            onValueChange = { hijriDaysText = it },
                            label = { Text("الأيام الهجرية (مثال: 13,14,15)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = timed, onCheckedChange = { timed = it })
                        Text("  مرتبط بدقائق (1–120)", fontSize = 12.sp)
                    }
                    if (timed) {
                        OutlinedTextField(
                            value = minMinutesText,
                            onValueChange = { minMinutesText = it },
                            label = { Text("الحد الأدنى بالدقائق") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = notify, onCheckedChange = { notify = it })
                        Text("  تفعيل التذكير", fontSize = 12.sp)
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WirdCycle.entries.forEach { c ->
                            FilterChip(selected = cycle == c, onClick = { cycle = c }, label = { Text(c.arabicLabel(), fontSize = 11.sp) })
                        }
                    }
                    OutlinedTextField(
                        value = targetText,
                        onValueChange = { targetText = it },
                        label = { Text("النصاب (1..${cycle.maxDays})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = quotaRemind, onCheckedChange = { quotaRemind = it })
                        Text("  تذكير قرب نهاية الدورة", fontSize = 12.sp)
                    }
                    if (quotaRemind) {
                        OutlinedTextField(
                            value = daysBeforeText,
                            onValueChange = { daysBeforeText = it },
                            label = { Text("قبل النهاية بـ (1..7 أيام)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if ((!isQuota && notify) || (isQuota && quotaRemind)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = remType == "CLOCK", onClick = { remType = "CLOCK" }, label = { Text("ساعة") })
                        FilterChip(selected = remType == "PRAYER", onClick = { remType = "PRAYER" }, label = { Text("بعد صلاة") })
                        FilterChip(selected = remType == "EVENING", onClick = { remType = "EVENING" }, label = { Text("مساء اليوم السابق") })
                    }
                    if (remType == "CLOCK") {
                        OutlinedTextField(
                            value = clockText,
                            onValueChange = { clockText = it },
                            label = { Text("الوقت (HH:mm)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        val opts = if (remType == "EVENING") listOf(PrayerId.MAGHRIB, PrayerId.ISHA) else PrayerId.five
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            opts.forEach { p ->
                                FilterChip(selected = prayerId == p, onClick = { prayerId = p }, label = { Text(p.arabicName, fontSize = 11.sp) })
                            }
                        }
                        OutlinedTextField(
                            value = offsetText,
                            onValueChange = { offsetText = it },
                            label = { Text("الإزاحة بالدقائق") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val created = initial?.createdAt ?: Instant.now()
                val id = initial?.id ?: com.nizam.core.data.Ids.new()
                val pos = initial?.position ?: nextPosition
                val built = runCatching {
                    if (!isQuota) {
                        val sched = when (scheduleKind) {
                            "WEEK" -> WirdSchedule.WeekDays(weekDays)
                            "HIJRI" -> WirdSchedule.HijriDays(
                                hijriDaysText.split(',').filter { it.isNotBlank() }
                                    .map { ManualEntry.normalizeDigits(it.trim()).toInt() }.toSet(),
                            )
                            else -> WirdSchedule.Daily
                        }
                        val req = if (timed) {
                            WirdRequirement.Timed(ManualEntry.normalizeDigits(minMinutesText).toInt())
                        } else {
                            WirdRequirement.CheckedOnly
                        }
                        val rem = if (notify) buildReminder() else null
                        AnchoredWird(id, name.trim(), sched, req, rem, notify, created, pos)
                    } else {
                        val target = ManualEntry.normalizeDigits(targetText).toInt()
                        val endRem = if (quotaRemind) {
                            val d = ManualEntry.normalizeDigits(daysBeforeText).toInt()
                            val at = buildReminder() ?: error("تحقق من وقت التذكير")
                            CycleEndReminder(d, at)
                        } else null
                        QuotaWird(id, name.trim(), target, cycle, endRem, created, pos)
                    }
                }
                built.onSuccess { onSave(it) }.onFailure { error = it.message ?: "تحقق من المدخلات" }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}
