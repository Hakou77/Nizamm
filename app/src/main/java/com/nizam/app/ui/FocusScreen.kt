package com.nizam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.app.rhythm.RhythmService
import com.nizam.core.planning.ManualEntry
import com.nizam.core.rhythm.CloseReason
import com.nizam.core.rhythm.EarlyExitReason
import com.nizam.core.rhythm.FocusMode
import com.nizam.core.rhythm.RhythmPhase
import com.nizam.core.rhythm.RhythmSnapshot
import com.nizam.core.wird.WirdFocusPrefill
import java.util.Locale

private val FocusBg = Color(0xFF0B1512)
private val FocusSurface = Color(0xFF12241D)
private val FocusAccent = Color(0xFF64D2A0)
private val FocusMuted = Color(0xFFB7E4D0)
private val FocusFaint = Color(0x88FFFFFF)
private val FocusDanger = Color(0xFFFF8A80)
private val BreakYellow = Color(0xFFE8C468)
private val BigBreakBlue = Color(0xFF7FB2E5)

/**
 * Ad-hoc focus mode: "what are you doing right now?" — no day block, no weekly
 * plan. The user names the work, picks a net-focus target (25 / 50 / 90 or a
 * custom 10–120) and starts. The same rhythm enforcer runs pomodoro cycles
 * underneath; breaks are optional suggestions and never pause focus, and the
 * target counts focus seconds only.
 *
 * There is no pause: leaving early closes the session and is recorded honestly
 * as an override.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusScreen(
    snapshot: RhythmSnapshot?,
    info: RhythmService.FocusInfo?,
    lastResult: RhythmService.FocusResult?,
    lastSavedLabel: String,
    lastSavedTargetMinutes: Int,
    adhanBanner: String?,
    onDismissAdhanBanner: () -> Unit,
    tasks: List<TaskRow>,
    onStart: (label: String, targetMinutes: Int, taskId: String?) -> Unit,
    onEnd: (EarlyExitReason?) -> Unit,
    onBack: () -> Unit,
    prefill: WirdFocusPrefill? = null,
    onPrefillConsumed: () -> Unit = {},
) {
    val colors = darkColorScheme(
        primary = FocusAccent,
        onPrimary = Color(0xFF06140F),
        background = FocusBg,
        surface = FocusSurface,
        onSurface = Color.White,
        onSurfaceVariant = FocusMuted,
        outline = Color(0xFF4E6B5E),
    )

    MaterialTheme(colorScheme = colors) {
        var endConfirm by remember { mutableStateOf(false) }
        var selectedReason by remember { mutableStateOf<EarlyExitReason?>(null) }

        Box(modifier = Modifier.fillMaxSize().background(FocusBg)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("وضع التركيز", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onBack) {
                        Text("رجوع إلى اليوم", color = FocusMuted, fontSize = 13.sp)
                    }
                }

                if (!adhanBanner.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1A3328), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            adhanBanner,
                            color = FocusMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissAdhanBanner) {
                            Text("حسناً", color = FocusAccent, fontSize = 12.sp)
                        }
                    }
                }

                when {
                    snapshot == null -> FocusSetup(
                        tasks = tasks,
                        lastResult = lastResult,
                        lastSavedLabel = lastSavedLabel,
                        lastSavedTargetMinutes = lastSavedTargetMinutes,
                        prefill = prefill,
                        onPrefillConsumed = onPrefillConsumed,
                        onStart = onStart,
                    )
                    info == null -> BlockSessionNotice(snapshot)
                    else -> FocusRunning(
                        snapshot = snapshot,
                        info = info,
                        onEndRequest = {
                            selectedReason = null
                            endConfirm = true
                        },
                    )
                }
            }
        }

        if (endConfirm) {
            AlertDialog(
                onDismissRequest = { endConfirm = false },
                title = { Text("إنهاء جلسة التركيز مبكراً؟", fontWeight = FontWeight.Bold) },
                text = {
                    val inBreak = snapshot?.phase == RhythmPhase.SHORT_BREAK ||
                        snapshot?.phase == RhythmPhase.BIG_BREAK
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (inBreak) {
                                "سيُحفظ الوقت الفعلي كما هو، وتُسجَّل كقرار خروج."
                            } else {
                                "سيُحفظ الوقت الفعلي كما هو في قرارات الخروج."
                            },
                            color = FocusMuted,
                            fontSize = 13.sp,
                        )
                        EarlyExitReasonPicker(
                            selected = selectedReason,
                            onSelect = { selectedReason = it },
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val reason = selectedReason
                        endConfirm = false
                        onEnd(reason)
                    }) { Text("إنهاء", color = FocusDanger) }
                },
                dismissButton = {
                    TextButton(onClick = { endConfirm = false }) { Text("متابعة") }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusSetup(
    tasks: List<TaskRow>,
    lastResult: RhythmService.FocusResult?,
    lastSavedLabel: String,
    lastSavedTargetMinutes: Int,
    prefill: WirdFocusPrefill?,
    onPrefillConsumed: () -> Unit,
    onStart: (label: String, targetMinutes: Int, taskId: String?) -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var selectedPreset by remember { mutableStateOf(FocusMode.presets.first()) }
    var customText by remember { mutableStateOf("") }
    var selectedTaskId by remember { mutableStateOf<String?>(null) }
    var labelError by remember { mutableStateOf(false) }

    // Wird recall only populates the form from the user's own commitment name —
    // it never starts a session; the user still reviews and presses "ابدأ التركيز".
    LaunchedEffect(prefill) {
        val target = prefill ?: return@LaunchedEffect
        label = target.label
        labelError = false
        val minutes = target.targetMinutes
        if (minutes != null) {
            if (minutes in FocusMode.presets) {
                selectedPreset = minutes
                customText = ""
            } else if (minutes in FocusMode.MIN_TARGET_MINUTES..FocusMode.MAX_TARGET_MINUTES) {
                customText = minutes.toString()
            }
        }
        onPrefillConsumed()
    }

    val customMinutes = customText.trim().takeIf { it.isNotEmpty() }
        ?.let { ManualEntry.normalizeDigits(it).toIntOrNull() }
    val targetError = if (customText.isNotBlank() && customMinutes == null) {
        "أدخل رقماً بين ${FocusMode.MIN_TARGET_MINUTES} و${FocusMode.MAX_TARGET_MINUTES}."
    } else if (customMinutes != null &&
        customMinutes !in FocusMode.MIN_TARGET_MINUTES..FocusMode.MAX_TARGET_MINUTES
    ) {
        "المدة المخصصة يجب أن تكون بين ${FocusMode.MIN_TARGET_MINUTES} و${FocusMode.MAX_TARGET_MINUTES} دقيقة."
    } else {
        null
    }
    val targetMinutes = if (customText.isNotBlank()) customMinutes ?: 0 else selectedPreset

    lastResult?.let { result ->
        val reasonText = when (result.reason) {
            CloseReason.TARGET_REACHED -> "بلغت الهدف"
            CloseReason.CAP_REACHED -> "توقفت عند سقف الموجة"
            CloseReason.USER_ENDED -> "أنهيتها مبكراً"
            CloseReason.INTEGRITY_GAP -> "انقطعت الجلسة"
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(FocusSurface, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("آخر جلسة", color = FocusMuted, fontSize = 12.sp)
            Text(
                "«${result.label}» · ${result.focusMinutes} من ${result.targetMinutes} دقيقة تركيز",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(reasonText, color = FocusFaint, fontSize = 12.sp)
        }
    }

    Text(
        "اكتب ما ستفعله الآن، اختر مدة التركيز الصافي، وابدأ. لا تحتاج إلى كتلة في خطتك ولا إلى تخطيط الأسبوع.",
        color = FocusFaint,
        fontSize = 12.sp,
    )

    if (lastSavedLabel.isNotBlank()) {
        OutlinedButton(
            onClick = {
                label = lastSavedLabel
                labelError = false
                if (lastSavedTargetMinutes in FocusMode.presets) {
                    selectedPreset = lastSavedTargetMinutes
                    customText = ""
                } else if (lastSavedTargetMinutes in FocusMode.MIN_TARGET_MINUTES..FocusMode.MAX_TARGET_MINUTES) {
                    customText = lastSavedTargetMinutes.toString()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "إعادة آخر تسمية: «${lastSavedLabel.take(28)}» · ${lastSavedTargetMinutes}د",
                color = FocusMuted,
                fontSize = 12.sp,
            )
        }
    }

    OutlinedTextField(
        value = label,
        onValueChange = { label = it; labelError = false },
        label = { Text("ماذا ستفعل الآن؟") },
        singleLine = true,
        isError = labelError,
        supportingText = if (labelError) {
            { Text("اكتب اسماً قصيراً لما ستركّز عليه.") }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    )

    Text("مدة التركيز الصافي", color = FocusMuted, fontSize = 12.sp)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FocusMode.presets.forEach { preset ->
            FilterChip(
                selected = customText.isBlank() && selectedPreset == preset,
                onClick = {
                    selectedPreset = preset
                    customText = ""
                },
                label = { Text("$preset د") },
            )
        }
    }
    OutlinedTextField(
        value = customText,
        onValueChange = { customText = it },
        label = { Text("أو مدة مخصصة (${FocusMode.MIN_TARGET_MINUTES}–${FocusMode.MAX_TARGET_MINUTES} دقيقة)") },
        singleLine = true,
        isError = targetError != null,
        supportingText = targetError?.let { error -> { Text(error) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )

    if (tasks.isNotEmpty()) {
        Text("اربط الجلسة بمهمة (اختياري) — ستُضاف دقائق التركيز إلى تقديرها الفعلي.", color = FocusMuted, fontSize = 12.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = selectedTaskId == null,
                onClick = { selectedTaskId = null },
                label = { Text("بدون مهمة") },
            )
            tasks.forEach { task ->
                FilterChip(
                    selected = selectedTaskId == task.id,
                    onClick = {
                        selectedTaskId = task.id
                        if (label.isBlank()) label = task.title
                        labelError = false
                    },
                    label = { Text(task.title.take(24)) },
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(FocusSurface, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("كيف تعمل الجلسة؟", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(
            "• كل 25 دقيقة تركيز يُقترح عليك اختيارياً راحة 5 دقائق، وبعد 3 دورات راحة كبيرة 18 دقيقة.\n" +
                "• الراحة اقتراح لا إلزام: التركيز لا يتوقف إن أكملت، ولا يُحتسب عليك شيء.\n" +
                "• الهدف يُحسب بدقائق التركيز الفعلية فقط، والجلسة تُغلق عند بلوغه.\n" +
                "• لا يوجد إيقاف مؤقت: عند الإنهاء المبكر سيُحفظ الوقت الفعلي كما هو كقرار خروج.",
            color = FocusFaint,
            fontSize = 11.sp,
        )
        WhyInfoLine("دورة 25/5", BioWhy.POMODORO)
        WhyInfoLine("سقف 90–120 دقيقة", BioWhy.ULTRADIAN_CAP)
        WhyInfoLine("قاعدة العين 20-20-20", BioWhy.EYE_20_20_20)
        WhyInfoLine("الوقفة كل 20 دقيقة", BioWhy.POSTURE)
        WhyInfoLine("تعافي 15 دقيقة بعد الكتلة", BioWhy.RECOVERY_15)
    }

    Button(
        onClick = {
            if (label.isBlank()) {
                labelError = true
            } else {
                onStart(label.trim(), targetMinutes, selectedTaskId)
            }
        },
        enabled = targetError == null && targetMinutes in FocusMode.MIN_TARGET_MINUTES..FocusMode.MAX_TARGET_MINUTES,
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        Text("ابدأ التركيز", fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BlockSessionNotice(snapshot: RhythmSnapshot) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(FocusSurface, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "توجد جلسة مرتبطة بكتلة من خطتك قيد التشغيل.",
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "تابعها من شاشة اليوم. يمكنك بدء جلسة تركيز مستقلة بعد انتهائها.",
            color = FocusMuted,
            fontSize = 12.sp,
        )
        Text(
            "الحالة الحالية: ${phaseLabel(snapshot.phase)} · ${snapshot.focusTotal.toMinutes()} دقيقة تركيز",
            color = FocusFaint,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun FocusRunning(
    snapshot: RhythmSnapshot,
    info: RhythmService.FocusInfo,
    onEndRequest: () -> Unit,
) {
    val accent = when (snapshot.phase) {
        RhythmPhase.FOCUS -> FocusAccent
        RhythmPhase.SHORT_BREAK -> BreakYellow
        RhythmPhase.BIG_BREAK -> BigBreakBlue
        else -> FocusMuted
    }
    val focusDone = snapshot.focusTotal.toMinutes().toInt().coerceAtLeast(0)
    val fraction = if (info.targetMinutes > 0) {
        (focusDone.toFloat() / info.targetMinutes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            info.label,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Text("هدف ${info.targetMinutes} دقيقة تركيز صافي", color = FocusMuted, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            phaseLabel(snapshot.phase) + when (snapshot.phase) {
                RhythmPhase.FOCUS -> " · الدورة ${snapshot.cycle}"
                RhythmPhase.SHORT_BREAK -> " (اقتراح اختياري)"
                RhythmPhase.BIG_BREAK -> " (اقتراح اختياري)"
                else -> ""
            },
            color = accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            String.format(
                Locale.ROOT,
                "%02d:%02d",
                snapshot.phaseRemaining.toMinutes(),
                snapshot.phaseRemaining.seconds % 60,
            ),
            color = Color.White,
            fontSize = 52.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
        )
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .semantics { contentDescription = "تقدم التركيز نحو الهدف" },
            color = accent,
            trackColor = Color(0x33FFFFFF),
        )
        Text(
            "أنجزت $focusDone من ${info.targetMinutes} دقيقة تركيز · " +
                "الراحة الكبيرة بعد ${snapshot.cyclesUntilBigBreak} دورات",
            color = Color(0xAAFFFFFF),
            fontSize = 12.sp,
        )
        Text(
            "التركيز لا يتوقف عند 25 دقيقة — اقتراح الراحة اختياري ولا يُحتسب عليك إن أكملت. " +
                "إن أردت: 20-20-20 (انظر إلى نقطة بعيدة 20 قدماً لمدة 20 ثانية).",
            color = Color(0xCCFFFFFF),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onEndRequest) {
            Text("إنهاء الجلسة", color = FocusDanger)
        }
    }

    Text(
        "الجلسة تعمل في الخلفية حتى لو عدت إلى شاشة اليوم أو أغلقت التطبيق.",
        color = FocusFaint,
        fontSize = 11.sp,
    )
}

private fun phaseLabel(phase: RhythmPhase): String = when (phase) {
    RhythmPhase.FOCUS -> "تركيز"
    RhythmPhase.SHORT_BREAK -> "راحة قصيرة"
    RhythmPhase.BIG_BREAK -> "راحة كبيرة"
    RhythmPhase.BLOCK_ENDED -> "انتهت"
    RhythmPhase.IDLE -> "خاملة"
}
