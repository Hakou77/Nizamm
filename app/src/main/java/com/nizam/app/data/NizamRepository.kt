package com.nizam.app.data

import androidx.room.withTransaction
import com.nizam.core.data.Checklist
import com.nizam.core.data.ChecklistItem
import com.nizam.core.data.ChecklistView
import com.nizam.core.data.Checklists
import com.nizam.core.data.EstimateAccuracySummary
import com.nizam.core.data.ExportBundle
import com.nizam.core.data.MarkdownExport
import com.nizam.core.data.MarkdownImport
import com.nizam.core.data.OverrideEvent
import com.nizam.core.data.SessionRecord
import com.nizam.core.data.ShareTextParser
import com.nizam.core.data.Task
import com.nizam.core.data.TaskSource
import com.nizam.core.data.TaskStatus
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import com.nizam.core.energy.EnergyProfile
import com.nizam.core.planning.BlockTemplate
import com.nizam.core.planning.BlockTemplates
import com.nizam.core.planning.ManualEntry
import com.nizam.core.planning.TemplateApplyResult
import com.nizam.core.planning.WeekReview
import com.nizam.core.planning.WeekReviewExport
import com.nizam.core.planning.WeekStats
import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerSettings
import com.nizam.app.data.Mappers.toDomain
import com.nizam.app.data.Mappers.toEntity
import com.nizam.app.data.WirdMappers.toDomain
import com.nizam.app.data.WirdMappers.toEntity
import com.nizam.core.wird.HijriCalendar
import com.nizam.core.wird.Wird
import com.nizam.core.wird.WirdAct
import com.nizam.core.wird.WirdActKind
import com.nizam.core.wird.WirdCredit
import com.nizam.core.wird.WirdLedger
import com.nizam.core.wird.WirdPause
import com.nizam.core.wird.WirdPolicy
import com.nizam.core.wird.WirdStats
import com.nizam.core.wird.WirdWeekStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The single write path. UI, importers and (later) any Obsidian/Notion adapter all
 * go through here — that is what keeps future integrations additive instead of a
 * refactor. Note what this class does NOT have: any method that decides *when* a
 * task should be done. Placement is always an explicit call from the user's action.
 */
class NizamRepository(
    private val db: NizamDatabase,
    private val clock: () -> Instant = Instant::now,
) {
    val settings: PrayerSettings get() = storedSettings
    private var storedSettings: PrayerSettings = PrayerSettings()

    // Rebuilt whenever settings are loaded or saved: the engine caches per date, so
    // keeping the old instance would silently show times computed from stale settings.
    private var prayerEngine: PrayerEngine = PrayerEngine(storedSettings)
    private var energyProfile: EnergyProfile = EnergyProfile.default()

    // ------------------------------------------------------------------ prayer

    suspend fun loadSettings() {
        // Presence of the prayer-settings row means Settings has been saved at least
        // once; an empty energy_windows table is then a deliberate empty profile,
        // not "never configured" (which keeps the starting default).
        db.settings().prayer()?.let { stored ->
            storedSettings = stored.toDomain()
            prayerEngine = PrayerEngine(storedSettings)
            val rows = db.settings().energyWindows()
            energyProfile = EnergyProfile(rows.sortedBy { it.position }.map { it.toDomain() })
        }
    }

    suspend fun saveSettings(new: PrayerSettings) {
        storedSettings = new
        prayerEngine = PrayerEngine(new)
        val currentOffset = db.settings().prayer()?.hijriDayOffset ?: 0
        db.settings().savePrayer(new.toEntity().copy(hijriDayOffset = currentOffset))
        scheduleAdhans()
        scheduleWirdReminders()
    }

    suspend fun saveEnergyProfile(profile: EnergyProfile) {
        energyProfile = profile
        db.settings().replaceEnergyWindows(profile.windows.mapIndexed { i, w -> w.toEntity(i) })
    }

    fun energyProfile(): EnergyProfile = energyProfile

    fun prayerDay(date: LocalDate = LocalDate.now(zone())): PrayerDay = prayerEngine.day(date)

    fun zone(): ZoneId = storedSettings.timeZone

    /** Called from BootReceiver / app start / after a settings change. */
    suspend fun scheduleAdhans() {
        // Delegated to the prayer package so this class stays free of Android APIs.
        prayerScheduler(storedSettings)
    }

    private var prayerScheduler: (PrayerSettings) -> Unit = {}

    fun bindAdhanScheduler(block: (PrayerSettings) -> Unit) {
        prayerScheduler = block
    }

    // ------------------------------------------------------------------- tasks

    fun observeBlocks(date: LocalDate) = db.blocks().observeForDate(date.toString())
    fun observeInbox() = db.tasks().observeInbox()

    suspend fun addTask(
        title: String,
        energy: Energy,
        estimateMinutes: Int?,
        blockId: String? = null,
        tags: List<String> = emptyList(),
    ): String {
        val now = clock()
        val position = if (blockId == null) 0 else {
            ManualEntry.nextPosition(db.tasks().inBlock(blockId).map { it.toDomain() })
        }
        val task = ManualEntry.newTask(
            title = title,
            energy = energy,
            estimateMinutes = estimateMinutes,
            now = now,
            blockId = blockId,
            position = position,
            tags = tags,
        )
        db.tasks().upsert(task.toEntity())
        return task.id
    }

    /**
     * Manual placement. This is the ONLY way a task moves, and it is always the
     * result of a drag/tap by the user. There is no auto-balancing anywhere.
     */
    suspend fun placeTask(taskId: String, blockId: String?, position: Int) {
        db.tasks().place(taskId, blockId, position, clock().toEpochMilli())
    }

    /** Drag/move to a block (or back to the inbox with null): appended at the end of the target. */
    suspend fun moveTask(taskId: String, blockId: String?) {
        val position = if (blockId == null) 0 else {
            val siblings = db.tasks().inBlock(blockId).map { it.toDomain() }.filter { it.id != taskId }
            ManualEntry.nextPosition(siblings)
        }
        db.tasks().place(taskId, blockId, position, clock().toEpochMilli())
    }

    suspend fun setTaskDone(taskId: String, done: Boolean) {
        val now = clock()
        db.tasks().setStatus(
            taskId,
            if (done) TaskStatus.DONE.name else TaskStatus.OPEN.name,
            if (done) now.toEpochMilli() else null,
            now.toEpochMilli(),
        )
    }

    /** Neutral archive action (DROPPED) — never shown with a red counter. */
    suspend fun archiveTask(taskId: String) {
        val now = clock()
        db.withTransaction {
            db.tasks().place(taskId, null, 0, now.toEpochMilli())
            db.tasks().setStatus(taskId, TaskStatus.DROPPED.name, null, now.toEpochMilli())
        }
    }

    suspend fun droppedTasks(): List<Task> = db.tasks().dropped().map { it.toDomain() }

    suspend fun taskById(taskId: String): Task? = db.tasks().byId(taskId)?.toDomain()

    suspend fun restoreTask(task: Task) = db.tasks().upsert(task.toEntity())

    suspend fun completeTask(taskId: String) = setTaskDone(taskId, true)

    suspend fun deleteTask(taskId: String) = db.tasks().delete(taskId)

    suspend fun addFocusSeconds(taskId: String, seconds: Long) {
        db.tasks().addFocusSeconds(taskId, seconds, clock().toEpochMilli())
    }

    suspend fun addBlock(block: DayBlock) = db.blocks().upsert(block.toEntity())

    suspend fun blocksOn(date: LocalDate): List<DayBlock> =
        db.blocks().forDate(date.toString()).map { it.toDomain() }

    suspend fun blocksBetween(from: LocalDate, to: LocalDate): List<DayBlock> =
        db.blocks().between(from.toString(), to.toString()).map { it.toDomain() }

    /** Tasks the user placed in blocks of [date], grouped by block id, in position order. */
    suspend fun tasksInBlocksOf(date: LocalDate): Map<String, List<Task>> =
        db.tasks().inBlocksOfDate(date.toString()).map { it.toDomain() }.groupBy { it.blockId ?: "" }

    suspend fun tasksInBlocksBetween(from: LocalDate, to: LocalDate): List<Task> =
        db.tasks().inBlocksBetween(from.toString(), to.toString()).map { it.toDomain() }

    /**
     * Creates a user-defined block after checking it does not overlap an existing
     * block on the same date. Nothing calls this except an explicit save button.
     */
    suspend fun createBlock(
        date: LocalDate,
        kind: BlockKind,
        title: String,
        startMinute: Int,
        endMinute: Int,
        energy: Energy? = null,
    ): DayBlock {
        val block = ManualEntry.newBlock(date, kind, title, startMinute, endMinute, energy)
        val overlap = ManualEntry.overlappingBlock(block, blocksOn(date))
        require(overlap == null) { "block overlaps an existing block" }
        db.blocks().upsert(block.toEntity())
        return block
    }

    /** Removes a block and returns its tasks to the inbox (never orphans them). Returns snapshot for Undo. */
    suspend fun deleteBlock(blockId: String): DeletedBlockSnapshot? = db.withTransaction {
        val block = db.blocks().byId(blockId)?.toDomain() ?: return@withTransaction null
        val tasks = db.tasks().inBlock(blockId).map { it.id to it.positionInBlock }
        db.blocks().deleteAndUnplace(blockId, clock().toEpochMilli())
        DeletedBlockSnapshot(block, tasks)
    }

    /** Atomically restores a deleted block and puts its previously placed tasks back. */
    suspend fun restoreBlock(snapshot: DeletedBlockSnapshot) {
        val now = clock().toEpochMilli()
        db.withTransaction {
            db.blocks().upsert(snapshot.block.toEntity())
            snapshot.taskPlacements.forEach { (taskId, position) ->
                db.tasks().place(taskId, snapshot.block.id, position, now)
            }
        }
    }

    /** Atomically unplaces all tasks in blocks of [date] back to inbox and deletes all blocks of [date]. */
    suspend fun clearDay(date: LocalDate): List<DeletedBlockSnapshot> = db.withTransaction {
        val now = clock().toEpochMilli()
        val dayBlocks = db.blocks().forDate(date.toString()).map { it.toDomain() }
        val snapshots = dayBlocks.map { block ->
            val tasks = db.tasks().inBlock(block.id).map { it.id to it.positionInBlock }
            db.blocks().unplaceTasksOf(block.id, now)
            DeletedBlockSnapshot(block, tasks)
        }
        db.blocks().deleteAllOn(date.toString())
        snapshots
    }

    suspend fun restoreDay(snapshots: List<DeletedBlockSnapshot>) {
        val now = clock().toEpochMilli()
        db.withTransaction {
            snapshots.forEach { snap ->
                db.blocks().upsert(snap.block.toEntity())
                snap.taskPlacements.forEach { (taskId, position) ->
                    db.tasks().place(taskId, snap.block.id, position, now)
                }
            }
        }
    }

    /**
     * Creates the four EMPTY frames the user asked for (morning deep, midday rest,
     * evening deep, shallow). It contains no tasks and no durations beyond what the
     * user configured — Nizam never fills them.
     */
    suspend fun addEmptyDayFrames(date: LocalDate, frames: List<DayBlock>) {
        require(frames.all { it.isTemplateFrame }) { "only empty template frames allowed" }
        db.blocks().insertFrames(frames.map { it.toEntity() })
    }

    // ------------------------------------------------------------- block templates

    /**
     * Saves a snapshot of the user's own blocks of [date] as a named template.
     * Called only from an explicit save action; never snapshots an empty day.
     */
    suspend fun saveDayAsTemplate(date: LocalDate, name: String): BlockTemplate {
        val template = BlockTemplates.fromDay(name, blocksOn(date), clock())
        db.withTransaction {
            db.templates().upsert(template.toEntity())
            db.templates().upsertBlocks(
                template.blocks.mapIndexed { index, block -> block.toEntity(template.id, index) },
            )
        }
        return template
    }

    suspend fun templates(): List<BlockTemplate> {
        val headers = db.templates().all()
        val blocksByTemplate = db.templates().allBlocks().groupBy { it.templateId }
        return headers.map { header -> header.toDomain(blocksByTemplate[header.id].orEmpty()) }
    }

    suspend fun deleteTemplate(templateId: String) = db.templates().deleteTemplateWithBlocks(templateId)

    /**
     * Applies a saved template to [date] only on an explicit request. Resolves to
     * the pure [TemplateApplyResult]: all-or-nothing and refuses any overlap.
     */
    suspend fun applyTemplate(templateId: String, date: LocalDate): TemplateApplyResult {
        val header = db.templates().byId(templateId) ?: error("template not found")
        val template = header.toDomain(db.templates().blocksOf(templateId))
        val result = BlockTemplates.apply(template, date, blocksOn(date))
        if (result is TemplateApplyResult.Applied) {
            db.withTransaction {
                result.blocks.forEach { db.blocks().upsert(it.toEntity()) }
            }
        }
        return result
    }

    // ---------------------------------------------------------------- checklists

    suspend fun checklistsForTasks(taskIds: List<String>): Map<String, List<ChecklistView>> {
        if (taskIds.isEmpty()) return emptyMap()
        val lists = db.checklists().forTasks(taskIds)
        if (lists.isEmpty()) return emptyMap()
        val itemsByList = db.checklists().itemsOf(lists.map { it.id })
            .map { it.toDomain() }
            .groupBy { it.checklistId }
        return lists.map { entity ->
            val domain = entity.toDomain(emptyList())
            ChecklistView(domain, itemsByList[entity.id].orEmpty().sortedBy { it.position })
        }.groupBy { it.checklist.taskId.orEmpty() }
    }

    suspend fun checklistsForDate(date: LocalDate): List<ChecklistView> {
        val lists = db.checklists().forDate(date.toString())
        if (lists.isEmpty()) return emptyList()
        val itemsByList = db.checklists().itemsOf(lists.map { it.id })
            .map { it.toDomain() }
            .groupBy { it.checklistId }
        return lists.map { entity ->
            val domain = entity.toDomain(emptyList())
            ChecklistView(domain, itemsByList[entity.id].orEmpty().sortedBy { it.position })
        }
    }

    suspend fun createTaskChecklist(taskId: String, title: String): Checklist {
        val checklist = Checklists.newChecklist(title = title, taskId = taskId, date = null, now = clock())
        db.checklists().upsertChecklist(
            ChecklistEntity(
                id = checklist.id,
                title = checklist.title,
                taskId = checklist.taskId,
                date = null,
                createdAt = checklist.createdAt.toEpochMilli(),
            ),
        )
        return checklist
    }

    suspend fun createDayChecklist(date: LocalDate, title: String): Checklist {
        val checklist = Checklists.newChecklist(title = title, taskId = null, date = date, now = clock())
        db.checklists().upsertChecklist(
            ChecklistEntity(
                id = checklist.id,
                title = checklist.title,
                taskId = null,
                date = date.toString(),
                createdAt = checklist.createdAt.toEpochMilli(),
            ),
        )
        return checklist
    }

    suspend fun renameChecklist(checklistId: String, title: String) {
        val existing = db.checklists().byId(checklistId)?.toDomain(emptyList()) ?: return
        val updated = Checklists.renameChecklist(existing, title)
        db.checklists().updateChecklistTitle(updated.id, updated.title)
    }

    suspend fun deleteChecklist(checklistId: String) {
        db.checklists().deleteChecklistWithItems(checklistId)
    }

    suspend fun addChecklistItem(checklistId: String, text: String): ChecklistItem {
        val existing = db.checklists().itemsOfChecklist(checklistId).map { it.toDomain() }
        val item = Checklists.newItem(checklistId = checklistId, text = text, existingItems = existing)
        db.checklists().upsertItem(
            ChecklistItemEntity(
                id = item.id,
                checklistId = item.checklistId,
                text = item.text,
                isDone = item.isDone,
                doneAt = item.doneAt?.toEpochMilli(),
                position = item.position,
            ),
        )
        return item
    }

    suspend fun renameChecklistItem(itemId: String, text: String) {
        val existing = db.checklists().itemById(itemId)?.toDomain() ?: return
        val updated = Checklists.renameItem(existing, text)
        db.checklists().updateItemText(updated.id, updated.text)
    }

    suspend fun deleteChecklistItem(itemId: String) {
        db.checklists().deleteItem(itemId)
    }

    /** Never modifies parent Task.status. */
    suspend fun toggleItem(itemId: String, done: Boolean) {
        db.checklists().setItemDone(itemId, done, if (done) clock().toEpochMilli() else null)
    }

    /** Neutral estimate-vs-actual mirror for tasks placed in blocks within [from]..[to]. */
    suspend fun estimateAccuracyBetween(from: LocalDate, to: LocalDate): EstimateAccuracySummary? =
        Checklists.summarizeEstimateAccuracy(tasksInBlocksBetween(from, to))

    // ---------------------------------------------------------------- rhythm sessions / overrides

    /**
     * Persists one executed focus session and credits its focus seconds to the
     * chosen task in the same transaction, so estimate-vs-actual stays honest.
     */
    suspend fun recordSession(session: SessionRecord) {
        db.withTransaction {
            db.sessions().insert(session.toEntity())
            val taskId = session.taskId
            if (taskId != null && session.focusSeconds > 0L) {
                db.tasks().addFocusSeconds(taskId, session.focusSeconds, clock().toEpochMilli())
            }
        }
    }

    suspend fun recordOverride(event: OverrideEvent) {
        db.overrides().insert(event.toEntity())
    }

    suspend fun sessionsBetween(from: LocalDate, toInclusive: LocalDate): List<SessionRecord> {
        val zone = zone()
        val fromMs = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val toMs = toInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return db.sessions().between(fromMs, toMs).map { it.toDomain() }
    }

    suspend fun overridesBetween(from: LocalDate, toInclusive: LocalDate): List<OverrideEvent> {
        val zone = zone()
        val fromMs = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val toMs = toInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return db.overrides().between(fromMs, toMs).map { it.toDomain() }
    }

    /** Used for the "first deep block of the day" decision behind the coffee prompt. */
    suspend fun sessionsCountOn(date: LocalDate): Int {
        val zone = zone()
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return db.sessions().countDeepBetween(from, to)
    }

    /**
     * Read-only weekly review computed in `:core` from the user's own planned
     * blocks, placed tasks, recorded sessions and override events.
     */
    suspend fun weekReview(weekDates: List<LocalDate>): WeekStats {
        val from = weekDates.minOrNull() ?: error("week needs at least one date")
        val to = weekDates.maxOrNull()!!
        return WeekReview.build(
            weekDates = weekDates,
            blocks = blocksBetween(from, to),
            tasks = tasksInBlocksBetween(from, to),
            sessions = sessionsBetween(from, to),
            overrides = overridesBetween(from, to),
            zone = zone(),
        )
    }

    // ---------------------------------------------------------------- import/export

    suspend fun importMarkdown(text: String, source: TaskSource = TaskSource.MARKDOWN_IMPORT): Int {
        val result = MarkdownImport.parse(text)
        val now = clock()
        val tasks = result.toTasks(now, source)
        // Idempotent: an id present in the file that already exists is an update, not a copy.
        db.tasks().upsertAll(tasks.map { it.toEntity() })
        return tasks.size
    }

    suspend fun importSharedText(text: String): Int {
        val result = ShareTextParser.parse(text)
        val now = clock()
        val tasks = result.toTasks(now, TaskSource.SHARE_INTENT).map {
            // Shared text never arrives with an energy tag: flag it instead of guessing.
            if (it.energyReviewPending) it else it.copy(energyReviewPending = true)
        }
        db.tasks().upsertAll(tasks.map { it.toEntity() })
        return tasks.size
    }

    suspend fun exportDayMarkdown(date: LocalDate): String {
        val blocks = db.blocks().observeForDate(date.toString()).let { flow -> firstOrNull(flow) }
        val tasks = firstOrNull(db.tasks().observeAll()).map { it.toDomain() }
        val checklists = db.checklists().observeForDate(date.toString()).let { firstOrNull(it) }
        val items = db.checklists().itemsOf(checklists.map { it.id })
        return MarkdownExport.day(
            ExportBundle(
                date = date,
                zone = zone(),
                blocks = blocks.map { it.toDomain() },
                tasks = tasks,
                checklists = checklists.map { it.toDomain(emptyList()) },
                items = items.map { it.toDomain() },
                generatedAt = clock(),
            ),
        )
    }

    // --------------------------------------------------------- energy review & export

    suspend fun pendingEnergyReviewTasks(): List<Task> =
        db.tasks().pendingEnergyReview().map { it.toDomain() }

    /** Explicit user decision clearing energyReviewPending. Never guessed. */
    suspend fun setTaskEnergy(taskId: String, energy: Energy) {
        db.tasks().updateEnergy(
            id = taskId,
            energy = energy.name,
            reviewPending = false,
            now = clock().toEpochMilli(),
        )
    }

    suspend fun exportWeekReviewMarkdown(weekDates: List<LocalDate>): String {
        val from = weekDates.minOrNull() ?: error("week needs at least one date")
        val to = weekDates.maxOrNull()!!
        val stats = weekReview(weekDates)
        val accuracy = estimateAccuracyBetween(from, to)
        val wird = runCatching { wirdWeekStats(from) }.getOrNull()
        return WeekReviewExport.weekReviewMarkdown(
            stats = stats,
            estimateAccuracy = accuracy,
            wirdStats = wird,
            zone = zone(),
            generatedAt = clock(),
        )
    }

    suspend fun exportTasksCsv(): String {
        val tasks = firstOrNull(db.tasks().observeAll()).map { it.toDomain() }
        return WeekReviewExport.tasksCsv(tasks)
    }

    suspend fun taskTitlesByIds(ids: List<String>): Map<String, String> {
        val distinct = ids.distinct()
        if (distinct.isEmpty()) return emptyMap()
        return db.tasks().byIds(distinct).associate { it.id to it.title }
    }

    // ------------------------------------------------------------------- wird

    private var wirdScheduler: () -> Unit = {}

    fun bindWirdScheduler(block: () -> Unit) {
        wirdScheduler = block
    }

    fun scheduleWirdReminders() {
        wirdScheduler()
    }

    suspend fun hijriDayOffset(): Int =
        (db.settings().prayer()?.hijriDayOffset ?: 0).coerceIn(-2, 2)

    suspend fun saveHijriDayOffset(offset: Int) {
        require(offset in -2..2) { "Hijri day offset must be in -2..2" }
        val existing = db.settings().prayer()
        if (existing == null) {
            db.settings().savePrayer(storedSettings.toEntity().copy(hijriDayOffset = offset))
        } else {
            db.settings().updateHijriDayOffset(offset)
        }
        scheduleWirdReminders()
    }

    suspend fun wirdLedger(): WirdLedger = WirdLedger(
        commitments = db.wird().commitments().map { it.toDomain() },
        pauses = db.wird().pauses().map { it.toDomain() },
        acts = db.wird().acts().map { it.toDomain() },
        credits = db.wird().credits().map { it.toDomain() },
    )

    suspend fun wirdPolicy(now: Instant = clock()): WirdPolicy = WirdPolicy(
        ledger = wirdLedger(),
        zone = zone(),
        now = now,
        hijri = HijriCalendar(hijriDayOffset()),
    )

    suspend fun saveWird(wird: Wird) {
        db.wird().upsertCommitment(wird.toEntity())
        scheduleWirdReminders()
    }

    /**
     * Deletes a commitment, cascades its pauses and credits, and deletes DECLARED
     * acts that have zero remaining credits in the same transaction. Shared acts
     * and all MEASURED acts are preserved.
     */
    suspend fun deleteWird(commitmentId: String) {
        db.withTransaction {
            val orphans = wirdLedger().orphanedDeclarationsOnDelete(commitmentId)
            db.wird().deleteCommitment(commitmentId)
            if (orphans.isNotEmpty()) db.wird().deleteActs(orphans.toList())
        }
        scheduleWirdReminders()
    }

    suspend fun pauseWird(commitmentId: String, fromDate: LocalDate) {
        val open = db.wird().pausesFor(commitmentId).any { it.toDate == null }
        if (open) return
        db.wird().upsertPause(WirdPause(commitmentId = commitmentId, fromDate = fromDate).toEntity())
        scheduleWirdReminders()
    }

    suspend fun resumeWird(commitmentId: String, today: LocalDate) {
        db.withTransaction {
            db.wird().pausesFor(commitmentId).map { it.toDomain() }.forEach { pause ->
                val updated = pause.resumedOn(today)
                if (updated == null) db.wird().deletePause(pause.id)
                else if (updated != pause) db.wird().upsertPause(updated.toEntity())
            }
        }
        scheduleWirdReminders()
    }

    /** Evidence only — never creates a credit or infers intention. */
    suspend fun recordMeasuredActFromSession(session: SessionRecord) {
        val act = WirdAct.fromSession(session, zone()) ?: return
        db.wird().insertActIfAbsent(act.toEntity())
    }

    /** Explicit declaration signed immediately to the user's selected commitments. */
    suspend fun declareWirdAct(
        date: LocalDate,
        commitmentIds: Set<String>,
        note: String? = null,
    ) {
        val now = clock()
        val act = WirdAct(date = date, at = now, kind = WirdActKind.DECLARED, focusSeconds = 0L, note = note)
        db.withTransaction {
            db.wird().insertActIfAbsent(act.toEntity())
            commitmentIds.forEach { id ->
                db.wird().insertCredit(WirdCredit(act.id, id, now).toEntity())
            }
        }
        scheduleWirdReminders()
    }

    suspend fun signAct(actId: String, commitmentId: String) {
        db.wird().insertCredit(WirdCredit(actId, commitmentId, clock()).toEntity())
        scheduleWirdReminders()
    }

    suspend fun withdrawCredit(actId: String, commitmentId: String) {
        db.wird().deleteCredit(actId, commitmentId)
        scheduleWirdReminders()
    }

    suspend fun deleteDeclaredAct(actId: String) {
        val act = db.wird().actById(actId) ?: return
        if (act.kind != WirdActKind.DECLARED.name) return
        db.wird().deleteAct(actId)
        scheduleWirdReminders()
    }

    suspend fun wirdWeekStats(containing: LocalDate): WirdWeekStats =
        WirdStats.week(wirdPolicy(), containing)

    // Flow helpers (Room Flows are cold; the MVP screens collect them directly).
    private suspend fun <T> firstOrNull(flow: Flow<List<T>>): List<T> = flow.first()
}

/** In-memory snapshot for atomic Undo of deleting a block or clearing a day. */
data class DeletedBlockSnapshot(
    val block: DayBlock,
    val taskPlacements: List<Pair<String, Int>>,
)
