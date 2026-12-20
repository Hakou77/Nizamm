package com.nizam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.core.energy.DayBlock
import com.nizam.core.planning.ArabicCalendar
import com.nizam.core.planning.BlockTemplate
import com.nizam.core.planning.ManualEntry
import java.time.LocalDate

private val TplBg = Color(0xFF0B1512)
private val TplSurface = Color(0xFF12241D)
private val TplAccent = Color(0xFF64D2A0)
private val TplMuted = Color(0xFFB7E4D0)
private val TplFaint = Color(0x88FFFFFF)
private val TplDanger = Color(0xFFFF8A80)

/**
 * User-authored block templates (inspired by TimeTune templates, but strictly
 * manual): saving snapshots the selected day's own blocks, and applying is an
 * explicit tap on the selected date. Nothing is ever applied automatically.
 */
@Composable
fun TemplatesScreen(
    templates: List<BlockTemplate>,
    selectedDate: LocalDate,
    dateLabel: String,
    dayBlocks: List<DayBlock>,
    message: UiMessage?,
    onMessageShown: () -> Unit,
    onSaveCurrentDay: (String) -> Unit,
    onApply: (String) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
) {
    val colors = darkColorScheme(
        primary = TplAccent,
        onPrimary = Color(0xFF06140F),
        background = TplBg,
        surface = TplSurface,
        onSurface = Color.White,
        onSurfaceVariant = TplMuted,
        outline = Color(0xFF4E6B5E),
    )

    MaterialTheme(colorScheme = colors) {
        val snackbarHostState = remember { SnackbarHostState() }
        var name by remember { mutableStateOf("") }
        var nameError by remember { mutableStateOf<String?>(null) }
        var deleteTarget by remember { mutableStateOf<BlockTemplate?>(null) }

        LaunchedEffect(message?.id) {
            if (message != null) {
                snackbarHostState.showSnackbar(message.text, duration = SnackbarDuration.Short)
                onMessageShown()
            }
        }

        Box(modifier = Modifier.fillMaxSize().background(TplBg)) {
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
                    Text("القوالب", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onBack) {
                        Text("رجوع إلى اليوم", color = TplMuted, fontSize = 13.sp)
                    }
                }
                Text(
                    "القالب نسخة من كتل يومٍ أنشأتَه أنت. لا يُطبَّق تلقائياً ولا على تواريخ متكررة — " +
                        "فقط عندما تختار يوماً وتضغط «طبّق».",
                    color = TplFaint,
                    fontSize = 12.sp,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TplSurface, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("حفظ من اليوم المختار", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${dateLabel.ifBlank { selectedDate.toString() }} · ${dayBlocks.size} كتلة",
                        color = TplMuted,
                        fontSize = 12.sp,
                    )
                    if (dayBlocks.isEmpty()) {
                        Text(
                            "اليوم المختار بلا كتل — أنشئ كتلة في شاشة اليوم أولاً ثم عُد لحفظها كقالب.",
                            color = TplFaint,
                            fontSize = 12.sp,
                        )
                    } else {
                        dayBlocks.sortedBy { it.startMinuteOfDay }.forEach { block ->
                            Text(
                                "• ${ManualEntry.formatClock(block.startMinuteOfDay)}–" +
                                    "${ManualEntry.formatClock(block.endMinuteOfDay)} · ${block.title}",
                                color = TplMuted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; nameError = null },
                        label = { Text("اسم القالب") },
                        placeholder = { Text("مثال: روتين الصباح") },
                        singleLine = true,
                        enabled = dayBlocks.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    nameError?.let { Text(it, color = TplDanger, fontSize = 12.sp) }
                    Button(
                        onClick = {
                            if (name.isBlank()) {
                                nameError = "اكتب اسماً للقالب أولاً."
                                return@Button
                            }
                            onSaveCurrentDay(name)
                            name = ""
                        },
                        enabled = dayBlocks.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text("احفظ كقالب من هذا اليوم", fontSize = 13.sp) }
                }

                Text(
                    "القوالب المحفوظة (${templates.size}) — تُطبَّق على: ${dateLabel.ifBlank { selectedDate.toString() }}",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (templates.isEmpty()) {
                    Text(
                        "لا قوالب بعد. أنشئ كتلاً في يومٍ ما ثم احفظها هنا لتعيد استخدامها يدوياً.",
                        color = TplFaint,
                        fontSize = 12.sp,
                    )
                }
                templates.forEach { template ->
                    TemplateCard(
                        template = template,
                        onApply = { onApply(template.id) },
                        onDeleteRequest = { deleteTarget = template },
                    )
                }
                Spacer(Modifier.height(24.dp))
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            )
        }

        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("حذف القالب؟", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "سيُحذف القالب «${target.name}» فقط. الكتل الموجودة في الأيام تبقى كما هي.",
                        color = TplMuted,
                        fontSize = 13.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        onDelete(target.id)
                        deleteTarget = null
                    }) { Text("حذف", color = TplDanger) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteTarget = null }) { Text("إلغاء") }
                },
            )
        }
    }
}

@Composable
private fun TemplateCard(
    template: BlockTemplate,
    onApply: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0F1E19), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(template.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(
            "${template.blocks.size} كتلة · ${ArabicCalendar.formatDuration(template.totalMinutes)}",
            color = TplMuted,
            fontSize = 11.sp,
        )
        template.blocks.forEach { block ->
            Text(
                "${ManualEntry.formatClock(block.startMinuteOfDay)}–" +
                    "${ManualEntry.formatClock(block.endMinuteOfDay)} · ${block.title} · " +
                    block.kind.ar + (block.energy?.let { " · ${it.ar}" } ?: ""),
                color = TplFaint,
                fontSize = 12.sp,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onApply,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) { Text("طبّق على اليوم المختار", fontSize = 12.sp) }
            TextButton(onClick = onDeleteRequest) {
                Text("حذف", color = TplDanger, fontSize = 12.sp)
            }
        }
    }
}
