package com.nizam.app.ui

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.nizam.app.NizamApp
import com.nizam.app.charging.AppBlockerAccessibilityService
import com.nizam.app.charging.RtlRoot
import com.nizam.app.data.NizamRepository
import com.nizam.app.data.TaskEntity
import com.nizam.app.data.UserPrefsData
import com.nizam.app.prayer.PrayerAlarms
import com.nizam.app.rhythm.RhythmService
import com.nizam.core.data.ChecklistView
import com.nizam.core.data.EstimateAccuracySummary
import com.nizam.core.data.SessionRecord
import com.nizam.core.data.Task
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.BlockValidator
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import com.nizam.core.energy.EnergyProfile
import com.nizam.core.planning.ArabicCalendar
import com.nizam.core.planning.BlockTemplate
import com.nizam.core.planning.DayTimeline
import com.nizam.core.planning.ManualEntry
import com.nizam.core.planning.TemplateApplyResult
import com.nizam.core.planning.WeekPlanner
import com.nizam.core.planning.WeekStats
import com.nizam.core.prayer.PrayerSettings
import com.nizam.core.wird.AnchoredWird
import com.nizam.core.wird.QuotaWird
import com.nizam.core.wird.Wird
import com.nizam.core.wird.WirdFocusPrefill
import com.nizam.core.wird.WirdStats
import com.nizam.core.wird.WirdWeekStats
import com.nizam.core.wird.focusPrefill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

class MainActivity : ComponentActivity() {

    private enum class AppScreen { TODAY, SETTINGS, TEMPLATES, REVIEW, FOCUS, IMPORT_EXPORT }

    companion object {
        const val EXTRA_FOCUS_PRAYER = "focus_prayer"
        const val EXTRA_FOCUS_DATE = "focus_date"
        const val EXTRA_OPEN_FOCUS_WIRD_ID = "open_focus_wird_id"
        const val EXTRA_SHARED_TEXT = "shared_text"
        private const val REQUEST_NOTIFICATIONS = 100
        private const val KEY_SELECTED_DATE = "selected_date"
        private const val KEY_SCREEN = "screen"
    }

    private var state by mutableStateOf(TodayUiState())
    private var selectedDate: LocalDate? = null
    private var screen by mutableStateOf(AppScreen.TODAY)
    private var settingsSnapshot by mutableStateOf<SettingsSnapshot?>(null)
    private var templates by mutableStateOf<List<BlockTemplate>>(emptyList())
    private var weekStats by mutableStateOf<WeekStats?>(null)
    private var prevWeekStats by mutableStateOf<WeekStats?>(null)
    private var weekSessions by mutableStateOf<List<SessionRecord>>(emptyList())
    private var weekSessionTaskTitles by mutableStateOf<Map<String, String>>(emptyMap())
    private var wirdWeekStats by mutableStateOf<WirdWeekStats?>(null)
    private var estimateAccuracy by mutableStateOf<EstimateAccuracySummary?>(null)
    private var focusInfo by mutableStateOf<RhythmService.FocusInfo?>(null)
    private var lastFocusResult by mutableStateOf<RhythmService.FocusResult?>(null)
    private var focusPrefill by mutableStateOf<WirdFocusPrefill?>(null)
    private var userPrefsData by mutableStateOf(UserPrefsData())
    private var adhanBanner by mutableStateOf<String?>(null)
    private var messageCounter = 0L
    private var pendingSharedText by mutableStateOf<String?>(null)
    private var pendingEnergyTasks by mutableStateOf<List<Task>>(emptyList())
    private var exportPreview by mutableStateOf("")
    private var exportPreviewTitle by mutableStateOf("")
    private var importExportStatus by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Survive rotation / process recreation: stay on the same day and screen.
        savedInstanceState?.getString(KEY_SELECTED_DATE)?.let { saved ->
            selectedDate = runCatching { LocalDate.parse(saved) }.getOrNull()
        }
        val restoredScreen = savedInstanceState?.getString(KEY_SCREEN)
            ?.let { name -> runCatching { AppScreen.valueOf(name) }.getOrNull() }
            ?: AppScreen.TODAY
        screen = restoredScreen
        ensureNotificationPermission()
        setContent {
            RtlRoot {
                when {
                    screen == AppScreen.SETTINGS && settingsSnapshot != null -> {
                        val snapshot = settingsSnapshot!!
                        SettingsScreen(
                            initial = snapshot,
                            onSave = { newSettings, newProfile, newPrefs ->
                                persistSettings(newSettings, newProfile, newPrefs)
                            },
                            onRefreshPermissions = {
                                val perms = readPermissionsStatus()
                                settingsSnapshot = settingsSnapshot?.copy(permissions = perms)
                                state = state.copy(exactAlarmAllowed = perms.exactAlarmAllowed)
                            },
                            onBack = { screen = AppScreen.TODAY },
                            onHijriOffsetChange = { offset -> changeHijriOffset(offset) },
                            onSaveWird = { wird -> saveWird(wird) },
                            onDeleteWird = { id -> deleteWird(id) },
                            onOpenImportExport = { openImportExport() },
                        )
                    }
                    screen == AppScreen.TEMPLATES -> {
                        TemplatesScreen(
                            templates = templates,
                            selectedDate = state.selected,
                            dateLabel = state.dateLabel,
                            dayBlocks = state.blocks,
                            message = state.message,
                            onMessageShown = { state = state.copy(message = null) },
                            onSaveCurrentDay = { name ->
                                launchAction("حُفظ القالب.") { repo ->
                                    repo.saveDayAsTemplate(state.selected, name)
                                }
                            },
                            onApply = { templateId -> applyTemplate(templateId) },
                            onDelete = { templateId ->
                                launchAction("حُذف القالب.") { repo -> repo.deleteTemplate(templateId) }
                            },
                            onBack = { screen = AppScreen.TODAY },
                        )
                    }
                    screen == AppScreen.REVIEW -> {
                        WeekReviewScreen(
                            stats = weekStats,
                            previousStats = prevWeekStats,
                            sessions = weekSessions,
                            sessionTaskTitles = weekSessionTaskTitles,
                            zone = (application as NizamApp).repository.zone(),
                            onPrevWeek = { selectDate(state.selected.minusDays(7)) },
                            onNextWeek = { selectDate(state.selected.plusDays(7)) },
                            onBack = { screen = AppScreen.TODAY },
                            onExportMarkdown = {
                                val repo = (application as NizamApp).repository
                                val weekDates = WeekPlanner.weekOf(state.selected)
                                lifecycleScope.launch {
                                    exportPreview = withContext(Dispatchers.IO) {
                                        repo.exportWeekReviewMarkdown(weekDates)
                                    }
                                    exportPreviewTitle = "مراجعة الأسبوع — ${weekDates.first()} (Markdown)"
                                    openImportExport()
                                }
                            },
                            wirdStats = wirdWeekStats,
                            estimateAccuracy = estimateAccuracy,
                        )
                    }
                    screen == AppScreen.FOCUS -> {
                        FocusScreen(
                            snapshot = state.rhythm,
                            info = focusInfo,
                            lastResult = lastFocusResult,
                            lastSavedLabel = userPrefsData.lastFocusLabel,
                            lastSavedTargetMinutes = userPrefsData.lastFocusTargetMinutes,
                            adhanBanner = adhanBanner,
                            onDismissAdhanBanner = { RhythmService.dismissAdhanBanner() },
                            tasks = (state.inbox + state.tasksInBlock.values.flatten())
                                .distinctBy { it.id }
                                .filter { !it.done },
                            onStart = { label, targetMinutes, taskId ->
                                val store = (application as NizamApp).userPrefs
                                lifecycleScope.launch(Dispatchers.IO) {
                                    store.saveLastFocus(label, targetMinutes)
                                }
                                RhythmService.startFocus(this, label, targetMinutes, taskId)
                            },
                            onEnd = { reason -> RhythmService.stop(this, reason) },
                            onBack = { screen = AppScreen.TODAY },
                            prefill = focusPrefill,
                            onPrefillConsumed = { focusPrefill = null },
                        )
                    }
                    screen == AppScreen.IMPORT_EXPORT -> {
                        ImportExportScreen(
                            selectedDateLabel = state.dateLabel.ifBlank { state.selected.toString() },
                            initialSharedText = pendingSharedText,
                            onSharedTextConsumed = { pendingSharedText = null },
                            pendingEnergyTasks = pendingEnergyTasks,
                            exportPreview = exportPreview,
                            exportPreviewTitle = exportPreviewTitle,
                            statusMessage = importExportStatus,
                            onSetTaskEnergy = { taskId, energy ->
                                val repo = (application as NizamApp).repository
                                lifecycleScope.launch {
                                    withContext(Dispatchers.IO) { repo.setTaskEnergy(taskId, energy) }
                                    pendingEnergyTasks = withContext(Dispatchers.IO) { repo.pendingEnergyReviewTasks() }
                                    importExportStatus = "حُدِّدت طاقة المهمة."
                                    refresh()
                                }
                            },
                            onImportMarkdown = { text ->
                                val repo = (application as NizamApp).repository
                                lifecycleScope.launch {
                                    val count = withContext(Dispatchers.IO) { repo.importMarkdown(text) }
                                    pendingEnergyTasks = withContext(Dispatchers.IO) { repo.pendingEnergyReviewTasks() }
                                    importExportStatus = "استُورد $count عنصر إلى الصندوق."
                                    refresh()
                                }
                            },
                            onImportSharedText = { text ->
                                val repo = (application as NizamApp).repository
                                lifecycleScope.launch {
                                    val count = withContext(Dispatchers.IO) { repo.importSharedText(text) }
                                    pendingEnergyTasks = withContext(Dispatchers.IO) { repo.pendingEnergyReviewTasks() }
                                    importExportStatus = "أُضيف $count عنصر من النص المشارَك."
                                    refresh()
                                }
                            },
                            onGenerateDayMarkdown = {
                                val repo = (application as NizamApp).repository
                                val date = state.selected
                                lifecycleScope.launch {
                                    exportPreview = withContext(Dispatchers.IO) { repo.exportDayMarkdown(date) }
                                    exportPreviewTitle = "تصدير اليوم — $date (Markdown)"
                                }
                            },
                            onGenerateWeekReviewMarkdown = {
                                val repo = (application as NizamApp).repository
                                val weekDates = WeekPlanner.weekOf(state.selected)
                                lifecycleScope.launch {
                                    exportPreview = withContext(Dispatchers.IO) { repo.exportWeekReviewMarkdown(weekDates) }
                                    exportPreviewTitle = "مراجعة الأسبوع — ${weekDates.first()} (Markdown)"
                                }
                            },
                            onGenerateTasksCsv = {
                                val repo = (application as NizamApp).repository
                                lifecycleScope.launch {
                                    exportPreview = withContext(Dispatchers.IO) { repo.exportTasksCsv() }
                                    exportPreviewTitle = "مهام نِظام (CSV)"
                                }
                            },
                            onBack = {
                                importExportStatus = null
                                screen = AppScreen.TODAY
                            },
                        )
                    }
                    else -> {
                        TodayScreen(
                            state = state,
                            onSelectDate = { date -> selectDate(date) },
                            onStartBlock = { block, taskId -> startBlock(block, taskId) },
                            onStopBlock = { reason -> RhythmService.stop(this, reason) },
                            onCreateTask = { title, energy, estimate, blockId, tags ->
                                val app = application as NizamApp
                                launchAction("أُضيفت المهمة.") { repo ->
                                    repo.addTask(title, energy, estimate, blockId, tags)
                                    if (tags.isNotEmpty()) app.userPrefs.recordTags(tags)
                                }
                            },
                            onSetDone = { id, done ->
                                launchAction(if (done) "أُنجزت المهمة." else "أُعيدت المهمة إلى المفتوحة.") { repo ->
                                    repo.setTaskDone(id, done)
                                }
                            },
                            onMoveTask = { id, blockId -> moveTaskWithUndo(id, blockId) },
                            onArchiveTask = { id ->
                                launchAction("أُرشفت المهمة (قرار ترك).") { repo ->
                                    repo.archiveTask(id)
                                }
                            },
                            onRestoreTask = { id ->
                                launchAction("أُعيدت المهمة إلى الصندوق.") { repo ->
                                    repo.setTaskDone(id, false)
                                }
                            },
                            onDeleteTask = { id -> deleteTaskWithUndo(id) },
                            onCreateBlock = { kind, title, start, end, energy ->
                                val date = state.selected
                                launchAction("أُنشئت الكتلة.") { repo ->
                                    repo.createBlock(date, kind, title, start, end, energy)
                                }
                            },
                            onDeleteBlock = { id -> deleteBlockWithUndo(id) },
                            onClearDay = { clearDayWithUndo() },
                            onOpenSettings = { openSettings() },
                            onOpenExactAlarmSettings = { openExactAlarmSettings() },
                            onDismissAdhanBanner = { RhythmService.dismissAdhanBanner() },
                            onOpenTemplates = {
                                screen = AppScreen.TEMPLATES
                                lifecycleScope.launch { refresh() }
                            },
                            onOpenReview = {
                                screen = AppScreen.REVIEW
                                lifecycleScope.launch { refresh() }
                            },
                            onOpenFocus = { screen = AppScreen.FOCUS },
                            onMessageShown = { state = state.copy(message = null) },
                            onWirdStartFocus = { prefill ->
                                focusPrefill = prefill
                                screen = AppScreen.FOCUS
                            },
                            onWirdDeclare = { selectedIds ->
                                launchAction("سُجّل الإمضاء الصريح.") { repo ->
                                    repo.declareWirdAct(
                                        date = LocalDate.now(repo.zone()),
                                        commitmentIds = selectedIds,
                                    )
                                }
                            },
                            onWirdToggleSign = { actId, commitmentId, signed ->
                                launchAction(if (signed) "أُضيف الإمضاء." else "سُحب الإمضاء.") { repo ->
                                    if (signed) {
                                        repo.signAct(actId, commitmentId)
                                    } else {
                                        repo.withdrawCredit(actId, commitmentId)
                                    }
                                }
                            },
                            onWirdDeleteDeclaredAct = { actId ->
                                launchAction("حُذف الإمضاء الصريح.") { repo ->
                                    repo.deleteDeclaredAct(actId)
                                }
                            },
                            onWirdPause = { commitmentId ->
                                launchAction("أُوقف الوِرد مؤقتاً.") { repo ->
                                    repo.pauseWird(commitmentId, LocalDate.now(repo.zone()))
                                }
                            },
                            onWirdResume = { commitmentId ->
                                launchAction("استُؤنف الوِرد.") { repo ->
                                    repo.resumeWird(commitmentId, LocalDate.now(repo.zone()))
                                }
                            },
                            onCreateTaskChecklist = { taskId, title ->
                                launchAction("أُنشئت قائمة التحقق.") { repo -> repo.createTaskChecklist(taskId, title) }
                            },
                            onCreateDayChecklist = { title ->
                                val date = state.selected
                                launchAction("أُنشئت القائمة اليومية.") { repo -> repo.createDayChecklist(date, title) }
                            },
                            onRenameChecklist = { id, title ->
                                launchAction { repo -> repo.renameChecklist(id, title) }
                            },
                            onDeleteChecklist = { id ->
                                launchAction("حُذفت القائمة.") { repo -> repo.deleteChecklist(id) }
                            },
                            onAddChecklistItem = { listId, text ->
                                launchAction { repo -> repo.addChecklistItem(listId, text) }
                            },
                            onToggleChecklistItem = { itemId, done ->
                                launchAction { repo -> repo.toggleItem(itemId, done) }
                            },
                            onRenameChecklistItem = { itemId, text ->
                                launchAction { repo -> repo.renameChecklistItem(itemId, text) }
                            },
                            onDeleteChecklistItem = { itemId ->
                                launchAction { repo -> repo.deleteChecklistItem(itemId) }
                            },
                        )
                    }
                }
            }
        }

        if (savedInstanceState == null) handleOpenFocusWird(intent)
        handleSharedText(intent)

        // Re-render every 20 s: enough for a countdown, cheap on battery.
        lifecycleScope.launch {
            while (isActive) {
                refresh()
                delay(20_000)
            }
        }
        if (restoredScreen == AppScreen.SETTINGS) openSettings()
        if (restoredScreen == AppScreen.IMPORT_EXPORT) openImportExport()

        // Mirror the enforcer state into the UI. When a session finishes, reload the
        // day so the new actual-focus seconds appear without waiting for the next poll.
        lifecycleScope.launch {
            var wasActive = RhythmService.state.value != null
            RhythmService.state.collect { snapshot ->
                state = state.copy(rhythm = snapshot)
                if (snapshot == null && wasActive) refresh()
                wasActive = snapshot != null
            }
        }
        lifecycleScope.launch {
            RhythmService.focusInfo.collect { info ->
                focusInfo = info
                state = state.copy(
                    focusTargetMinutes = info?.targetMinutes,
                    focusLabel = info?.label,
                )
            }
        }
        lifecycleScope.launch {
            RhythmService.lastResult.collect { result -> lastFocusResult = result }
        }
        lifecycleScope.launch {
            RhythmService.adhanBanner.collect { banner ->
                adhanBanner = banner
                state = state.copy(adhanBanner = banner)
            }
        }
        lifecycleScope.launch {
            (application as NizamApp).userPrefs.flow.collect { prefs ->
                userPrefsData = prefs
                state = state.copy(recentTags = prefs.recentTags)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val perms = readPermissionsStatus()
        state = state.copy(exactAlarmAllowed = perms.exactAlarmAllowed)
        if (settingsSnapshot != null) {
            settingsSnapshot = settingsSnapshot?.copy(permissions = perms)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenFocusWird(intent)
        handleSharedText(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedDate?.let { outState.putString(KEY_SELECTED_DATE, it.toString()) }
        outState.putString(KEY_SCREEN, screen.name)
    }

    /**
     * Android 13+ blocks notifications — including the adhan alarm notification —
     * until POST_NOTIFICATIONS is granted. Ask on first launch; alarms themselves
     * are already scheduled independently.
     */
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    private fun selectDate(date: LocalDate) {
        selectedDate = date
        lifecycleScope.launch { refresh() }
    }

    private fun readPermissionsStatus(): PermissionsStatus {
        val exact = PrayerAlarms.isExactAlarmAllowed(this)
        val nm = getSystemService(NotificationManager::class.java)
        val notifOk = nm?.areNotificationsEnabled() ?: true
        val pm = getSystemService(PowerManager::class.java)
        val batteryOk = pm?.isIgnoringBatteryOptimizations(packageName) ?: false
        val am = getSystemService(AccessibilityManager::class.java)
        val enabledServices = am?.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
        ).orEmpty()
        val accOk = enabledServices.any { info ->
            val si = info.resolveInfo?.serviceInfo
            si?.packageName == packageName && si.name == AppBlockerAccessibilityService::class.java.name
        }
        return PermissionsStatus(
            exactAlarmAllowed = exact,
            notificationsAllowed = notifOk,
            batteryUnrestricted = batteryOk,
            accessibilityEnabled = accOk,
        )
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                        .setData(Uri.parse("package:$packageName")),
                )
            }
        }
    }

    private fun moveTaskWithUndo(taskId: String, newBlockId: String?) {
        val repo = (application as NizamApp).repository
        lifecycleScope.launch {
            val prev = withContext(Dispatchers.IO) {
                val old = repo.taskById(taskId)
                repo.moveTask(taskId, newBlockId)
                old
            }
            refresh()
            val text = if (newBlockId == null) "عادت المهمة إلى الصندوق." else "نُقلت المهمة."
            state = state.copy(
                message = UiMessage(
                    id = ++messageCounter,
                    text = text,
                    undoLabel = if (prev != null) "تراجع" else null,
                    onUndo = prev?.let { old ->
                        {
                            launchAction("أُعيدت المهمة إلى مكانها.") { r ->
                                r.placeTask(old.id, old.blockId, old.positionInBlock)
                            }
                        }
                    },
                ),
            )
        }
    }

    private fun deleteTaskWithUndo(taskId: String) {
        val repo = (application as NizamApp).repository
        lifecycleScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                val old = repo.taskById(taskId)
                repo.deleteTask(taskId)
                old
            }
            refresh()
            state = state.copy(
                message = UiMessage(
                    id = ++messageCounter,
                    text = "حُذفت المهمة.",
                    undoLabel = if (deleted != null) "تراجع" else null,
                    onUndo = deleted?.let { old ->
                        {
                            launchAction("استُعيدت المهمة.") { r -> r.restoreTask(old) }
                        }
                    },
                ),
            )
        }
    }

    private fun deleteBlockWithUndo(blockId: String) {
        val repo = (application as NizamApp).repository
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) { repo.deleteBlock(blockId) }
            refresh()
            state = state.copy(
                message = UiMessage(
                    id = ++messageCounter,
                    text = "حُذفت الكتلة وعادت مهامها إلى الصندوق.",
                    undoLabel = if (snapshot != null) "تراجع" else null,
                    onUndo = snapshot?.let { snap ->
                        {
                            launchAction("استُعيدت الكتلة ومهامها.") { r -> r.restoreBlock(snap) }
                        }
                    },
                ),
            )
        }
    }

    private fun clearDayWithUndo() {
        val repo = (application as NizamApp).repository
        val date = state.selected
        lifecycleScope.launch {
            val snapshots = withContext(Dispatchers.IO) { repo.clearDay(date) }
            refresh()
            state = state.copy(
                message = UiMessage(
                    id = ++messageCounter,
                    text = "أُفرغ اليوم وعادت المهام إلى الصندوق.",
                    undoLabel = if (snapshots.isNotEmpty()) "تراجع" else null,
                    onUndo = if (snapshots.isNotEmpty()) {
                        {
                            launchAction("استُعيدت كتل اليوم ومهامها.") { r -> r.restoreDay(snapshots) }
                        }
                    } else null,
                ),
            )
        }
    }

    private suspend fun refresh() {
        val repo = (application as NizamApp).repository
        val now = Instant.now()
        val zone = repo.zone()
        val today = LocalDate.now(zone)
        val selected = selectedDate ?: today
        val todayDay = repo.prayerDay(today)
        val selectedDay = if (selected == today) todayDay else repo.prayerDay(selected)
        val weekDates = WeekPlanner.weekOf(selected)
        val weekFrom = weekDates.first()
        val weekTo = weekDates.last()

        val loaded = withContext(Dispatchers.IO) {
            val policy = repo.wirdPolicy(now)
            val ledger = policy.ledger
            val wirdToday = WirdTodayUi(
                anchored = ledger.commitments.filterIsInstance<AnchoredWird>()
                    .map { wird -> wird to policy.cell(wird, policy.today) },
                quotas = ledger.commitments.filterIsInstance<QuotaWird>()
                    .mapNotNull { wird -> policy.quotaProgress(wird)?.let { wird to it } },
                allCommitments = ledger.commitments,
                actsToday = ledger.acts
                    .filter { it.date == policy.today }
                    .map { act -> act to ledger.intendedIds(act.id) },
            )
            val blocks = repo.blocksOn(selected)
            val tasksByBlock = repo.tasksInBlocksOf(selected)
            val inbox = repo.observeInbox().first()
            val taskIds = (tasksByBlock.values.flatten().map { it.id } + inbox.map { it.id }).distinct()
            val prevWeekDates = WeekPlanner.weekOf(weekFrom.minusDays(1))
            val prevStats = repo.weekReview(prevWeekDates)
            val sessions = repo.sessionsBetween(weekFrom, weekTo)
            val taskTitles = repo.taskTitlesByIds(sessions.mapNotNull { it.taskId })
            DayLoad(
                blocks = blocks,
                tasksByBlock = tasksByBlock,
                inbox = inbox,
                dropped = repo.droppedTasks(),
                weekBlocks = repo.blocksBetween(weekFrom, weekTo),
                weekTasks = repo.tasksInBlocksBetween(weekFrom, weekTo),
                templates = repo.templates(),
                weekStats = repo.weekReview(weekDates),
                prevWeekStats = prevStats,
                weekSessions = sessions,
                weekSessionTaskTitles = taskTitles,
                wirdToday = wirdToday,
                wirdWeekStats = WirdStats.week(policy, selected),
                checklistsByTask = repo.checklistsForTasks(taskIds),
                dayChecklists = repo.checklistsForDate(selected),
                estimateAccuracy = repo.estimateAccuracyBetween(weekFrom, weekTo),
            )
        }
        // A slow load for a previous selection must not overwrite the date the
        // user has picked since (the periodic 20 s refresh races with taps).
        if ((selectedDate ?: today) != selected) return
        val week = WeekPlanner.summarize(weekDates, today, loaded.weekBlocks, loaded.weekTasks)
        // After Isha, the next prayer is tomorrow's Fajr, not "nothing".
        val nextPrayer = todayDay.nextPrayer(now)
            ?: repo.prayerDay(today.plusDays(1)).prayers().firstOrNull()
        val warningsByBlock = loaded.blocks.associate { block ->
            block.id to BlockValidator.validateBlock(block, selectedDay)
        }

        templates = loaded.templates
        weekStats = loaded.weekStats
        prevWeekStats = loaded.prevWeekStats
        weekSessions = loaded.weekSessions
        weekSessionTaskTitles = loaded.weekSessionTaskTitles
        wirdWeekStats = loaded.wirdWeekStats
        estimateAccuracy = loaded.estimateAccuracy
        state = state.copy(
            today = today,
            selected = selected,
            dateLabel = ArabicCalendar.longDate(selected),
            isToday = selected == today,
            isTomorrow = selected == today.plusDays(1),
            nextPrayer = nextPrayer,
            currentGap = todayDay.currentGap(now),
            selectedPrayerDay = selectedDay,
            exactAlarmAllowed = PrayerAlarms.isExactAlarmAllowed(this),
            now = now,
            week = week,
            timeline = DayTimeline.build(selectedDay, loaded.blocks),
            blocks = loaded.blocks,
            blockWarnings = warningsByBlock,
            tasksInBlock = loaded.tasksByBlock.mapValues { (_, tasks) -> tasks.map { it.toRow() } },
            inbox = loaded.inbox.map { it.toRow() },
            droppedTasks = loaded.dropped.map { it.toRow() },
            wirdToday = loaded.wirdToday,
            taskChecklistCounts = loaded.checklistsByTask.mapValues { (_, lists) ->
                lists.sumOf { it.doneCount } to lists.sumOf { it.totalCount }
            },
            checklistsByTask = loaded.checklistsByTask,
            dayChecklists = loaded.dayChecklists,
        )
    }

    private fun openSettings() {
        screen = AppScreen.SETTINGS
        lifecycleScope.launch {
            val app = application as NizamApp
            val repo = app.repository
            val perms = readPermissionsStatus()
            val snapshot = withContext(Dispatchers.IO) {
                repo.loadSettings()
                val prefs = app.userPrefs.read()
                SettingsSnapshot(
                    settings = repo.settings,
                    profile = repo.energyProfile(),
                    prefs = prefs,
                    permissions = perms,
                    hijriDayOffset = repo.hijriDayOffset(),
                    commitments = repo.wirdLedger().commitments,
                )
            }
            settingsSnapshot = snapshot
        }
    }

    private fun changeHijriOffset(offset: Int) {
        lifecycleScope.launch {
            val repo = (application as NizamApp).repository
            val refreshed = withContext(Dispatchers.IO) {
                repo.saveHijriDayOffset(offset)
                repo.hijriDayOffset() to repo.wirdLedger().commitments
            }
            settingsSnapshot = settingsSnapshot?.copy(
                hijriDayOffset = refreshed.first,
                commitments = refreshed.second,
            )
            refresh()
        }
    }

    private fun saveWird(wird: Wird) {
        lifecycleScope.launch {
            val repo = (application as NizamApp).repository
            val commitments = withContext(Dispatchers.IO) {
                repo.saveWird(wird)
                repo.wirdLedger().commitments
            }
            settingsSnapshot = settingsSnapshot?.copy(commitments = commitments)
            refresh()
        }
    }

    private fun deleteWird(id: String) {
        lifecycleScope.launch {
            val repo = (application as NizamApp).repository
            val commitments = withContext(Dispatchers.IO) {
                repo.deleteWird(id)
                repo.wirdLedger().commitments
            }
            settingsSnapshot = settingsSnapshot?.copy(commitments = commitments)
            refresh()
        }
    }

    /** From a share intent: open the Import/Export screen prefilled with the shared text. Never auto-saves. */
    private fun handleSharedText(intent: Intent?) {
        val text = intent?.getStringExtra(EXTRA_SHARED_TEXT)?.takeIf { it.isNotBlank() } ?: return
        intent.removeExtra(EXTRA_SHARED_TEXT)
        pendingSharedText = text
        importExportStatus = null
        openImportExport()
    }

    private fun openImportExport() {
        screen = AppScreen.IMPORT_EXPORT
        lifecycleScope.launch {
            val repo = (application as NizamApp).repository
            pendingEnergyTasks = withContext(Dispatchers.IO) { repo.pendingEnergyReviewTasks() }
        }
    }

    /** From a wird reminder: prefill the focus setup form for that commitment; never auto-start. */
    private fun handleOpenFocusWird(intent: Intent?) {
        val wirdId = intent?.getStringExtra(EXTRA_OPEN_FOCUS_WIRD_ID) ?: return
        intent.removeExtra(EXTRA_OPEN_FOCUS_WIRD_ID)
        lifecycleScope.launch {
            val repo = (application as NizamApp).repository
            val prefill = withContext(Dispatchers.IO) {
                repo.wirdLedger().commitment(wirdId)?.focusPrefill()
            }
            if (prefill != null) {
                focusPrefill = prefill
                screen = AppScreen.FOCUS
            }
            refresh()
        }
    }

    private fun persistSettings(
        newSettings: PrayerSettings,
        newProfile: EnergyProfile,
        newPrefs: UserPrefsData,
    ) {
        lifecycleScope.launch {
            val app = application as NizamApp
            val repo = app.repository
            withContext(Dispatchers.IO) {
                // Saves the settings (and re-arms the adhan alarms) plus the energy profile and DataStore prefs.
                repo.saveSettings(newSettings)
                repo.saveEnergyProfile(newProfile)
                app.userPrefs.saveSettingsPrefs(
                    adhanMidFocusBanner = newPrefs.adhanMidFocusBanner,
                    coffeeCutoffTime = newPrefs.coffeeCutoffTime,
                    wakeMode = newPrefs.wakeMode,
                    manualWakeTime = newPrefs.manualWakeTime,
                    extraAllowedPackages = newPrefs.extraAllowedPackages,
                )
            }
            screen = AppScreen.TODAY
            settingsSnapshot = null
            refresh()
        }
    }

    /** Runs one explicit user action off the main thread, shows success/failure, then re-reads the day. */
    private fun launchAction(successMessage: String? = null, action: suspend (NizamRepository) -> Unit) {
        val repo = (application as NizamApp).repository
        lifecycleScope.launch {
            val failure = withContext(Dispatchers.IO) {
                runCatching { action(repo) }.exceptionOrNull()
            }
            if (failure != null) Log.w("Nizam", "action failed", failure)
            refresh()
            val text = when {
                failure == null -> successMessage
                failure.message?.contains("overlap", ignoreCase = true) == true ->
                    "تعذّر الحفظ: الكتلة تتقاطع مع كتلة موجودة في اليوم نفسه."
                else -> "تعذّر تنفيذ العملية. حاول مرة أخرى."
            }
            if (text != null) state = state.copy(message = UiMessage(++messageCounter, text))
        }
    }

    /** Applies a saved template to the selected date and reports the pure result honestly. */
    private fun applyTemplate(templateId: String) {
        val repo = (application as NizamApp).repository
        val date = state.selected
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { repo.applyTemplate(templateId, date) }
            }
            refresh()
            val text = result.fold(
                onSuccess = { applied ->
                    when (applied) {
                        is TemplateApplyResult.Applied ->
                            "طُبّق القالب: ${applied.blocks.size} كتلة على ${ArabicCalendar.longDate(date)}."
                        is TemplateApplyResult.Conflict -> {
                            val existing = applied.existingBlock
                            "تعذّر التطبيق: «${applied.templateBlock.title}» يتقاطع مع «${existing.title}» " +
                                "(${ManualEntry.formatClock(existing.startMinuteOfDay)}–" +
                                "${ManualEntry.formatClock(existing.endMinuteOfDay)}). لم يُطبَّق أي شيء."
                        }
                    }
                },
                onFailure = { "تعذّر تطبيق القالب. حاول مرة أخرى." },
            )
            state = state.copy(message = UiMessage(++messageCounter, text))
        }
    }

    private fun startBlock(block: DayBlock, taskId: String?) {
        lifecycleScope.launch {
            val repo = (application as NizamApp).repository
            // "Is this the first deep block of the day?" is answered from recorded
            // sessions, not guessed — it decides whether the coffee prompt fires.
            val firstDeep = withContext(Dispatchers.IO) { repo.sessionsCountOn(block.date) } == 0
            RhythmService.start(
                context = this@MainActivity,
                blockId = block.id,
                kind = block.kind,
                isFirstDeep = block.kind == BlockKind.DEEP_WORK && firstDeep,
                taskId = taskId,
            )
        }
    }

    private data class DayLoad(
        val blocks: List<DayBlock>,
        val tasksByBlock: Map<String, List<Task>>,
        val inbox: List<TaskEntity>,
        val dropped: List<Task>,
        val weekBlocks: List<DayBlock>,
        val weekTasks: List<Task>,
        val templates: List<BlockTemplate>,
        val weekStats: WeekStats,
        val prevWeekStats: WeekStats,
        val weekSessions: List<SessionRecord>,
        val weekSessionTaskTitles: Map<String, String>,
        val wirdToday: WirdTodayUi,
        val wirdWeekStats: WirdWeekStats,
        val checklistsByTask: Map<String, List<ChecklistView>>,
        val dayChecklists: List<ChecklistView>,
        val estimateAccuracy: EstimateAccuracySummary?,
    )

    private fun TaskEntity.toRow() = TaskRow(
        id = id,
        title = title,
        energy = Energy.valueOf(energy),
        estimateMinutes = estimateMinutes,
        needsEnergyReview = energyReviewPending,
        done = status == "DONE",
        blockId = blockId,
        tags = tags.split(';').filter { it.isNotBlank() },
        actualFocusSeconds = actualFocusSeconds,
        estimateErrorMinutes = estimateMinutes
            ?.takeIf { actualFocusSeconds > 0L }
            ?.let { actualFocusSeconds / 60 - it },
    )

    private fun Task.toRow() = TaskRow(
        id = id,
        title = title,
        energy = energy,
        estimateMinutes = estimateMinutes,
        needsEnergyReview = energyReviewPending,
        done = status == com.nizam.core.data.TaskStatus.DONE,
        blockId = blockId,
        tags = tags,
        actualFocusSeconds = actualFocusSeconds,
        estimateErrorMinutes = estimateErrorMinutes,
    )
}
