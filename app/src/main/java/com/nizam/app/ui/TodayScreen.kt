package com.nizam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.app.R
import com.nizam.core.data.ChecklistView
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.BlockValidator
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import com.nizam.core.energy.PlacementWarning
import com.nizam.core.energy.WarningSeverity
import com.nizam.core.planning.ArabicCalendar
import com.nizam.core.planning.ManualEntry
import com.nizam.core.planning.TimelineEntry
import com.nizam.core.planning.WeekDaySummary
import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerGap
import com.nizam.core.prayer.PrayerMoment
import com.nizam.core.rhythm.EarlyExitReason
import com.nizam.core.rhythm.RhythmPhase
import com.nizam.core.rhythm.RhythmSnapshot
import com.nizam.core.wird.WirdFocusPrefill
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The Today/week screen is a *mirror*, not an advisor:
 *  - prayers are drawn as fixed anchors and the free windows between them as gaps;
 *  - blocks are containers the user created, with whatever the user put inside;
 *  - the inbox holds unplaced tasks and is always visible at the bottom;
 *  - moving a task is always an explicit manual act: long-press drag from "⠿" onto
 *    a block (or back onto the inbox), or tap the task and pick a destination.
 *
 * There is no suggestion widget, no "next best task", no generated plan, and no
 * automatic creation of anything — an empty day stays empty until the user acts.
 */
data class UiMessage(
    val id: Long,
    val text: String,
    val undoLabel: String? = null,
    val onUndo: (() -> Unit)? = null,
)

data class TodayUiState(
    val today: LocalDate = LocalDate.now(),
    val selected: LocalDate = LocalDate.now(),
    val dateLabel: String = "",
    val isToday: Boolean = true,
    val isTomorrow: Boolean = false,
    val nextPrayer: PrayerMoment? = null,
    val currentGap: PrayerGap? = null,
    val selectedPrayerDay: PrayerDay? = null,
    val exactAlarmAllowed: Boolean = true,
    val adhanBanner: String? = null,
    val now: Instant = Instant.EPOCH,
    val week: List<WeekDaySummary> = emptyList(),
    val timeline: List<TimelineEntry> = emptyList(),
    val blocks: List<DayBlock> = emptyList(),
    val blockWarnings: Map<String, List<PlacementWarning>> = emptyMap(),
    val tasksInBlock: Map<String, List<TaskRow>> = emptyMap(),
    val inbox: List<TaskRow> = emptyList(),
    val droppedTasks: List<TaskRow> = emptyList(),
    val recentTags: List<String> = emptyList(),
    val rhythm: RhythmSnapshot? = null,
    val focusTargetMinutes: Int? = null,
    val focusLabel: String? = null,
    val wirdToday: WirdTodayUi = WirdTodayUi(),
    val taskChecklistCounts: Map<String, Pair<Int, Int>> = emptyMap(),
    val checklistsByTask: Map<String, List<ChecklistView>> = emptyMap(),
    val dayChecklists: List<ChecklistView> = emptyList(),
    val message: UiMessage? = null,
)

data class TaskRow(
    val id: String,
    val title: String,
    val energy: Energy,
    val estimateMinutes: Int?,
    val needsEnergyReview: Boolean,
    val done: Boolean,
    val blockId: String? = null,
    val tags: List<String> = emptyList(),
    val actualFocusSeconds: Long = 0,
    val estimateErrorMinutes: Long? = null,
)

// ------------------------------------------------------------------ palette

private val BgColor = Color(0xFF0B1512)
private val SurfaceColor = Color(0xFF12241D)
private val AccentColor = Color(0xFF64D2A0)
private val MutedTextColor = Color(0xFFB7E4D0)
private val FaintTextColor = Color(0x88FFFFFF)
private val FadeTextColor = Color(0x66FFFFFF)
private val DangerColor = Color(0xFFFF8A80)

private const val INBOX_DROP_KEY = "__inbox__"

/** Drag state lives above the lazy list so cards can light up while a chip hovers over them. */
private class DragState {
    var task by mutableStateOf<TaskRow?>(null)
    var position by mutableStateOf(Offset.Zero)
    var hovered by mutableStateOf<String?>(null)

    fun reset() {
        task = null
        hovered = null
        position = Offset.Zero
    }
}

@Composable
fun TodayScreen(
    state: TodayUiState,
    onSelectDate: (LocalDate) -> Unit,
    onStartBlock: (DayBlock, String) -> Unit,
    onStopBlock: (EarlyExitReason?) -> Unit,
    onCreateTask: (title: String, energy: Energy, estimateMinutes: Int?, blockId: String?, tags: List<String>) -> Unit,
    onSetDone: (String, Boolean) -> Unit,
    onMoveTask: (taskId: String, blockId: String?) -> Unit,
    onArchiveTask: (String) -> Unit,
    onRestoreTask: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onCreateBlock: (kind: BlockKind, title: String, startMinute: Int, endMinute: Int, energy: Energy?) -> Unit,
    onDeleteBlock: (String) -> Unit,
    onClearDay: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onDismissAdhanBanner: () -> Unit,
    onOpenTemplates: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenFocus: () -> Unit,
    onMessageShown: () -> Unit,
    onWirdStartFocus: (WirdFocusPrefill) -> Unit = {},
    onWirdDeclare: (Set<String>) -> Unit = {},
    onWirdToggleSign: (actId: String, commitmentId: String, signed: Boolean) -> Unit = { _, _, _ -> },
    onWirdDeleteDeclaredAct: (String) -> Unit = {},
    onWirdPause: (String) -> Unit = {},
    onWirdResume: (String) -> Unit = {},
    onCreateTaskChecklist: (taskId: String, title: String) -> Unit = { _, _ -> },
    onCreateDayChecklist: (title: String) -> Unit = {},
    onRenameChecklist: (checklistId: String, title: String) -> Unit = { _, _ -> },
    onDeleteChecklist: (checklistId: String) -> Unit = {},
    onAddChecklistItem: (checklistId: String, text: String) -> Unit = { _, _ -> },
    onToggleChecklistItem: (itemId: String, done: Boolean) -> Unit = { _, _ -> },
    onRenameChecklistItem: (itemId: String, text: String) -> Unit = { _, _ -> },
    onDeleteChecklistItem: (itemId: String) -> Unit = {},
) {
    val colors = darkColorScheme(
        primary = AccentColor,
        onPrimary = Color(0xFF06140F),
        background = BgColor,
        surface = SurfaceColor,
        onSurface = Color.White,
        onSurfaceVariant = MutedTextColor,
        outline = Color(0xFF4E6B5E),
    )

    MaterialTheme(colorScheme = colors) {
        val drag = remember { DragState() }
        val bounds = remember { mutableStateMapOf<String, Rect>() }
        val listState = rememberLazyListState()
        val snackbarHostState = remember { SnackbarHostState() }
        val density = LocalDensity.current
        var listBounds by remember { mutableStateOf<Rect?>(null) }

        var taskDialogOpen by remember { mutableStateOf(false) }
        var taskDialogBlockId by remember { mutableStateOf<String?>(null) }
        var blockDialogSeed by remember { mutableStateOf<Pair<String, String>?>(null) }
        var moveTaskRow by remember { mutableStateOf<TaskRow?>(null) }
        var deleteTaskRow by remember { mutableStateOf<TaskRow?>(null) }
        var deleteBlockTarget by remember { mutableStateOf<DayBlock?>(null) }
        var clearDayConfirm by remember { mutableStateOf(false) }
        var archiveDialogOpen by remember { mutableStateOf(false) }
        var startTimerBlock by remember { mutableStateOf<DayBlock?>(null) }
        var stopConfirm by remember { mutableStateOf(false) }
        var selectedExitReason by remember { mutableStateOf<EarlyExitReason?>(null) }
        var checklistTask by remember { mutableStateOf<TaskRow?>(null) }

        val message = state.message
        LaunchedEffect(message?.id) {
            if (message != null) {
                val res = snackbarHostState.showSnackbar(
                    message = message.text,
                    actionLabel = message.undoLabel,
                    duration = if (message.undoLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                if (res == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                    message.onUndo?.invoke()
                }
                onMessageShown()
            }
        }

        val hitTest: (Offset) -> String? = { pos ->
            val hitBlock = state.blocks.firstOrNull { block -> bounds[block.id]?.contains(pos) == true }
            when {
                hitBlock != null -> hitBlock.id
                bounds[INBOX_DROP_KEY]?.contains(pos) == true -> INBOX_DROP_KEY
                else -> null
            }
        }
        val currentHitTest by rememberUpdatedState(hitTest)
        val edgePx = with(density) { 76.dp.toPx() }
        val scrollStepPx = with(density) { 18.dp.toPx() }

        // Auto-scroll the day timeline while a dragged task hovers near its top/bottom
        // edge; after each scroll the hit target under the finger is recomputed.
        LaunchedEffect(drag.task != null) {
            if (drag.task == null) return@LaunchedEffect
            while (drag.task != null) {
                val pos = drag.position
                val viewport = listBounds
                if (viewport != null && pos.x in viewport.left..viewport.right) {
                    var scrolled = false
                    if (pos.y < viewport.top + edgePx) {
                        listState.scrollBy(-scrollStepPx)
                        scrolled = true
                    } else if (pos.y > viewport.bottom - edgePx) {
                        listState.scrollBy(scrollStepPx)
                        scrolled = true
                    }
                    if (scrolled) drag.hovered = currentHitTest(drag.position)
                }
                delay(16L)
            }
        }

        val dropHandler: (TaskRow, String) -> Unit = { task, key ->
            val targetBlockId = if (key == INBOX_DROP_KEY) null else key
            if (targetBlockId != task.blockId) onMoveTask(task.id, targetBlockId)
        }
        val rhythmRunning = state.rhythm?.let {
            it.phase == RhythmPhase.FOCUS ||
                it.phase == RhythmPhase.SHORT_BREAK ||
                it.phase == RhythmPhase.BIG_BREAK
        } == true
        val dragChipX = with(density) { 78.dp.toPx() }
        val dragChipY = with(density) { 96.dp.toPx() }

        Box(modifier = Modifier.fillMaxSize().background(BgColor)) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("نِظام", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = onOpenFocus,
                                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp),
                            ) { Text("تركيز", color = AccentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            TextButton(
                                onClick = onOpenReview,
                                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp),
                            ) { Text("المراجعة", color = MutedTextColor, fontSize = 12.sp) }
                            TextButton(
                                onClick = onOpenTemplates,
                                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp),
                            ) { Text("القوالب", color = MutedTextColor, fontSize = 12.sp) }
                            TextButton(
                                onClick = onOpenSettings,
                                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp),
                            ) { Text("الإعدادات", color = MutedTextColor, fontSize = 12.sp) }
                        }
                    }
                    if (!state.exactAlarmAllowed) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .background(Color(0xFF2B2412), RoundedCornerShape(10.dp))
                                .border(1.dp, Color(0x66E8C468), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "قد يتأخر الأذان دقائق — اضبط الصلاحية",
                                color = Color(0xFFFFD8A8),
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onOpenExactAlarmSettings,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) { Text("ضبط", color = Color(0xFFE8C468), fontSize = 11.sp) }
                        }
                    }
                    if (!state.adhanBanner.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .background(Color(0xFF1A3328), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                state.adhanBanner,
                                color = MutedTextColor,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onDismissAdhanBanner,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) { Text("حسناً", color = AccentColor, fontSize = 11.sp) }
                        }
                    }
                    if (state.nextPrayer != null) {
                        NowHeroCard(state.nextPrayer, state.currentGap, state.now)
                    }
                    Spacer(Modifier.height(6.dp))
                    WeekStrip(state, onSelectDate)
                    Spacer(Modifier.height(8.dp))
                    val activeRhythm = state.rhythm
                    if (activeRhythm != null) {
                        RhythmCard(
                            snapshot = activeRhythm,
                            blockTitle = state.blocks.firstOrNull { it.id == activeRhythm.blockId }?.title,
                            focusTargetMinutes = state.focusTargetMinutes,
                            focusLabel = state.focusLabel,
                            onStopRequest = {
                                selectedExitReason = null
                                stopConfirm = true
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    DayHeader(
                        state = state,
                        onAddBlock = { blockDialogSeed = "08:00" to "10:00" },
                        onOpenFocus = onOpenFocus,
                        onClearDayRequest = { clearDayConfirm = true },
                    )
                    Spacer(Modifier.height(8.dp))
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { listBounds = it.boundsInRoot() }
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 10.dp),
                ) {
                    if (!state.wirdToday.isEmpty) {
                        item(key = "wird-today") {
                            WirdTodayCard(
                                ui = state.wirdToday,
                                onStartFocus = onWirdStartFocus,
                                onDeclare = onWirdDeclare,
                                onToggleSign = onWirdToggleSign,
                                onDeleteDeclaredAct = onWirdDeleteDeclaredAct,
                                onPause = onWirdPause,
                                onResume = onWirdResume,
                            )
                        }
                    }
                    item(key = "day-checklists") {
                        DayChecklistsCard(
                            checklists = state.dayChecklists,
                            onCreateChecklist = onCreateDayChecklist,
                            onRenameChecklist = onRenameChecklist,
                            onDeleteChecklist = onDeleteChecklist,
                            onAddItem = onAddChecklistItem,
                            onToggleItem = onToggleChecklistItem,
                            onRenameItem = onRenameChecklistItem,
                            onDeleteItem = onDeleteChecklistItem,
                        )
                    }
                    if (state.blocks.isEmpty()) {
                        item(key = "empty-day-hint") { EmptyDayHint() }
                    }
                    items(items = state.timeline, key = { timelineKey(it) }) { entry ->
                        when (entry) {
                            is TimelineEntry.Anchor -> AnchorRow(entry)
                            is TimelineEntry.Gap -> GapRow(
                                entry = entry,
                                onAddBlock = { startMinute, endMinute ->
                                    blockDialogSeed = ManualEntry.formatClock(startMinute) to
                                        ManualEntry.formatClock(endMinute)
                                },
                            )
                            is TimelineEntry.Block -> BlockCard(
                                block = entry.block,
                                warnings = state.blockWarnings[entry.block.id].orEmpty(),
                                tasks = state.tasksInBlock[entry.block.id].orEmpty(),
                                isToday = state.isToday,
                                rhythmRunning = rhythmRunning,
                                drag = drag,
                                hovered = drag.task != null && drag.hovered == entry.block.id,
                                registerBounds = { bounds[entry.block.id] = it },
                                hitTest = hitTest,
                                onStart = { startTimerBlock = entry.block },
                                onToggleDone = onSetDone,
                                onMoveRequest = { moveTaskRow = it },
                                onAddTask = {
                                    taskDialogBlockId = entry.block.id
                                    taskDialogOpen = true
                                },
                                onDeleteBlock = { deleteBlockTarget = entry.block },
                                onDropTask = dropHandler,
                                taskChecklistCounts = state.taskChecklistCounts,
                                onOpenChecklists = { checklistTask = it },
                            )
                        }
                    }
                }

                InboxPanel(
                    inbox = state.inbox,
                    droppedCount = state.droppedTasks.size,
                    drag = drag,
                    hovered = drag.task?.blockId != null && drag.hovered == INBOX_DROP_KEY,
                    onBounds = { bounds[INBOX_DROP_KEY] = it },
                    hitTest = hitTest,
                    onDropTask = dropHandler,
                    onAddTask = {
                        taskDialogBlockId = null
                        taskDialogOpen = true
                    },
                    onOpenArchive = { archiveDialogOpen = true },
                    onToggleDone = onSetDone,
                    onMoveRequest = { moveTaskRow = it },
                    taskChecklistCounts = state.taskChecklistCounts,
                    onOpenChecklists = { checklistTask = it },
                )
            }

            // The dragged chip follows the finger; it never intercepts touches.
            drag.task?.let { dragged ->
                Row(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                drag.position.x.roundToInt() - dragChipX.roundToInt(),
                                drag.position.y.roundToInt() - dragChipY.roundToInt(),
                            )
                        }
                        .widthIn(max = 180.dp)
                        .background(Color(0xFF24483A), RoundedCornerShape(10.dp))
                        .border(1.dp, AccentColor, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        dragged.title,
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            )
        }

        if (taskDialogOpen) {
            TaskDialog(
                initialBlockId = taskDialogBlockId,
                blocks = state.blocks,
                recentTags = state.recentTags,
                onConfirm = { title, energy, estimate, blockId, tags ->
                    onCreateTask(title, energy, estimate, blockId, tags)
                    taskDialogOpen = false
                },
                onDismiss = { taskDialogOpen = false },
            )
        }
        blockDialogSeed?.let { (start, end) ->
            BlockDialog(
                date = state.selected,
                initialStart = start,
                initialEnd = end,
                existingBlocks = state.blocks,
                prayerDay = state.selectedPrayerDay,
                onConfirm = { kind, title, startMinute, endMinute, energy ->
                    onCreateBlock(kind, title, startMinute, endMinute, energy)
                    blockDialogSeed = null
                },
                onDismiss = { blockDialogSeed = null },
            )
        }
        moveTaskRow?.let { task ->
            MoveTaskDialog(
                task = task,
                blocks = state.blocks,
                onMove = { id, blockId -> onMoveTask(id, blockId) },
                onArchive = { toArchive ->
                    moveTaskRow = null
                    onArchiveTask(toArchive.id)
                },
                onDelete = { toDelete ->
                    moveTaskRow = null
                    deleteTaskRow = toDelete
                },
                onDismiss = { moveTaskRow = null },
            )
        }
        if (archiveDialogOpen) {
            ArchiveTasksDialog(
                tasks = state.droppedTasks,
                onRestore = { id -> onRestoreTask(id) },
                onDelete = { toDelete ->
                    archiveDialogOpen = false
                    deleteTaskRow = toDelete
                },
                onDismiss = { archiveDialogOpen = false },
            )
        }
        if (clearDayConfirm) {
            AlertDialog(
                onDismissRequest = { clearDayConfirm = false },
                title = { Text("تفريغ اليوم؟", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "ستُحذف كتل هذا اليوم (${state.blocks.size}) وتعود مهامها إلى الصندوق دون حذف أي مهمة. يمكنك التراجع بعد التنفيذ.",
                        color = MutedTextColor,
                        fontSize = 13.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        clearDayConfirm = false
                        onClearDay()
                    }) { Text("تفريغ", color = DangerColor) }
                },
                dismissButton = {
                    TextButton(onClick = { clearDayConfirm = false }) { Text("إلغاء") }
                },
            )
        }
        deleteTaskRow?.let { task ->
            DeleteTaskConfirmDialog(
                task = task,
                onConfirm = { onDeleteTask(task.id) },
                onDismiss = { deleteTaskRow = null },
            )
        }
        deleteBlockTarget?.let { block ->
            DeleteBlockConfirmDialog(
                block = block,
                taskCount = state.tasksInBlock[block.id].orEmpty().size,
                onConfirm = {
                    onDeleteBlock(block.id)
                    deleteBlockTarget = null
                },
                onDismiss = { deleteBlockTarget = null },
            )
        }
        startTimerBlock?.let { block ->
            StartTimerDialog(
                block = block,
                tasks = state.tasksInBlock[block.id].orEmpty(),
                onStart = { taskId ->
                    onStartBlock(block, taskId)
                    startTimerBlock = null
                },
                onDismiss = { startTimerBlock = null },
            )
        }
        checklistTask?.let { target ->
            TaskChecklistDialog(
                taskTitle = target.title,
                checklists = state.checklistsByTask[target.id].orEmpty(),
                onCreateChecklist = { title -> onCreateTaskChecklist(target.id, title) },
                onRenameChecklist = onRenameChecklist,
                onDeleteChecklist = onDeleteChecklist,
                onAddItem = onAddChecklistItem,
                onToggleItem = onToggleChecklistItem,
                onRenameItem = onRenameChecklistItem,
                onDeleteItem = onDeleteChecklistItem,
                onDismiss = { checklistTask = null },
            )
        }
        if (stopConfirm) {
            AlertDialog(
                onDismissRequest = { stopConfirm = false },
                title = { Text("إنهاء الجلسة مبكراً؟", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "سيُحفظ الوقت الفعلي كما هو وتُغلق الكتلة كقرار خروج. " +
                                "التركيز يستمر حتى السقف والراحة اقتراح اختياري.",
                            color = MutedTextColor,
                            fontSize = 13.sp,
                        )
                        EarlyExitReasonPicker(
                            selected = selectedExitReason,
                            onSelect = { selectedExitReason = it },
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val reason = selectedExitReason
                        stopConfirm = false
                        onStopBlock(reason)
                    }) { Text("إنهاء", color = DangerColor) }
                },
                dismissButton = {
                    TextButton(onClick = { stopConfirm = false }) { Text("متابعة") }
                },
            )
        }
    }
}

// ------------------------------------------------------------------ header / week

private fun timelineKey(entry: TimelineEntry): String = when (entry) {
    is TimelineEntry.Anchor -> "a-${entry.moment.id}-${entry.startMinute}"
    is TimelineEntry.Gap -> "g-${entry.from.id}-${entry.to.id}"
    is TimelineEntry.Block -> "b-${entry.block.id}"
}

private fun clockLabel(minute: Int): String = when {
    minute == 1440 -> "24:00"
    else -> ManualEntry.formatClock(Math.floorMod(minute, 1440))
}

@Composable
private fun NowHeroCard(next: PrayerMoment, currentGap: PrayerGap?, now: Instant) {
    val remainingMinutes = Duration.between(now, next.at).toMinutes().toInt()
    val gapRemainingMinutes = currentGap?.let {
        Duration.between(now, it.to.at).toMinutes().toInt().coerceAtLeast(0)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("الآن · القادمة ${next.id.arabicName}", color = MutedTextColor, fontSize = 11.sp)
            if (currentGap != null && gapRemainingMinutes != null) {
                Text(
                    "بقي من الفجوة الحالية (${currentGap.from.id.arabicName} ← ${currentGap.to.id.arabicName}): ${ArabicCalendar.formatDuration(gapRemainingMinutes)}",
                    color = FaintTextColor,
                    fontSize = 11.sp,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (remainingMinutes <= 0) "الآن" else ArabicCalendar.formatDuration(remainingMinutes),
            color = AccentColor,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun WeekStrip(state: TodayUiState, onSelectDate: (LocalDate) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { onSelectDate(state.selected.minusDays(7)) },
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text("السابق", color = MutedTextColor, fontSize = 12.sp) }

            Text(
                text = ArabicCalendar.monthYear(state.selected),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!state.isToday) {
                    TextButton(
                        onClick = { onSelectDate(state.today) },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) { Text("اليوم", color = AccentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
                TextButton(
                    onClick = { onSelectDate(state.selected.plusDays(7)) },
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) { Text("التالي", color = MutedTextColor, fontSize = 12.sp) }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.week.forEach { cell ->
                WeekChip(cell = cell, selected = cell.date == state.selected, onSelectDate = onSelectDate)
            }
        }
    }
}

@Composable
private fun RowScope.WeekChip(cell: WeekDaySummary, selected: Boolean, onSelectDate: (LocalDate) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(shape)
            .background(
                when {
                    selected -> AccentColor.copy(alpha = 0.22f)
                    cell.isToday -> Color(0xFF162A22)
                    else -> Color(0xFF0F1E19)
                },
            )
            .border(
                1.dp,
                when {
                    selected -> AccentColor.copy(alpha = 0.85f)
                    cell.isToday -> AccentColor.copy(alpha = 0.55f)
                    else -> Color.Transparent
                },
                shape,
            )
            .clickable { onSelectDate(cell.date) }
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = cell.shortWeekdayName,
            color = if (selected) AccentColor else FaintTextColor,
            fontSize = 9.sp,
            maxLines = 1,
        )
        Text(
            text = cell.dayOfMonth.toString(),
            color = if (selected) AccentColor else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier.height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(minOf(cell.blockCount, 3)) {
                Box(Modifier.size(4.dp).background(AccentColor, CircleShape))
            }
            repeat(minOf(cell.taskCount, 3)) {
                Box(Modifier.size(4.dp).background(MutedTextColor.copy(alpha = 0.55f), CircleShape))
            }
        }
    }
}

@Composable
private fun DayHeader(
    state: TodayUiState,
    onAddBlock: () -> Unit,
    onOpenFocus: () -> Unit,
    onClearDayRequest: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = state.dateLabel.ifBlank { state.selected.toString() },
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (state.isToday) Badge("اليوم", AccentColor)
                    if (state.isTomorrow) Badge("غداً", Color(0xFFE8C468))
                }
                Text(
                    text = if (state.blocks.isEmpty()) {
                        "لا كتل بعد — أنشئ كتلة يدوياً."
                    } else {
                        "الكتل: ${state.blocks.size} · الأخضر = كتل، الباهت = مهام"
                    },
                    color = FadeTextColor,
                    fontSize = 11.sp,
                )
            }
            if (state.blocks.isNotEmpty()) {
                TextButton(
                    onClick = onClearDayRequest,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                ) { Text("تفريغ اليوم", color = FaintTextColor, fontSize = 11.sp) }
            }
        }
        // Split creation control: explicit block creation vs one-tap free focus.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(
                onClick = onAddBlock,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) { Text("كتلة جديدة", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = onOpenFocus,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) { Text("تركيز الآن", color = AccentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun EmptyDayHint() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0F1E19), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("يومك فارغ من الكتل", color = MutedTextColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(
            "نِظام لا ينشئ ولا يقترح شيئاً تلقائياً. اضغط «＋ كتلة» أو زر «＋ كتلة» عند أي فترة حرة لتبدأ بنفسك.",
            color = FadeTextColor,
            fontSize = 12.sp,
        )
    }
}

// ------------------------------------------------------------------ timeline rows

@Composable
private fun AnchorRow(entry: TimelineEntry.Anchor) {
    val moment = entry.moment
    val prayer = moment.id.isPrayer
    val nextDay = entry.startMinute >= 1440
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (prayer) "🕌 ${moment.id.arabicName}" else "• ${moment.id.arabicName}",
            color = if (prayer) MutedTextColor else Color(0xFF8FBFA9),
            fontSize = 14.sp,
            fontWeight = if (prayer) FontWeight.Bold else FontWeight.Normal,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = clockLabel(entry.startMinute),
                color = if (prayer) Color.White else FaintTextColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            if (nextDay) {
                Text(" غداً", color = FadeTextColor, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun GapRow(entry: TimelineEntry.Gap, onAddBlock: (Int, Int) -> Unit) {
    val openGapBlock: () -> Unit = {
        val start = entry.startMinute.coerceIn(0, 1439)
        val end = entry.endMinute.coerceIn(start + 1, 1440)
        onAddBlock(start, end)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0E1B17))
            .clickable(onClick = openGapBlock)
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "فترة حرة · ${clockLabel(entry.startMinute)}–${clockLabel(entry.endMinute)} · " +
                ArabicCalendar.formatDuration(entry.lengthMinutes),
            color = Color(0x99B7E4D0),
            fontSize = 11.sp,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = openGapBlock,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp),
        ) { Text("＋ كتلة", color = AccentColor, fontSize = 11.sp) }
    }
}

@Composable
private fun BlockCard(
    block: DayBlock,
    warnings: List<PlacementWarning>,
    tasks: List<TaskRow>,
    isToday: Boolean,
    rhythmRunning: Boolean,
    drag: DragState,
    hovered: Boolean,
    registerBounds: (Rect) -> Unit,
    hitTest: (Offset) -> String?,
    onStart: () -> Unit,
    onToggleDone: (String, Boolean) -> Unit,
    onMoveRequest: (TaskRow) -> Unit,
    onAddTask: () -> Unit,
    onDeleteBlock: () -> Unit,
    onDropTask: (TaskRow, String) -> Unit,
    taskChecklistCounts: Map<String, Pair<Int, Int>>,
    onOpenChecklists: (TaskRow) -> Unit,
) {
    val deep = block.kind == BlockKind.DEEP_WORK
    val shape = RoundedCornerShape(14.dp)
    val base = if (deep) Color(0xFF14251F) else Color(0xFF131A1B)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (hovered) Modifier.border(2.dp, AccentColor, shape) else Modifier)
            .background(if (hovered) Color(0xFF1A3328) else base, shape)
            .onGloballyPositioned { registerBounds(it.boundsInRoot()) }
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(block.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "${ManualEntry.formatClock(block.startMinuteOfDay)}–" +
                        "${ManualEntry.formatClock(block.endMinuteOfDay)} · ${block.kind.ar}" +
                        (block.energy?.let { " · ${it.ar}" } ?: ""),
                    color = Color(0xFF8FBFA9),
                    fontSize = 12.sp,
                )
            }
            TextButton(
                onClick = onDeleteBlock,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            ) { Text("حذف", color = Color(0x99FF8A80), fontSize = 11.sp) }
        }

        warnings.forEach { warning ->
            val (icon, color) = when (warning.severity) {
                WarningSeverity.BLOCK -> "⛔" to DangerColor
                WarningSeverity.WARN -> "⚠" to Color(0xFFE8C468)
                WarningSeverity.INFO -> "ℹ" to FaintTextColor
            }
            Text(
                text = "$icon ${warning.messageAr}",
                color = color,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (tasks.isEmpty()) {
            Text(
                text = if (drag.task != null) "أفلت المهمة هنا." else "كتلة فارغة — اسحب مهمة إلى هنا أو أضف واحدة.",
                color = if (hovered) AccentColor else FadeTextColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            tasks.forEach { task ->
                TaskLine(
                    task = task,
                    drag = drag,
                    hitTest = hitTest,
                    onDrop = { key -> onDropTask(task, key) },
                    onToggleDone = onToggleDone,
                    onMoveRequest = onMoveRequest,
                    checklistCount = taskChecklistCounts[task.id],
                    onOpenChecklists = onOpenChecklists,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onAddTask,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            ) { Text("＋ مهمة", color = MutedTextColor, fontSize = 12.sp) }
            if (isToday && deep && tasks.isNotEmpty() && !rhythmRunning) {
                Button(
                    onClick = onStart,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("ابدأ العدّاد", fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun TaskLine(
    task: TaskRow,
    drag: DragState,
    hitTest: (Offset) -> String?,
    onDrop: (String) -> Unit,
    onToggleDone: (String, Boolean) -> Unit,
    onMoveRequest: (TaskRow) -> Unit,
    checklistCount: Pair<Int, Int>?,
    onOpenChecklists: (TaskRow) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DragHandle(task, drag, hitTest, onDrop)
        Checkbox(checked = task.done, onCheckedChange = { onToggleDone(task.id, it) })
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable { onMoveRequest(task) }
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = task.title,
                color = if (task.done) Color(0x55FFFFFF) else Color.White,
                fontSize = 14.sp,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
            )
            TaskMeta(task, compact = false)
        }
        TextButton(
            onClick = { onOpenChecklists(task) },
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
        ) {
            Text(
                text = if (checklistCount != null && checklistCount.second > 0) {
                    "☑ ${checklistCount.first}/${checklistCount.second}"
                } else {
                    "☑"
                },
                color = if (checklistCount != null && checklistCount.second > 0) AccentColor else FaintTextColor,
                fontSize = 11.sp,
            )
        }
        TextButton(
            onClick = { onMoveRequest(task) },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        ) { Text("نقل", color = MutedTextColor, fontSize = 11.sp) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskMeta(task: TaskRow, compact: Boolean) {
    val size = if (compact) 9.sp else 10.sp
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = if (task.needsEnergyReview) "؟ طاقة" else task.energy.ar,
                color = if (task.needsEnergyReview) Color(0xFFE8C468) else Color(0xFF8FBFA9),
                fontSize = size,
            )
            task.estimateMinutes?.let {
                Text("تقدير ~${it}د", color = FadeTextColor, fontSize = size)
            }
            if (task.actualFocusSeconds > 0) {
                val actualMinutes = task.actualFocusSeconds / 60
                Text(
                    text = if (actualMinutes == 0L) "فعلي <1د" else "فعلي ${actualMinutes}د",
                    color = MutedTextColor,
                    fontSize = size,
                )
                task.estimateErrorMinutes?.let { delta ->
                    val sign = if (delta > 0) "+" else ""
                    val color = when {
                        delta > 0 -> Color(0xFFE8C468)
                        delta < 0 -> AccentColor
                        else -> FaintTextColor
                    }
                    Text("Δ$sign${delta}د", color = color, fontSize = size)
                }
            }
            if (!compact && task.tags.isNotEmpty()) {
                Text(
                    task.tags.joinToString(" ") { "#$it" },
                    color = Color(0xFF8FBFA9),
                    fontSize = size,
                )
            }
        }
        if (!compact && task.estimateErrorMinutes != null) {
            Text("معلومة عن تقديرك، لا عنك", color = FadeTextColor, fontSize = 9.sp)
        }
    }
}

// ------------------------------------------------------------------ inbox

@Composable
private fun InboxPanel(
    inbox: List<TaskRow>,
    droppedCount: Int,
    drag: DragState,
    hovered: Boolean,
    onBounds: (Rect) -> Unit,
    hitTest: (Offset) -> String?,
    onDropTask: (TaskRow, String) -> Unit,
    onAddTask: () -> Unit,
    onOpenArchive: () -> Unit,
    onToggleDone: (String, Boolean) -> Unit,
    onMoveRequest: (TaskRow) -> Unit,
    taskChecklistCounts: Map<String, Pair<Int, Int>>,
    onOpenChecklists: (TaskRow) -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (hovered) Modifier.border(2.dp, AccentColor, shape) else Modifier)
            .background(Color(0xFF0F1F1A), shape)
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "صندوق المهام (${inbox.size})",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (inbox.isNotEmpty()) {
                    Text(
                        text = "اسحب من ⠿ إلى كتلة، أو اضغط المهمة للنقل.",
                        color = FadeTextColor,
                        fontSize = 10.sp,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (droppedCount > 0) {
                    TextButton(
                        onClick = onOpenArchive,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    ) { Text("أرشيف ($droppedCount)", color = FaintTextColor, fontSize = 11.sp) }
                }
                Button(
                    onClick = onAddTask,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("مهمة جديدة", fontSize = 12.sp) }
            }
        }
        if (inbox.isEmpty()) {
            Text(
                text = "بلا تواريخ ولا متأخرات — فارغ حتى تضيف مهمة يدوياً.",
                color = FadeTextColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 2.dp),
            ) {
                items(items = inbox, key = { it.id }) { task ->
                    InboxChip(
                        task = task,
                        drag = drag,
                        hitTest = hitTest,
                        onDrop = { key -> onDropTask(task, key) },
                        onToggleDone = onToggleDone,
                        onMoveRequest = onMoveRequest,
                        checklistCount = taskChecklistCounts[task.id],
                        onOpenChecklists = onOpenChecklists,
                    )
                }
            }
        }
    }
}

@Composable
private fun InboxChip(
    task: TaskRow,
    drag: DragState,
    hitTest: (Offset) -> String?,
    onDrop: (String) -> Unit,
    onToggleDone: (String, Boolean) -> Unit,
    onMoveRequest: (TaskRow) -> Unit,
    checklistCount: Pair<Int, Int>?,
    onOpenChecklists: (TaskRow) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .background(Color(0xFF162A22), shape)
            .border(1.dp, Color(0x224E6B5E), shape)
            .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = task.done, onCheckedChange = { onToggleDone(task.id, it) })
        Column(
            modifier = Modifier
                .widthIn(max = 150.dp)
                .clickable { onMoveRequest(task) }
                .padding(vertical = 6.dp),
        ) {
            Text(
                text = task.title,
                color = if (task.done) Color(0x55FFFFFF) else Color.White,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
            )
            TaskMeta(task, compact = true)
        }
        TextButton(
            onClick = { onOpenChecklists(task) },
            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp),
        ) {
            Text(
                text = if (checklistCount != null && checklistCount.second > 0) {
                    "☑ ${checklistCount.first}/${checklistCount.second}"
                } else {
                    "☑"
                },
                color = if (checklistCount != null && checklistCount.second > 0) AccentColor else FaintTextColor,
                fontSize = 10.sp,
            )
        }
        DragHandle(task, drag, hitTest, onDrop)
    }
}

// ------------------------------------------------------------------ drag gesture

@Composable
private fun DragHandle(
    task: TaskRow,
    drag: DragState,
    hitTest: (Offset) -> String?,
    onDrop: (String) -> Unit,
) {
    val dragLabel = stringResource(R.string.cd_drag_task)
    Box(
        modifier = Modifier
            .size(44.dp)
            .semantics { contentDescription = dragLabel }
            .taskDragHandle(task, drag, hitTest, onDrop),
        contentAlignment = Alignment.Center,
    ) {
        Text("⠿", color = Color(0x88B7E4D0), fontSize = 18.sp)
    }
}

/**
 * Long-press on the "⠿" handle starts a drag; the finger position (in root
 * coordinates) is hit-tested against the block cards / inbox panel. Releasing
 * over a target calls [onDrop] with that target key — nothing moves otherwise.
 */
@Composable
private fun Modifier.taskDragHandle(
    task: TaskRow,
    drag: DragState,
    hitTest: (Offset) -> String?,
    onDrop: (String) -> Unit,
): Modifier {
    val currentHitTest by rememberUpdatedState(hitTest)
    val currentOnDrop by rememberUpdatedState(onDrop)
    val haptics = LocalHapticFeedback.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .pointerInput(task.id) {
            detectDragGesturesAfterLongPress(
                onDragStart = { local ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val pos = origin + local
                    drag.task = task
                    drag.position = pos
                    drag.hovered = currentHitTest(pos)
                },
                onDrag = { change, amount ->
                    change.consume()
                    val pos = drag.position + amount
                    drag.position = pos
                    drag.hovered = currentHitTest(pos)
                },
                onDragEnd = {
                    val target = drag.hovered
                    drag.reset()
                    if (target != null) currentOnDrop(target)
                },
                onDragCancel = { drag.reset() },
            )
        }
}

// ------------------------------------------------------------------ rhythm card

@Composable
private fun RhythmCard(
    snapshot: RhythmSnapshot,
    blockTitle: String?,
    focusTargetMinutes: Int?,
    focusLabel: String?,
    onStopRequest: () -> Unit,
) {
    val accent = when (snapshot.phase) {
        RhythmPhase.FOCUS -> AccentColor
        RhythmPhase.SHORT_BREAK -> Color(0xFFE8C468)
        RhythmPhase.BIG_BREAK -> Color(0xFF7FB2E5)
        else -> Color(0xFF888888)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Text(
            text = when (snapshot.phase) {
                RhythmPhase.FOCUS -> "تركيز · الدورة ${snapshot.cycle}"
                RhythmPhase.SHORT_BREAK -> "راحة قصيرة (اقتراح اختياري)"
                RhythmPhase.BIG_BREAK -> "راحة كبيرة (اقتراح اختياري)"
                else -> "متوقف"
            },
            color = accent,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        if (!focusLabel.isNullOrBlank()) {
            Text("التركيز على: $focusLabel", color = Color(0xCCFFFFFF), fontSize = 12.sp)
        } else if (!blockTitle.isNullOrBlank()) {
            Text("الكتلة: $blockTitle", color = Color(0xCCFFFFFF), fontSize = 12.sp)
        }
        Text(
            text = String.format(
                Locale.ROOT,
                "%02d:%02d",
                snapshot.phaseRemaining.toMinutes(),
                snapshot.phaseRemaining.seconds % 60,
            ),
            color = Color.White,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
        )
        val targetMinutes = focusTargetMinutes?.takeIf { it > 0 }
            ?: snapshot.cap.toMinutes().toInt().coerceAtLeast(1)
        val progress = (snapshot.focusTotal.toMinutes().toFloat() / targetMinutes.toFloat())
            .coerceIn(0f, 1f)
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = accent,
            trackColor = Color(0x33FFFFFF),
        )
        Text(
            text = if (focusTargetMinutes != null) {
                "تركيز ${snapshot.focusTotal.toMinutes()}د من هدف ${focusTargetMinutes}د · " +
                    "الراحة الكبيرة بعد ${snapshot.cyclesUntilBigBreak} دورات"
            } else {
                "تركيز ${snapshot.focusTotal.toMinutes()}د من سقف ${snapshot.cap.toMinutes()}د · " +
                    "الراحة الكبيرة بعد ${snapshot.cyclesUntilBigBreak} دورات"
            },
            color = Color(0xAAFFFFFF),
            fontSize = 13.sp,
        )
        Text(
            "التركيز مستمر حتى السقف — الراحة اقتراح اختياري ولا يُحتسب عليك إن أكملت.",
            color = Color(0x99FFFFFF),
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onStopRequest) {
            Text("إنهاء الجلسة", color = DangerColor)
        }
    }
}

// ------------------------------------------------------------------ dialogs

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskDialog(
    initialBlockId: String?,
    blocks: List<DayBlock>,
    recentTags: List<String>,
    onConfirm: (title: String, energy: Energy, estimateMinutes: Int?, blockId: String?, tags: List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var energy by remember { mutableStateOf(Energy.MEDIUM) }
    var estimateText by remember { mutableStateOf("") }
    var tagsText by remember { mutableStateOf("") }
    var selectedTags by remember { mutableStateOf<Set<String>>(emptySet()) }
    var targetKey by remember { mutableStateOf(initialBlockId ?: INBOX_DROP_KEY) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("مهمة جديدة", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    label = { Text("عنوان المهمة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("طاقة المهمة (اختيارك أنت)", color = MutedTextColor, fontSize = 12.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Energy.entries.forEach { choice ->
                        FilterChip(
                            selected = energy == choice,
                            onClick = { energy = choice },
                            label = { Text(choice.ar, fontSize = 12.sp) },
                        )
                    }
                }
                OutlinedTextField(
                    value = estimateText,
                    onValueChange = { estimateText = it; error = null },
                    label = { Text("التقدير بالدقائق (اختياري)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tagsText,
                    onValueChange = { tagsText = it },
                    label = { Text("وسوم (اختياري — مفصولة بمسافة أو فاصلة)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (recentTags.isNotEmpty()) {
                    Text("وسومك السابقة", color = FadeTextColor, fontSize = 11.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        recentTags.forEach { tag ->
                            FilterChip(
                                selected = tag in selectedTags,
                                onClick = {
                                    selectedTags = if (tag in selectedTags) selectedTags - tag else selectedTags + tag
                                },
                                label = { Text("#$tag", fontSize = 11.sp) },
                            )
                        }
                    }
                }
                Text("الكتلة", color = MutedTextColor, fontSize = 12.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = targetKey == INBOX_DROP_KEY,
                        onClick = { targetKey = INBOX_DROP_KEY },
                        label = { Text("صندوق المهام", fontSize = 12.sp) },
                    )
                    blocks.forEach { block ->
                        FilterChip(
                            selected = targetKey == block.id,
                            onClick = { targetKey = block.id },
                            label = {
                                Text(
                                    "${ManualEntry.formatClock(block.startMinuteOfDay)} ${block.title}",
                                    fontSize = 12.sp,
                                )
                            },
                        )
                    }
                }
                error?.let { Text(it, color = DangerColor, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (title.isBlank()) {
                    error = "اكتب عنوان المهمة أولاً."
                    return@TextButton
                }
                val estimate = runCatching { ManualEntry.parseEstimateOrNull(estimateText) }.getOrNull()
                if (estimateText.isNotBlank() && estimate == null) {
                    error = "التقدير يجب أن يكون عدداً صحيحاً بين 1 و 1440 دقيقة، أو اتركه فارغاً."
                    return@TextButton
                }
                val typedTags = tagsText
                    .split(',', '،', ' ')
                    .map { it.trim().trimStart('#') }
                    .filter { it.isNotEmpty() }
                val allTags = (selectedTags + typedTags).distinct()
                val blockId = targetKey
                    .takeUnless { it == INBOX_DROP_KEY }
                    ?.takeIf { key -> blocks.any { it.id == key } }
                onConfirm(title, energy, estimate, blockId, allTags)
            }) { Text("إضافة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlockDialog(
    date: LocalDate,
    initialStart: String,
    initialEnd: String,
    existingBlocks: List<DayBlock>,
    prayerDay: PrayerDay?,
    onConfirm: (kind: BlockKind, title: String, startMinute: Int, endMinute: Int, energy: Energy?) -> Unit,
    onDismiss: () -> Unit,
) {
    var kind by remember { mutableStateOf(BlockKind.DEEP_WORK) }
    var title by remember { mutableStateOf("") }
    var startText by remember { mutableStateOf(initialStart) }
    var endText by remember { mutableStateOf(initialEnd) }
    var energy by remember { mutableStateOf<Energy?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val blockWarnings = remember(date, startText, endText, kind, prayerDay) {
        val s = ManualEntry.parseClock(startText)
        val e = ManualEntry.parseClock(endText)
        if (prayerDay != null && s != null && e != null && e > s && s in 0..1439 && e in 1..1440) {
            runCatching {
                val cand = ManualEntry.newBlock(date, kind, title, s, e, energy)
                BlockValidator.validateBlock(cand, prayerDay)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("كتلة جديدة", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(ArabicCalendar.longDate(date), color = MutedTextColor, fontSize = 12.sp)
                Text("النوع", color = MutedTextColor, fontSize = 12.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BlockKind.entries.forEach { choice ->
                        FilterChip(
                            selected = kind == choice,
                            onClick = { kind = choice },
                            label = { Text(choice.ar, fontSize = 12.sp) },
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("العنوان (اختياري)") },
                    placeholder = { Text(kind.ar) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it; error = null },
                        label = { Text("من") },
                        placeholder = { Text("08:00") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = endText,
                        onValueChange = { endText = it; error = null },
                        label = { Text("إلى") },
                        placeholder = { Text("10:00") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("الطاقة (اختياري — تُستخدم عند غياب نافذة طاقة)", color = MutedTextColor, fontSize = 12.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = energy == null,
                        onClick = { energy = null },
                        label = { Text("بدون", fontSize = 12.sp) },
                    )
                    Energy.entries.forEach { choice ->
                        FilterChip(
                            selected = energy == choice,
                            onClick = { energy = choice },
                            label = { Text(choice.ar, fontSize = 12.sp) },
                        )
                    }
                }
                blockWarnings.forEach { warning ->
                    val (icon, color) = when (warning.severity) {
                        WarningSeverity.BLOCK -> "⛔" to DangerColor
                        WarningSeverity.WARN -> "⚠" to Color(0xFFE8C468)
                        WarningSeverity.INFO -> "ℹ" to FaintTextColor
                    }
                    Text(
                        text = "$icon ${warning.messageAr}",
                        color = color,
                        fontSize = 12.sp,
                    )
                }
                error?.let { Text(it, color = DangerColor, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val start = ManualEntry.parseClock(startText)
                val end = ManualEntry.parseClock(endText)
                if (start == null || end == null) {
                    error = "اكتب الوقت بصيغة HH:mm — مثال 08:00."
                    return@TextButton
                }
                if (end <= start) {
                    error = "نهاية الكتلة يجب أن تكون بعد بدايتها."
                    return@TextButton
                }
                val candidate = runCatching {
                    ManualEntry.newBlock(date, kind, title, start, end, energy)
                }.getOrElse {
                    error = "وقت الكتلة غير صالح."
                    return@TextButton
                }
                val overlap = ManualEntry.overlappingBlock(candidate, existingBlocks)
                if (overlap != null) {
                    error = "تتقاطع مع كتلة «${overlap.title}» " +
                        "(${ManualEntry.formatClock(overlap.startMinuteOfDay)}–" +
                        "${ManualEntry.formatClock(overlap.endMinuteOfDay)})."
                    return@TextButton
                }
                onConfirm(kind, title, start, end, energy)
            }) { Text("إضافة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun StartTimerDialog(
    block: DayBlock,
    tasks: List<TaskRow>,
    onStart: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ordered = tasks.filterNot { it.done } + tasks.filter { it.done }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ابدأ العدّاد", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "${block.title} · ${ManualEntry.formatClock(block.startMinuteOfDay)}–" +
                        ManualEntry.formatClock(block.endMinuteOfDay),
                    color = MutedTextColor,
                    fontSize = 12.sp,
                )
                Text(
                    "اختر المهمة التي ستعمل عليها الآن. سيُسجَّل زمن التركيز الفعلي على المهمة المختارة.",
                    color = MutedTextColor,
                    fontSize = 13.sp,
                )
                ordered.forEach { task ->
                    OutlinedButton(
                        onClick = { onStart(task.id) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                task.title,
                                color = if (task.done) Color(0x88FFFFFF) else Color.White,
                                fontSize = 14.sp,
                            )
                            Text(
                                (if (task.done) "منجزة · " else "") + task.energy.ar +
                                    (task.estimateMinutes?.let { " · تقدير ~${it}د" } ?: ""),
                                color = MutedTextColor,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
                if (tasks.isEmpty()) {
                    Text("لا توجد مهام في هذه الكتلة.", color = FadeTextColor, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun DeleteBlockConfirmDialog(
    block: DayBlock,
    taskCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("حذف الكتلة؟") },
        text = {
            Text(
                if (taskCount > 0) {
                    "سيتم حذف «${block.title}». مهامها (${taskCount}) ستعود إلى صندوق المهام، ولن تُحذف. يمكنك التراجع فوراً بعد الحذف."
                } else {
                    "سيتم حذف «${block.title}». يمكنك التراجع فوراً بعد الحذف."
                },
                color = MutedTextColor,
                fontSize = 13.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("حذف", color = DangerColor) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun MoveTaskDialog(
    task: TaskRow,
    blocks: List<DayBlock>,
    onMove: (taskId: String, blockId: String?) -> Unit,
    onArchive: (TaskRow) -> Unit,
    onDelete: (TaskRow) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("نقل المهمة", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(task.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                TaskMeta(task, compact = false)
                Text("اختر المكان الذي تريده أنت:", color = MutedTextColor, fontSize = 12.sp)
                if (task.blockId != null) {
                    OutlinedButton(
                        onClick = {
                            onMove(task.id, null)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("صندوق المهام") }
                }
                val otherBlocks = blocks.filter { it.id != task.blockId }
                otherBlocks.forEach { block ->
                    OutlinedButton(
                        onClick = {
                            onMove(task.id, block.id)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "${ManualEntry.formatClock(block.startMinuteOfDay)}–" +
                                "${ManualEntry.formatClock(block.endMinuteOfDay)} · ${block.title}",
                        )
                    }
                }
                if (otherBlocks.isEmpty()) {
                    Text(
                        text = if (blocks.isEmpty()) {
                            "لا توجد كتل في هذا اليوم بعد — أنشئ كتلة أولاً."
                        } else {
                            "المهمة في الكتلة الوحيدة المتاحة."
                        },
                        color = FadeTextColor,
                        fontSize = 12.sp,
                    )
                }
                TextButton(
                    onClick = { onArchive(task) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("أرشفة / قرار ترك المهمة", color = FaintTextColor) }
                TextButton(
                    onClick = { onDelete(task) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("حذف المهمة", color = DangerColor) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}

@Composable
private fun DeleteTaskConfirmDialog(
    task: TaskRow,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("حذف المهمة؟") },
        text = {
            Text(
                "سيتم حذف «${task.title}». يمكنك التراجع فوراً بعد الحذف.",
                color = MutedTextColor,
                fontSize = 13.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text("حذف", color = DangerColor) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun ArchiveTasksDialog(
    tasks: List<TaskRow>,
    onRestore: (String) -> Unit,
    onDelete: (TaskRow) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الأرشيف (قرارات الترك)", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "سجل محايد بلا عدّاد خطأ ولا تواريخ استحقاق. يمكنك إعادة أي عنصر إلى الصندوق متى شئت.",
                    color = FadeTextColor,
                    fontSize = 11.sp,
                )
                if (tasks.isEmpty()) {
                    Text("لا عناصر مؤرشفة.", color = FadeTextColor, fontSize = 12.sp)
                } else {
                    tasks.forEach { task ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF162A22), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                task.title,
                                color = MutedTextColor,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row {
                                TextButton(
                                    onClick = { onRestore(task.id) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                ) { Text("استعادة", color = AccentColor, fontSize = 11.sp) }
                                TextButton(
                                    onClick = { onDelete(task) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                ) { Text("حذف", color = FaintTextColor, fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}
