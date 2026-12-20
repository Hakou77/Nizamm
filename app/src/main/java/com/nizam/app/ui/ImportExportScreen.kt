package com.nizam.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.app.R
import com.nizam.core.data.Task
import com.nizam.core.energy.Energy

private val IeBg = Color(0xFF0B1512)
private val IeSurface = Color(0xFF12241D)
private val IeCardBg = Color(0xFF0E1B17)
private val IeAccent = Color(0xFF64D2A0)
private val IeMuted = Color(0xFFB7E4D0)
private val IeFaint = Color(0x88FFFFFF)
private val IeWarn = Color(0xFFE8C468)

/**
 * Offline import/export/share hub (P7):
 *  - Explicit review queue for `energyReviewPending` tasks (zero auto-guessing).
 *  - Manual import of Markdown or shared plain text (never auto-scheduled).
 *  - One-tap export of day Markdown, weekly review Markdown, and tasks CSV via
 *    Android's share sheet or clipboard (no INTERNET or storage permissions).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportExportScreen(
    selectedDateLabel: String,
    initialSharedText: String?,
    onSharedTextConsumed: () -> Unit,
    pendingEnergyTasks: List<Task>,
    exportPreview: String,
    exportPreviewTitle: String,
    statusMessage: String?,
    onSetTaskEnergy: (taskId: String, energy: Energy) -> Unit,
    onImportMarkdown: (text: String) -> Unit,
    onImportSharedText: (text: String) -> Unit,
    onGenerateDayMarkdown: () -> Unit,
    onGenerateWeekReviewMarkdown: () -> Unit,
    onGenerateTasksCsv: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var importText by remember { mutableStateOf("") }
    var importAsShared by remember { mutableStateOf(false) }

    LaunchedEffect(initialSharedText) {
        if (!initialSharedText.isNullOrBlank()) {
            importText = initialSharedText
            importAsShared = true
            onSharedTextConsumed()
        }
    }

    val colors = darkColorScheme(
        primary = IeAccent,
        onPrimary = Color(0xFF06140F),
        background = IeBg,
        surface = IeSurface,
        onSurface = Color.White,
        onSurfaceVariant = IeMuted,
        outline = Color(0xFF4E6B5E),
    )

    MaterialTheme(colorScheme = colors) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(IeBg)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.import_export_title),
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = onBack) {
                    Text("رجوع", color = IeMuted, fontSize = 13.sp)
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage,
                    color = IeAccent,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1A3328), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            // 1. Explicit energy review queue for imported/shared tasks.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IeSurface, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (pendingEnergyTasks.isEmpty()) "مراجعة الطاقة" else "مراجعة الطاقة (${pendingEnergyTasks.size})",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (pendingEnergyTasks.isEmpty()) {
                    Text("لا مهام مستوردة تنتظر تحديد الطاقة.", color = IeFaint, fontSize = 12.sp)
                } else {
                    Text(
                        "المهام المستوردة والمشارَكة تصل بلا تخمين للطاقة. اختر مستواها بنفسك:",
                        color = IeWarn,
                        fontSize = 11.sp,
                    )
                    pendingEnergyTasks.forEach { task ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(IeCardBg, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(task.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Energy.entries.forEach { energy ->
                                    FilterChip(
                                        selected = false,
                                        onClick = { onSetTaskEnergy(task.id, energy) },
                                        label = { Text(energy.ar, fontSize = 11.sp) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Manual import (Markdown or shared plain text).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IeSurface, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("استيراد إلى الصندوق", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    "يُحفظ النص في الصندوق فقط مع وسم مراجعة الطاقة — بلا جدولة تلقائية.",
                    color = IeFaint,
                    fontSize = 11.sp,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !importAsShared,
                        onClick = { importAsShared = false },
                        label = { Text("Markdown", fontSize = 12.sp) },
                    )
                    FilterChip(
                        selected = importAsShared,
                        onClick = { importAsShared = true },
                        label = { Text("نص مشارَك", fontSize = 12.sp) },
                    )
                }
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    label = { Text("الصق النص هنا") },
                    minLines = 4,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        val raw = importText
                        if (raw.isNotBlank()) {
                            if (importAsShared) onImportSharedText(raw) else onImportMarkdown(raw)
                            importText = ""
                        }
                    },
                    enabled = importText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("استيراد إلى صندوق المهام") }
            }

            // 3. Offline exports (share / copy).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IeSurface, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("تصدير محلي", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("تُنشأ الملفات على الجهاز وتُشارك أو تُنسخ بلا إنترنت.", color = IeFaint, fontSize = 11.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = onGenerateDayMarkdown,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("اليوم ($selectedDateLabel) MD", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = onGenerateWeekReviewMarkdown,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("مراجعة الأسبوع MD", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = onGenerateTasksCsv,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("المهام CSV", fontSize = 12.sp) }
                }

                if (exportPreview.isNotBlank()) {
                    Text(exportPreviewTitle, color = IeMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = exportPreview,
                        onValueChange = {},
                        readOnly = true,
                        minLines = 5,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { sharePlainText(context, exportPreviewTitle, exportPreview) },
                            modifier = Modifier.weight(1f),
                        ) { Text("مشاركة") }
                        OutlinedButton(
                            onClick = { copyToClipboard(context, exportPreviewTitle, exportPreview) },
                            modifier = Modifier.weight(1f),
                        ) { Text("نسخ") }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun sharePlainText(context: Context, title: String, text: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(sendIntent, title)) }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    android.widget.Toast.makeText(
        context,
        context.getString(R.string.import_export_copied),
        android.widget.Toast.LENGTH_SHORT,
    ).show()
}
