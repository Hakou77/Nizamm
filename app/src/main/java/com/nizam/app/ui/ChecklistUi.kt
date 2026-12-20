package com.nizam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.app.R
import com.nizam.core.data.ChecklistItem
import com.nizam.core.data.ChecklistView
import com.nizam.core.data.EstimateAccuracySummary
import kotlin.math.roundToInt

private val ClSurface = Color(0xFF12241D)
private val ClCardBg = Color(0xFF0E1B17)
private val ClAccent = Color(0xFF64D2A0)
private val ClMuted = Color(0xFFB7E4D0)
private val ClFaint = Color(0x88FFFFFF)
private val ClWarn = Color(0xFFE8C468)
private val ClDanger = Color(0xFFFF8A80)

@Composable
fun TaskChecklistDialog(
    taskTitle: String,
    checklists: List<ChecklistView>,
    onCreateChecklist: (title: String) -> Unit,
    onRenameChecklist: (checklistId: String, title: String) -> Unit,
    onDeleteChecklist: (checklistId: String) -> Unit,
    onAddItem: (checklistId: String, text: String) -> Unit,
    onToggleItem: (itemId: String, done: Boolean) -> Unit,
    onRenameItem: (itemId: String, text: String) -> Unit,
    onDeleteItem: (itemId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newListTitle by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("قوائم: ${taskTitle.take(28)}", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.checklist_note_no_auto_complete),
                    color = ClFaint,
                    fontSize = 11.sp,
                )

                checklists.forEach { view ->
                    ChecklistBlock(
                        view = view,
                        onRenameChecklist = { newTitle -> onRenameChecklist(view.checklist.id, newTitle) },
                        onDeleteChecklist = { onDeleteChecklist(view.checklist.id) },
                        onAddItem = { text -> onAddItem(view.checklist.id, text) },
                        onToggleItem = onToggleItem,
                        onRenameItem = onRenameItem,
                        onDeleteItem = onDeleteItem,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = newListTitle,
                        onValueChange = { newListTitle = it },
                        label = { Text("قائمة جديدة") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val clean = newListTitle.trim()
                            if (clean.isNotEmpty()) {
                                onCreateChecklist(clean)
                                newListTitle = ""
                            }
                        },
                        enabled = newListTitle.isNotBlank(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) { Text("＋", fontSize = 14.sp) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق", color = ClAccent) }
        },
    )
}

@Composable
fun DayChecklistsCard(
    checklists: List<ChecklistView>,
    onCreateChecklist: (title: String) -> Unit,
    onRenameChecklist: (checklistId: String, title: String) -> Unit,
    onDeleteChecklist: (checklistId: String) -> Unit,
    onAddItem: (checklistId: String, text: String) -> Unit,
    onToggleItem: (itemId: String, done: Boolean) -> Unit,
    onRenameItem: (itemId: String, text: String) -> Unit,
    onDeleteItem: (itemId: String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var newListTitle by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ClSurface, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (checklists.isEmpty()) {
                    stringResource(R.string.checklist_day_title)
                } else {
                    "${stringResource(R.string.checklist_day_title)} (${checklists.size})"
                },
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            TextButton(
                onClick = { expanded = !expanded },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(if (expanded) "إخفاء" else "إدارة", color = ClAccent, fontSize = 12.sp)
            }
        }

        if (!expanded && checklists.isNotEmpty()) {
            val done = checklists.sumOf { it.doneCount }
            val total = checklists.sumOf { it.totalCount }
            Text("العناصر المؤشّرة: $done من $total", color = ClMuted, fontSize = 12.sp)
        }

        if (expanded) {
            checklists.forEach { view ->
                ChecklistBlock(
                    view = view,
                    onRenameChecklist = { newTitle -> onRenameChecklist(view.checklist.id, newTitle) },
                    onDeleteChecklist = { onDeleteChecklist(view.checklist.id) },
                    onAddItem = { text -> onAddItem(view.checklist.id, text) },
                    onToggleItem = onToggleItem,
                    onRenameItem = onRenameItem,
                    onDeleteItem = onDeleteItem,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = newListTitle,
                    onValueChange = { newListTitle = it },
                    label = { Text("عنوان قائمة يومية") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        val clean = newListTitle.trim()
                        if (clean.isNotEmpty()) {
                            onCreateChecklist(clean)
                            newListTitle = ""
                        }
                    },
                    enabled = newListTitle.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) { Text("＋ إضافة", fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun ChecklistBlock(
    view: ChecklistView,
    onRenameChecklist: (String) -> Unit,
    onDeleteChecklist: () -> Unit,
    onAddItem: (String) -> Unit,
    onToggleItem: (itemId: String, done: Boolean) -> Unit,
    onRenameItem: (itemId: String, text: String) -> Unit,
    onDeleteItem: (itemId: String) -> Unit,
) {
    var newItemText by remember(view.checklist.id) { mutableStateOf("") }
    var editingTitle by remember(view.checklist.id) { mutableStateOf(false) }
    var titleDraft by remember(view.checklist.id, view.checklist.title) { mutableStateOf(view.checklist.title) }
    var editingItem by remember { mutableStateOf<ChecklistItem?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ClCardBg, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (editingTitle) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    val clean = titleDraft.trim()
                    if (clean.isNotEmpty()) onRenameChecklist(clean)
                    editingTitle = false
                }) { Text("حفظ", color = ClAccent, fontSize = 11.sp) }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${view.checklist.title} (${view.doneCount}/${view.totalCount})",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { editingTitle = true },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) { Text("تعديل", color = ClMuted, fontSize = 11.sp) }
                TextButton(
                    onClick = onDeleteChecklist,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) { Text("حذف", color = ClDanger, fontSize = 11.sp) }
            }
        }

        view.items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = item.isDone,
                    onCheckedChange = { onToggleItem(item.id, it) },
                )
                Text(
                    text = item.text,
                    color = if (item.isDone) Color(0x66FFFFFF) else Color.White,
                    fontSize = 13.sp,
                    textDecoration = if (item.isDone) TextDecoration.LineThrough else null,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { editingItem = item },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) { Text("✎", color = ClMuted, fontSize = 12.sp) }
                TextButton(
                    onClick = { onDeleteItem(item.id) },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) { Text("×", color = ClDanger, fontSize = 13.sp) }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = newItemText,
                onValueChange = { newItemText = it },
                label = { Text("عنصر جديد") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    val clean = newItemText.trim()
                    if (clean.isNotEmpty()) {
                        onAddItem(clean)
                        newItemText = ""
                    }
                },
                enabled = newItemText.isNotBlank(),
            ) { Text("＋", color = ClAccent, fontSize = 16.sp) }
        }
    }

    editingItem?.let { item ->
        var textDraft by remember(item.id) { mutableStateOf(item.text) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("تعديل العنصر") },
            text = {
                OutlinedTextField(
                    value = textDraft,
                    onValueChange = { textDraft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = textDraft.trim()
                    if (clean.isNotEmpty()) onRenameItem(item.id, clean)
                    editingItem = null
                }) { Text("حفظ", color = ClAccent) }
            },
            dismissButton = {
                TextButton(onClick = { editingItem = null }) { Text("إلغاء") }
            },
        )
    }
}

/** Neutral estimate-vs-actual card shown inside WeekReviewScreen. */
@Composable
fun EstimateAccuracyCard(summary: EstimateAccuracySummary?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ClSurface, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            stringResource(R.string.checklist_estimate_card_title),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        if (summary == null) {
            Text(
                "لا مهام فيها تقدير ووقت تركيز فعلي معاً هذا الأسبوع.",
                color = ClFaint,
                fontSize = 12.sp,
            )
        } else {
            val totalSign = if (summary.totalDeltaMinutes > 0) "+" else ""
            val medRounded = summary.medianDeltaMinutes.roundToInt()
            val medSign = if (medRounded > 0) "+" else ""
            val deltaColor = when {
                summary.totalDeltaMinutes > 0 -> ClWarn
                summary.totalDeltaMinutes < 0 -> ClAccent
                else -> ClMuted
            }
            Text("مهام مُقاسة بتقدير: ${summary.measuredTaskCount}", color = ClMuted, fontSize = 13.sp)
            Text(
                "المقدَّر: ${summary.totalEstimatedMinutes} د · الفعلي: ${summary.totalActualMinutes} د · الفرق: $totalSign${summary.totalDeltaMinutes} د",
                color = deltaColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "وسيط الفرق: $medSign$medRounded د · أطول: ${summary.overCount} · أقصر: ${summary.underCount} · مطابق: ${summary.exactCount}",
                color = ClMuted,
                fontSize = 12.sp,
            )
            Text(stringResource(R.string.checklist_estimate_note), color = ClFaint, fontSize = 11.sp)
        }
    }
}
