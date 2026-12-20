package com.nizam.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.nizam.core.data.Checklist
import com.nizam.core.data.ChecklistItem
import com.nizam.core.data.OverrideEvent
import com.nizam.core.data.OverrideKind
import com.nizam.core.data.SessionRecord
import com.nizam.core.data.Task
import com.nizam.core.data.TaskSource
import com.nizam.core.data.TaskStatus
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import com.nizam.core.energy.EnergyAnchor
import com.nizam.core.energy.EnergyWindowSpec
import com.nizam.core.planning.BlockTemplate
import com.nizam.core.planning.TemplateBlock
import com.nizam.core.prayer.HighLatRule
import com.nizam.core.prayer.MadhabChoice
import com.nizam.core.prayer.PrayerId
import com.nizam.core.prayer.PrayerMethod
import com.nizam.core.prayer.PrayerSettings
import com.nizam.core.wird.AnchoredWird
import com.nizam.core.wird.CycleEndReminder
import com.nizam.core.wird.QuotaWird
import com.nizam.core.wird.Wird
import com.nizam.core.wird.WirdAct
import com.nizam.core.wird.WirdActKind
import com.nizam.core.wird.WirdCredit
import com.nizam.core.wird.WirdCycle
import com.nizam.core.wird.WirdPause
import com.nizam.core.wird.WirdReminder
import com.nizam.core.wird.WirdRequirement
import com.nizam.core.wird.WirdSchedule
import kotlinx.coroutines.flow.Flow
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * MODULE 4 — STORAGE.
 *
 * Room mirrors the domain model in :core one-to-one and maps explicitly. The
 * mapping layer is the only place that knows about SQL, which is what makes a
 * future Obsidian/Notion adapter purely additive: it writes to the repository,
 * never to the database.
 *
 * Columns that exist today *only* for a future integration:
 *   tasks.external_ref  — the id of this task inside the other system
 *   tasks.source        — provenance, used to de-duplicate imports
 *   tasks.updated_at    — basis for last-writer-wins merge
 *   schema_version      — see NizamDatabase.VERSION
 */

@Entity(
    tableName = "tasks",
    indices = [
        Index("block_id"),
        Index("status"),
        Index(value = ["external_ref"], unique = true),
    ],
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val notes: String,
    val energy: String,
    @ColumnInfo(name = "energy_review_pending") val energyReviewPending: Boolean,
    @ColumnInfo(name = "estimate_minutes") val estimateMinutes: Int?,
    val status: String,
    @ColumnInfo(name = "block_id") val blockId: String?,
    @ColumnInfo(name = "project_id") val projectId: String?,
    val tags: String,
    @ColumnInfo(name = "position_in_block") val positionInBlock: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "completed_at") val completedAt: Long?,
    val source: String,
    @ColumnInfo(name = "external_ref") val externalRef: String?,
    @ColumnInfo(name = "actual_focus_seconds") val actualFocusSeconds: Long,
)

@Entity(tableName = "checklists", indices = [Index("task_id")])
data class ChecklistEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "task_id") val taskId: String?,
    val date: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(tableName = "checklist_items", indices = [Index("checklist_id")])
data class ChecklistItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "checklist_id") val checklistId: String,
    val text: String,
    @ColumnInfo(name = "is_done") val isDone: Boolean,
    @ColumnInfo(name = "done_at") val doneAt: Long?,
    val position: Int,
)

@Entity(tableName = "day_blocks", indices = [Index(value = ["date"])])
data class BlockEntity(
    @PrimaryKey val id: String,
    val date: String,
    val kind: String,
    val title: String,
    @ColumnInfo(name = "start_minute") val startMinuteOfDay: Int,
    @ColumnInfo(name = "end_minute") val endMinuteOfDay: Int,
    val energy: String?,
    @ColumnInfo(name = "is_template_frame") val isTemplateFrame: Boolean,
)

@Entity(tableName = "sessions", indices = [Index("task_id")])
data class SessionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String?,
    @ColumnInfo(name = "block_id") val blockId: String?,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long,
    @ColumnInfo(name = "focus_seconds") val focusSeconds: Long,
    @ColumnInfo(name = "breaks_due") val breaksDue: Int,
    @ColumnInfo(name = "breaks_taken") val breaksTaken: Int,
    @ColumnInfo(name = "override_reason") val overrideReason: String?,
    @ColumnInfo(name = "label") val label: String? = null,
)

/** Deliberate bypasses recorded for honest self-review (charging escape, early block end). */
@Entity(tableName = "overrides", indices = [Index(value = ["at"])])
data class OverrideEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val at: Long,
    val note: String,
)

/** User-saved reusable routine header (blocks live in `template_blocks`). */
@Entity(tableName = "block_templates")
data class TemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(
    tableName = "template_blocks",
    primaryKeys = ["template_id", "position"],
    indices = [Index(value = ["template_id"])],
)
data class TemplateBlockEntity(
    @ColumnInfo(name = "template_id") val templateId: String,
    val position: Int,
    val kind: String,
    val title: String,
    @ColumnInfo(name = "start_minute") val startMinuteOfDay: Int,
    @ColumnInfo(name = "end_minute") val endMinuteOfDay: Int,
    val energy: String?,
)

/**
 * Single-row table (id is always 0).
 *
 * Schema history:
 *  v1 — initial columns (highLatitudeRule was stored but ignored by the old mapper).
 *  v2 — customFajrAngle / customIshaAngle / preAdhanMinutes added so the whole
 *       PrayerSettings round-trips (see MIGRATION_1_2; defaults match PrayerSettings).
 *  v3 — `overrides` table so OverrideEvents survive instead of only reaching logcat.
 *  v4 — `block_templates` + `template_blocks` for user-saved, manually applied routines.
 *  v5 — sessions may be ad-hoc focus sessions: nullable task_id + a `label`.
 */
@Entity(tableName = "prayer_settings")
data class PrayerSettingsEntity(
    @PrimaryKey val id: Int = 0,
    val latitude: Double,
    val longitude: Double,
    val timeZone: String,
    val method: String,
    val madhab: String,
    val highLatitudeRule: String,
    val offsets: String,          // "FAJR=-2;ISHA=3"
    @ColumnInfo(defaultValue = "18.0") val customFajrAngle: Double,
    @ColumnInfo(defaultValue = "17.0") val customIshaAngle: Double,
    val showMidnight: Boolean,
    val showQiyam: Boolean,
    val adhanEnabled: Boolean,
    val wakeAnchor: String,
    @ColumnInfo(defaultValue = "0") val preAdhanMinutes: Int,
    @ColumnInfo(name = "hijri_day_offset", defaultValue = "0") val hijriDayOffset: Int = 0,
)

@Entity(tableName = "energy_windows")
data class EnergyWindowEntity(
    @PrimaryKey val id: String,
    val anchorType: String,       // CLOCK | AFTER_PRAYER
    val anchorValue: String,      // "13:00" or "FAJR"
    val offsetMinutes: Int,
    val durationMinutes: Int,
    val energy: String,
    val labelAr: String,
    val labelEn: String,
    val position: Int,
)

/** User-authored standing commitments (AnchoredWird or QuotaWird). */
@Entity(tableName = "standing_commitments")
data class StandingCommitmentEntity(
    @PrimaryKey val id: String,
    val variant: String,                                       // ANCHORED | QUOTA
    val name: String,
    @ColumnInfo(name = "schedule_type") val scheduleType: String?,        // DAILY | WEEK_DAYS | HIJRI_DAYS
    @ColumnInfo(name = "schedule_value") val scheduleValue: String?,      // null | "MONDAY,THURSDAY" | "13,14,15"
    @ColumnInfo(name = "requirement_type") val requirementType: String?,  // CHECKED_ONLY | TIMED
    @ColumnInfo(name = "requirement_minutes") val requirementMinutes: Int?,
    @ColumnInfo(name = "reminder_type") val reminderType: String?,        // AT_CLOCK | AFTER_PRAYER | PREVIOUS_EVENING
    @ColumnInfo(name = "reminder_value") val reminderValue: String?,      // "05:30" or PrayerId.name
    @ColumnInfo(name = "reminder_offset_minutes") val reminderOffsetMinutes: Int?,
    val notify: Boolean,
    @ColumnInfo(name = "target_count") val targetCount: Int?,
    @ColumnInfo(name = "cycle_type") val cycleType: String?,              // WEEK_SAT | MONTH_GREGORIAN | MONTH_HIJRI
    @ColumnInfo(name = "cycle_reminder_days_before") val cycleReminderDaysBefore: Int?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val position: Int,
)

/** Pause intervals for a commitment (both endpoints inclusive; null toDate = open pause). */
@Entity(
    tableName = "wird_pauses",
    foreignKeys = [
        ForeignKey(
            entity = StandingCommitmentEntity::class,
            parentColumns = ["id"],
            childColumns = ["commitment_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["commitment_id"])],
)
data class WirdPauseEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "commitment_id") val commitmentId: String,
    @ColumnInfo(name = "from_date") val fromDate: String,
    @ColumnInfo(name = "to_date") val toDate: String?,
)

/** Evidence of an act: MEASURED (from a session) or DECLARED (manual check-in). */
@Entity(
    tableName = "wird_acts",
    indices = [
        Index(value = ["session_id"], unique = true),
        Index(value = ["date"]),
    ],
)
data class WirdActEntity(
    @PrimaryKey val id: String,
    val date: String,
    val at: Long,
    val kind: String,                                          // MEASURED | DECLARED
    @ColumnInfo(name = "focus_seconds") val focusSeconds: Long,
    @ColumnInfo(name = "session_id") val sessionId: String?,
    val note: String?,
)

/** Explicit intention linking an act to a commitment. Never inferred. */
@Entity(
    tableName = "wird_credits",
    primaryKeys = ["act_id", "commitment_id"],
    foreignKeys = [
        ForeignKey(
            entity = WirdActEntity::class,
            parentColumns = ["id"],
            childColumns = ["act_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = StandingCommitmentEntity::class,
            parentColumns = ["id"],
            childColumns = ["commitment_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["commitment_id"])],
)
data class WirdCreditEntity(
    @ColumnInfo(name = "act_id") val actId: String,
    @ColumnInfo(name = "commitment_id") val commitmentId: String,
    @ColumnInfo(name = "intended_at") val intendedAt: Long,
)

class Converters {
    @TypeConverter fun instantToLong(value: Long?): java.time.Instant? = value?.let(java.time.Instant::ofEpochMilli)
    @TypeConverter fun longToInstant(value: java.time.Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun dateToString(value: LocalDate?): String? = value?.toString()
    @TypeConverter fun stringToDate(value: String?): LocalDate? = value?.let(LocalDate::parse)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE status != 'DROPPED' ORDER BY position_in_block, created_at")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE block_id = :blockId ORDER BY position_in_block")
    fun observeInBlock(blockId: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE block_id = :blockId AND status != 'DROPPED' ORDER BY position_in_block, created_at")
    suspend fun inBlock(blockId: String): List<TaskEntity>

    /** Tasks the user placed in any block of one date (used for the day timeline). */
    @Query(
        "SELECT t.* FROM tasks t INNER JOIN day_blocks b ON t.block_id = b.id " +
            "WHERE b.date = :date AND t.status != 'DROPPED' ORDER BY t.position_in_block, t.created_at",
    )
    suspend fun inBlocksOfDate(date: String): List<TaskEntity>

    /** Tasks placed in blocks across a range of dates (used for the week strip counts). */
    @Query(
        "SELECT t.* FROM tasks t INNER JOIN day_blocks b ON t.block_id = b.id " +
            "WHERE b.date BETWEEN :from AND :to AND t.status != 'DROPPED' ORDER BY t.position_in_block, t.created_at",
    )
    suspend fun inBlocksBetween(from: String, to: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE block_id IS NULL AND status != 'DROPPED' ORDER BY created_at")
    fun observeInbox(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE status = 'DROPPED' ORDER BY updated_at DESC")
    suspend fun dropped(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun byId(id: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE external_ref = :ref LIMIT 1")
    suspend fun byExternalRef(ref: String): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tasks: List<TaskEntity>)

    @Query("UPDATE tasks SET block_id = :blockId, position_in_block = :position, updated_at = :now WHERE id = :id")
    suspend fun place(id: String, blockId: String?, position: Int, now: Long)

    @Query("UPDATE tasks SET status = :status, completed_at = :completedAt, updated_at = :now WHERE id = :id")
    suspend fun setStatus(id: String, status: String, completedAt: Long?, now: Long)

    @Query("UPDATE tasks SET actual_focus_seconds = actual_focus_seconds + :seconds, updated_at = :now WHERE id = :id")
    suspend fun addFocusSeconds(id: String, seconds: Long, now: Long)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM tasks WHERE energy_review_pending = 1 AND status != 'DROPPED' ORDER BY updated_at DESC")
    suspend fun pendingEnergyReview(): List<TaskEntity>

    @Query("UPDATE tasks SET energy = :energy, energy_review_pending = :reviewPending, updated_at = :now WHERE id = :id")
    suspend fun updateEnergy(id: String, energy: String, reviewPending: Boolean, now: Long)

    @Query("SELECT * FROM tasks WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<TaskEntity>
}

@Dao
interface ChecklistDao {
    @Query("SELECT * FROM checklists WHERE id = :id")
    suspend fun byId(id: String): ChecklistEntity?

    @Query("SELECT * FROM checklists WHERE task_id = :taskId ORDER BY created_at")
    suspend fun forTask(taskId: String): List<ChecklistEntity>

    @Query("SELECT * FROM checklists WHERE task_id IN (:taskIds) ORDER BY created_at")
    suspend fun forTasks(taskIds: List<String>): List<ChecklistEntity>

    @Query("SELECT * FROM checklists WHERE date = :date AND task_id IS NULL ORDER BY created_at")
    suspend fun forDate(date: String): List<ChecklistEntity>

    @Query("SELECT * FROM checklists WHERE date = :date")
    fun observeForDate(date: String): Flow<List<ChecklistEntity>>

    @Query("SELECT * FROM checklist_items WHERE checklist_id IN (:ids) ORDER BY position")
    suspend fun itemsOf(ids: List<String>): List<ChecklistItemEntity>

    @Query("SELECT * FROM checklist_items WHERE checklist_id = :checklistId ORDER BY position")
    suspend fun itemsOfChecklist(checklistId: String): List<ChecklistItemEntity>

    @Query("SELECT * FROM checklist_items WHERE id = :id")
    suspend fun itemById(id: String): ChecklistItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertChecklist(entity: ChecklistEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertItem(entity: ChecklistItemEntity)

    @Query("UPDATE checklists SET title = :title WHERE id = :id")
    suspend fun updateChecklistTitle(id: String, title: String)

    @Query("UPDATE checklist_items SET text = :text WHERE id = :id")
    suspend fun updateItemText(id: String, text: String)

    @Query("UPDATE checklist_items SET is_done = :done, done_at = :doneAt WHERE id = :id")
    suspend fun setItemDone(id: String, done: Boolean, doneAt: Long?)

    @Query("DELETE FROM checklist_items WHERE id = :id")
    suspend fun deleteItem(id: String)

    @Query("DELETE FROM checklist_items WHERE checklist_id = :checklistId")
    suspend fun deleteItemsOf(checklistId: String)

    @Query("DELETE FROM checklists WHERE id = :id")
    suspend fun deleteChecklist(id: String)

    @Transaction
    suspend fun deleteChecklistWithItems(id: String) {
        deleteItemsOf(id)
        deleteChecklist(id)
    }
}

@Dao
interface BlockDao {
    @Query("SELECT * FROM day_blocks WHERE date = :date ORDER BY start_minute")
    fun observeForDate(date: String): Flow<List<BlockEntity>>

    @Query("SELECT * FROM day_blocks WHERE date = :date ORDER BY start_minute")
    suspend fun forDate(date: String): List<BlockEntity>

    @Query("SELECT * FROM day_blocks WHERE date BETWEEN :from AND :to ORDER BY date, start_minute")
    suspend fun between(from: String, to: String): List<BlockEntity>

    @Query("SELECT * FROM day_blocks WHERE id = :id")
    suspend fun byId(id: String): BlockEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(block: BlockEntity)
    @Query("DELETE FROM day_blocks WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM day_blocks WHERE date = :date") suspend fun deleteAllOn(date: String)

    @Query("UPDATE tasks SET block_id = NULL, position_in_block = 0, updated_at = :now WHERE block_id = :blockId")
    suspend fun unplaceTasksOf(blockId: String, now: Long)

    /**
     * Deleting a block must never orphan its tasks (an orphan with a dead
     * block_id is neither in a block nor in the inbox): they return to the
     * inbox in the same transaction.
     */
    @Transaction
    suspend fun deleteAndUnplace(blockId: String, now: Long) {
        unplaceTasksOf(blockId, now)
        delete(blockId)
    }

    /** Used only when the user explicitly asks to insert the four empty frames. */
    @Transaction
    suspend fun insertFrames(blocks: List<BlockEntity>) = blocks.forEach { upsert(it) }
}

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(session: SessionEntity)
    @Query("SELECT SUM(focus_seconds) FROM sessions WHERE task_id = :taskId") suspend fun totalFor(taskId: String): Long?
    @Query("SELECT * FROM sessions WHERE started_at >= :from ORDER BY started_at") suspend fun since(from: Long): List<SessionEntity>
    @Query("SELECT * FROM sessions WHERE started_at >= :from AND started_at < :to ORDER BY started_at")
    suspend fun between(from: Long, to: Long): List<SessionEntity>
    @Query("SELECT COUNT(*) FROM sessions WHERE started_at >= :from AND started_at < :to AND focus_seconds > 0")
    suspend fun countBetween(from: Long, to: Long): Int

    @Query(
        "SELECT COUNT(*) FROM sessions s LEFT JOIN day_blocks b ON s.block_id = b.id " +
            "WHERE s.started_at >= :from AND s.started_at < :to " +
            "AND (b.kind = 'DEEP_WORK' OR s.block_id LIKE 'focus-%')",
    )
    suspend fun countDeepBetween(from: Long, to: Long): Int
}

@Dao
interface OverrideDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(event: OverrideEntity)
    @Query("SELECT * FROM overrides ORDER BY at DESC") suspend fun all(): List<OverrideEntity>
    @Query("SELECT * FROM overrides WHERE at >= :from AND at < :to ORDER BY at DESC")
    suspend fun between(from: Long, to: Long): List<OverrideEntity>
}

@Dao
interface TemplateDao {
    @Query("SELECT * FROM block_templates ORDER BY created_at DESC")
    suspend fun all(): List<TemplateEntity>

    @Query("SELECT * FROM template_blocks ORDER BY template_id, position")
    suspend fun allBlocks(): List<TemplateBlockEntity>

    @Query("SELECT * FROM block_templates WHERE id = :id")
    suspend fun byId(id: String): TemplateEntity?

    @Query("SELECT * FROM template_blocks WHERE template_id = :id ORDER BY position")
    suspend fun blocksOf(id: String): List<TemplateBlockEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(template: TemplateEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertBlocks(blocks: List<TemplateBlockEntity>)

    @Query("DELETE FROM template_blocks WHERE template_id = :id") suspend fun deleteBlocks(id: String)
    @Query("DELETE FROM block_templates WHERE id = :id") suspend fun deleteTemplate(id: String)

    @Transaction
    suspend fun deleteTemplateWithBlocks(id: String) {
        deleteBlocks(id)
        deleteTemplate(id)
    }
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM prayer_settings WHERE id = 0") suspend fun prayer(): PrayerSettingsEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePrayer(entity: PrayerSettingsEntity)

    @Query("UPDATE prayer_settings SET hijri_day_offset = :offset WHERE id = 0")
    suspend fun updateHijriDayOffset(offset: Int)

    @Query("SELECT * FROM energy_windows ORDER BY position") suspend fun energyWindows(): List<EnergyWindowEntity>
    @Query("DELETE FROM energy_windows") suspend fun clearEnergyWindows()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveEnergyWindows(windows: List<EnergyWindowEntity>)

    /**
     * The user's window list is the whole truth: clear and rewrite in one
     * transaction so deleting a window (or all of them) cannot leave stale rows
     * behind or leave the stored list out of sync with the editor.
     */
    @Transaction
    suspend fun replaceEnergyWindows(windows: List<EnergyWindowEntity>) {
        clearEnergyWindows()
        saveEnergyWindows(windows)
    }
}

@Dao
interface WirdDao {
    @Query("SELECT * FROM standing_commitments ORDER BY position, created_at")
    suspend fun commitments(): List<StandingCommitmentEntity>

    @Query("SELECT * FROM standing_commitments WHERE id = :id")
    suspend fun commitmentById(id: String): StandingCommitmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCommitment(entity: StandingCommitmentEntity)

    @Query("DELETE FROM standing_commitments WHERE id = :id")
    suspend fun deleteCommitment(id: String)

    @Query("SELECT * FROM wird_pauses ORDER BY from_date")
    suspend fun pauses(): List<WirdPauseEntity>

    @Query("SELECT * FROM wird_pauses WHERE commitment_id = :commitmentId ORDER BY from_date")
    suspend fun pausesFor(commitmentId: String): List<WirdPauseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPause(entity: WirdPauseEntity)

    @Query("DELETE FROM wird_pauses WHERE id = :id")
    suspend fun deletePause(id: String)

    @Query("SELECT * FROM wird_acts ORDER BY at DESC")
    suspend fun acts(): List<WirdActEntity>

    @Query("SELECT * FROM wird_acts WHERE date = :date ORDER BY at DESC")
    suspend fun actsOn(date: String): List<WirdActEntity>

    @Query("SELECT * FROM wird_acts WHERE id = :id")
    suspend fun actById(id: String): WirdActEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertActIfAbsent(entity: WirdActEntity)

    @Query("DELETE FROM wird_acts WHERE id = :id")
    suspend fun deleteAct(id: String)

    @Query("DELETE FROM wird_acts WHERE id IN (:ids)")
    suspend fun deleteActs(ids: List<String>)

    @Query("SELECT * FROM wird_credits ORDER BY intended_at")
    suspend fun credits(): List<WirdCreditEntity>

    /** IGNORE preserves the original intended_at on repeated confirmation. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCredit(entity: WirdCreditEntity)

    @Query("DELETE FROM wird_credits WHERE act_id = :actId AND commitment_id = :commitmentId")
    suspend fun deleteCredit(actId: String, commitmentId: String)
}

@Database(
    entities = [
        TaskEntity::class, ChecklistEntity::class, ChecklistItemEntity::class,
        BlockEntity::class, SessionEntity::class, OverrideEntity::class,
        TemplateEntity::class, TemplateBlockEntity::class,
        PrayerSettingsEntity::class, EnergyWindowEntity::class,
        StandingCommitmentEntity::class, WirdPauseEntity::class,
        WirdActEntity::class, WirdCreditEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class NizamDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun checklists(): ChecklistDao
    abstract fun blocks(): BlockDao
    abstract fun sessions(): SessionDao
    abstract fun overrides(): OverrideDao
    abstract fun templates(): TemplateDao
    abstract fun settings(): SettingsDao
    abstract fun wird(): WirdDao

    companion object {
        /** Bump with a Migration; never use destructive migration on user data. */
        const val SCHEMA_VERSION = 6

        /** v1 -> v2: add the prayer setting columns that v1 could not persist. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE prayer_settings ADD COLUMN customFajrAngle REAL NOT NULL DEFAULT 18.0")
                db.execSQL("ALTER TABLE prayer_settings ADD COLUMN customIshaAngle REAL NOT NULL DEFAULT 17.0")
                db.execSQL("ALTER TABLE prayer_settings ADD COLUMN preAdhanMinutes INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v2 -> v3: persist OverrideEvents instead of writing them to logcat only. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `overrides` (" +
                        "`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `at` INTEGER NOT NULL, " +
                        "`note` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_overrides_at` ON `overrides` (`at`)")
            }
        }

        /** v3 -> v4: user-saved block templates (header + ordered blocks). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `block_templates` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `template_blocks` (" +
                        "`template_id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`start_minute` INTEGER NOT NULL, `end_minute` INTEGER NOT NULL, " +
                        "`energy` TEXT, PRIMARY KEY(`template_id`, `position`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_template_blocks_template_id` " +
                        "ON `template_blocks` (`template_id`)",
                )
            }
        }

        /**
         * v4 -> v5: ad-hoc focus sessions may have no task (free-text `label`).
         * SQLite cannot relax NOT NULL in place, so the table is rebuilt and the
         * old rows are copied unchanged.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sessions_new` (" +
                        "`id` TEXT NOT NULL, `task_id` TEXT, `block_id` TEXT, " +
                        "`started_at` INTEGER NOT NULL, `ended_at` INTEGER NOT NULL, " +
                        "`focus_seconds` INTEGER NOT NULL, `breaks_due` INTEGER NOT NULL, " +
                        "`breaks_taken` INTEGER NOT NULL, `override_reason` TEXT, `label` TEXT, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT INTO `sessions_new` (`id`, `task_id`, `block_id`, `started_at`, `ended_at`, " +
                        "`focus_seconds`, `breaks_due`, `breaks_taken`, `override_reason`, `label`) " +
                        "SELECT `id`, `task_id`, `block_id`, `started_at`, `ended_at`, " +
                        "`focus_seconds`, `breaks_due`, `breaks_taken`, `override_reason`, NULL " +
                        "FROM `sessions`",
                )
                db.execSQL("DROP TABLE `sessions`")
                db.execSQL("ALTER TABLE `sessions_new` RENAME TO `sessions`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_sessions_task_id` ON `sessions` (`task_id`)",
                )
            }
        }

        /** v5 -> v6: add prayer_settings.hijri_day_offset and the 4 wird tables. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `prayer_settings` ADD COLUMN `hijri_day_offset` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `standing_commitments` (" +
                        "`id` TEXT NOT NULL, `variant` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`schedule_type` TEXT, `schedule_value` TEXT, " +
                        "`requirement_type` TEXT, `requirement_minutes` INTEGER, " +
                        "`reminder_type` TEXT, `reminder_value` TEXT, `reminder_offset_minutes` INTEGER, " +
                        "`notify` INTEGER NOT NULL, `target_count` INTEGER, `cycle_type` TEXT, " +
                        "`cycle_reminder_days_before` INTEGER, `created_at` INTEGER NOT NULL, " +
                        "`position` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wird_pauses` (" +
                        "`id` TEXT NOT NULL, `commitment_id` TEXT NOT NULL, " +
                        "`from_date` TEXT NOT NULL, `to_date` TEXT, PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`commitment_id`) REFERENCES `standing_commitments`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wird_pauses_commitment_id` " +
                        "ON `wird_pauses` (`commitment_id`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wird_acts` (" +
                        "`id` TEXT NOT NULL, `date` TEXT NOT NULL, `at` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, `focus_seconds` INTEGER NOT NULL, " +
                        "`session_id` TEXT, `note` TEXT, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_wird_acts_session_id` " +
                        "ON `wird_acts` (`session_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wird_acts_date` ON `wird_acts` (`date`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wird_credits` (" +
                        "`act_id` TEXT NOT NULL, `commitment_id` TEXT NOT NULL, " +
                        "`intended_at` INTEGER NOT NULL, PRIMARY KEY(`act_id`, `commitment_id`), " +
                        "FOREIGN KEY(`act_id`) REFERENCES `wird_acts`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`commitment_id`) REFERENCES `standing_commitments`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wird_credits_commitment_id` " +
                        "ON `wird_credits` (`commitment_id`)",
                )
            }
        }

        @Volatile private var instance: NizamDatabase? = null

        fun get(context: android.content.Context): NizamDatabase =
            instance ?: synchronized(this) {
                instance ?: androidx.room.Room.databaseBuilder(
                    context.applicationContext,
                    NizamDatabase::class.java,
                    "nizam.db",
                ).addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                )
                    .build().also { instance = it }
            }
    }
}

// ------------------------------------------------------------------- mappers

object Mappers {
    fun TaskEntity.toDomain(): Task = Task(
        id = id, title = title, notes = notes,
        energy = Energy.valueOf(energy),
        energyReviewPending = energyReviewPending,
        estimateMinutes = estimateMinutes,
        status = TaskStatus.valueOf(status),
        blockId = blockId, projectId = projectId,
        tags = tags.split(';').filter { it.isNotBlank() },
        positionInBlock = positionInBlock,
        createdAt = java.time.Instant.ofEpochMilli(createdAt),
        updatedAt = java.time.Instant.ofEpochMilli(updatedAt),
        completedAt = completedAt?.let(java.time.Instant::ofEpochMilli),
        source = TaskSource.valueOf(source),
        externalRef = externalRef,
        actualFocusSeconds = actualFocusSeconds,
    )

    fun Task.toEntity(): TaskEntity = TaskEntity(
        id = id, title = title, notes = notes, energy = energy.name,
        energyReviewPending = energyReviewPending,
        estimateMinutes = estimateMinutes, status = status.name,
        blockId = blockId, projectId = projectId,
        tags = tags.joinToString(";"),
        positionInBlock = positionInBlock,
        createdAt = createdAt.toEpochMilli(), updatedAt = updatedAt.toEpochMilli(),
        completedAt = completedAt?.toEpochMilli(),
        source = source.name, externalRef = externalRef,
        actualFocusSeconds = actualFocusSeconds,
    )

    fun ChecklistItemEntity.toDomain() = ChecklistItem(
        id = id, checklistId = checklistId, text = text,
        isDone = isDone, doneAt = doneAt?.let(java.time.Instant::ofEpochMilli), position = position,
    )

    fun ChecklistEntity.toDomain(items: List<ChecklistItemEntity>) = Checklist(
        id = id, title = title, taskId = taskId,
        date = date?.let(LocalDate::parse),
        createdAt = java.time.Instant.ofEpochMilli(createdAt),
    )

    fun BlockEntity.toDomain(): DayBlock = DayBlock(
        id = id,
        date = LocalDate.parse(date),
        kind = BlockKind.valueOf(kind),
        title = title,
        startMinuteOfDay = startMinuteOfDay,
        endMinuteOfDay = endMinuteOfDay,
        energy = energy?.let(Energy::valueOf),
        isTemplateFrame = isTemplateFrame,
    )

    fun DayBlock.toEntity(): BlockEntity = BlockEntity(
        id = id, date = date.toString(), kind = kind.name, title = title,
        startMinuteOfDay = startMinuteOfDay, endMinuteOfDay = endMinuteOfDay,
        energy = energy?.name, isTemplateFrame = isTemplateFrame,
    )

    fun SessionRecord.toEntity() = SessionEntity(
        id = id, taskId = taskId, blockId = blockId,
        startedAt = startedAt.toEpochMilli(), endedAt = endedAt.toEpochMilli(),
        focusSeconds = focusSeconds, breaksDue = breaksDue, breaksTaken = breaksTaken,
        overrideReason = overrideReason, label = label,
    )

    fun SessionEntity.toDomain() = SessionRecord(
        id = id, taskId = taskId, blockId = blockId,
        startedAt = java.time.Instant.ofEpochMilli(startedAt),
        endedAt = java.time.Instant.ofEpochMilli(endedAt),
        focusSeconds = focusSeconds, breaksDue = breaksDue, breaksTaken = breaksTaken,
        overrideReason = overrideReason, label = label,
    )

    fun OverrideEvent.toEntity() = OverrideEntity(
        id = id, kind = kind.name, at = at.toEpochMilli(), note = note,
    )

    fun OverrideEntity.toDomain() = OverrideEvent(
        id = id,
        kind = OverrideKind.valueOf(kind),
        at = java.time.Instant.ofEpochMilli(at),
        note = note,
    )

    fun BlockTemplate.toEntity() = TemplateEntity(
        id = id, name = name, createdAt = createdAt.toEpochMilli(),
    )

    fun TemplateBlock.toEntity(templateId: String, position: Int) = TemplateBlockEntity(
        templateId = templateId,
        position = position,
        kind = kind.name,
        title = title,
        startMinuteOfDay = startMinuteOfDay,
        endMinuteOfDay = endMinuteOfDay,
        energy = energy?.name,
    )

    fun TemplateEntity.toDomain(blocks: List<TemplateBlockEntity>) = BlockTemplate(
        id = id,
        name = name,
        blocks = blocks.sortedBy { it.position }.map { it.toDomain() },
        createdAt = java.time.Instant.ofEpochMilli(createdAt),
    )

    fun TemplateBlockEntity.toDomain() = TemplateBlock(
        kind = BlockKind.valueOf(kind),
        title = title,
        startMinuteOfDay = startMinuteOfDay,
        endMinuteOfDay = endMinuteOfDay,
        energy = energy?.let(Energy::valueOf),
    )

    fun PrayerSettingsEntity.toDomain() = PrayerSettings(
        latitude = latitude, longitude = longitude,
        timeZone = ZoneId.of(timeZone),
        method = PrayerMethod.valueOf(method),
        madhab = MadhabChoice.valueOf(madhab),
        highLatitudeRule = runCatching { HighLatRule.valueOf(highLatitudeRule) }
            .getOrDefault(HighLatRule.MIDDLE_OF_THE_NIGHT),
        manualOffsetsMinutes = offsets.split(';')
            .mapNotNull { pair ->
                val (k, v) = pair.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
                runCatching { PrayerId.valueOf(k) to v.trim().toInt() }.getOrNull()
            }.toMap(),
        customFajrAngle = customFajrAngle,
        customIshaAngle = customIshaAngle,
        showMidnight = showMidnight, showQiyam = showQiyam,
        wakeAnchor = PrayerId.valueOf(wakeAnchor),
        adhanEnabled = adhanEnabled,
        preAdhanMinutes = preAdhanMinutes,
    )

    fun PrayerSettings.toEntity() = PrayerSettingsEntity(
        latitude = latitude, longitude = longitude, timeZone = timeZone.id,
        method = method.name, madhab = madhab.name,
        highLatitudeRule = highLatitudeRule.name,
        offsets = manualOffsetsMinutes.entries.joinToString(";") { "${it.key}=${it.value}" },
        customFajrAngle = customFajrAngle,
        customIshaAngle = customIshaAngle,
        showMidnight = showMidnight, showQiyam = showQiyam,
        adhanEnabled = adhanEnabled, wakeAnchor = wakeAnchor.name,
        preAdhanMinutes = preAdhanMinutes,
    )

    fun EnergyWindowEntity.toDomain() = EnergyWindowSpec(
        anchor = when (anchorType) {
            "CLOCK" -> EnergyAnchor.Clock(LocalTime.parse(anchorValue))
            else -> EnergyAnchor.AfterPrayer(PrayerId.valueOf(anchorValue), offsetMinutes)
        },
        durationMinutes = durationMinutes,
        energy = Energy.valueOf(energy),
        labelAr = labelAr,
        labelEn = labelEn,
    )

    fun EnergyWindowSpec.toEntity(position: Int) = EnergyWindowEntity(
        id = "w$position",
        anchorType = when (anchor) {
            is EnergyAnchor.Clock -> "CLOCK"
            is EnergyAnchor.AfterPrayer -> "AFTER_PRAYER"
        },
        anchorValue = when (val a = anchor) {
            is EnergyAnchor.Clock -> a.time.toString()
            is EnergyAnchor.AfterPrayer -> a.id.name
        },
        offsetMinutes = (anchor as? EnergyAnchor.AfterPrayer)?.offsetMinutes ?: 0,
        durationMinutes = durationMinutes,
        energy = energy.name,
        labelAr = labelAr, labelEn = labelEn, position = position,
    )
}

// ------------------------------------------------------------------- wird mappers

object WirdMappers {
    fun Wird.toEntity(): StandingCommitmentEntity = when (this) {
        is AnchoredWird -> {
            val (schedType, schedVal) = when (val s = schedule) {
                WirdSchedule.Daily -> "DAILY" to null
                is WirdSchedule.WeekDays -> "WEEK_DAYS" to s.days.joinToString(",") { it.name }
                is WirdSchedule.HijriDays -> "HIJRI_DAYS" to s.days.sorted().joinToString(",")
            }
            val (reqType, reqMin) = when (val r = requirement) {
                WirdRequirement.CheckedOnly -> "CHECKED_ONLY" to null
                is WirdRequirement.Timed -> "TIMED" to r.minMinutes
            }
            val rem = encodeReminder(reminder)
            StandingCommitmentEntity(
                id = id, variant = "ANCHORED", name = name,
                scheduleType = schedType, scheduleValue = schedVal,
                requirementType = reqType, requirementMinutes = reqMin,
                reminderType = rem.first, reminderValue = rem.second, reminderOffsetMinutes = rem.third,
                notify = notify, targetCount = null, cycleType = null, cycleReminderDaysBefore = null,
                createdAt = createdAt.toEpochMilli(), position = position,
            )
        }
        is QuotaWird -> {
            val rem = encodeReminder(cycleEndReminder?.at)
            StandingCommitmentEntity(
                id = id, variant = "QUOTA", name = name,
                scheduleType = null, scheduleValue = null,
                requirementType = null, requirementMinutes = null,
                reminderType = rem.first, reminderValue = rem.second, reminderOffsetMinutes = rem.third,
                notify = false, targetCount = targetCount, cycleType = cycle.name,
                cycleReminderDaysBefore = cycleEndReminder?.daysBeforeEnd,
                createdAt = createdAt.toEpochMilli(), position = position,
            )
        }
    }

    fun StandingCommitmentEntity.toDomain(): Wird = when (variant) {
        "QUOTA" -> {
            val daysBefore = cycleReminderDaysBefore
            val at = decodeReminder(reminderType, reminderValue, reminderOffsetMinutes)
            val cycleReminder = if (daysBefore != null && at != null) CycleEndReminder(daysBefore, at) else null
            QuotaWird(
                id = id, name = name,
                targetCount = targetCount ?: 1,
                cycle = WirdCycle.valueOf(cycleType ?: WirdCycle.MONTH_GREGORIAN.name),
                cycleEndReminder = cycleReminder,
                createdAt = Instant.ofEpochMilli(createdAt),
                position = position,
            )
        }
        else -> {
            val sched = when (scheduleType) {
                "WEEK_DAYS" -> WirdSchedule.WeekDays(
                    scheduleValue.orEmpty().split(',').filter { it.isNotBlank() }
                        .map(DayOfWeek::valueOf).toSet(),
                )
                "HIJRI_DAYS" -> WirdSchedule.HijriDays(
                    scheduleValue.orEmpty().split(',').filter { it.isNotBlank() }
                        .map { it.trim().toInt() }.toSet(),
                )
                else -> WirdSchedule.Daily
            }
            val req = when (requirementType) {
                "TIMED" -> WirdRequirement.Timed(requirementMinutes ?: 15)
                else -> WirdRequirement.CheckedOnly
            }
            AnchoredWird(
                id = id, name = name, schedule = sched, requirement = req,
                reminder = decodeReminder(reminderType, reminderValue, reminderOffsetMinutes),
                notify = notify, createdAt = Instant.ofEpochMilli(createdAt), position = position,
            )
        }
    }

    private fun encodeReminder(reminder: WirdReminder?): Triple<String?, String?, Int?> = when (reminder) {
        null -> Triple(null, null, null)
        is WirdReminder.AtClock -> Triple("AT_CLOCK", reminder.time.toString(), null)
        is WirdReminder.AfterPrayer -> Triple("AFTER_PRAYER", reminder.prayerId.name, reminder.offsetMinutes)
        is WirdReminder.PreviousEvening ->
            Triple("PREVIOUS_EVENING", reminder.prayerId.name, reminder.offsetMinutes)
    }

    private fun decodeReminder(type: String?, value: String?, offset: Int?): WirdReminder? = when (type) {
        "AT_CLOCK" -> value?.let { WirdReminder.AtClock(LocalTime.parse(it)) }
        "AFTER_PRAYER" -> value?.let { WirdReminder.AfterPrayer(PrayerId.valueOf(it), offset ?: 0) }
        "PREVIOUS_EVENING" -> value?.let { WirdReminder.PreviousEvening(PrayerId.valueOf(it), offset ?: 0) }
        else -> null
    }

    fun WirdPause.toEntity() = WirdPauseEntity(
        id = id, commitmentId = commitmentId,
        fromDate = fromDate.toString(), toDate = toDate?.toString(),
    )

    fun WirdPauseEntity.toDomain() = WirdPause(
        id = id, commitmentId = commitmentId,
        fromDate = LocalDate.parse(fromDate), toDate = toDate?.let(LocalDate::parse),
    )

    fun WirdAct.toEntity() = WirdActEntity(
        id = id, date = date.toString(), at = at.toEpochMilli(),
        kind = kind.name, focusSeconds = focusSeconds, sessionId = sessionId, note = note,
    )

    fun WirdActEntity.toDomain() = WirdAct(
        id = id, date = LocalDate.parse(date), at = Instant.ofEpochMilli(at),
        kind = WirdActKind.valueOf(kind), focusSeconds = focusSeconds, sessionId = sessionId, note = note,
    )

    fun WirdCredit.toEntity() = WirdCreditEntity(
        actId = actId, commitmentId = commitmentId, intendedAt = intendedAt.toEpochMilli(),
    )

    fun WirdCreditEntity.toDomain() = WirdCredit(
        actId = actId, commitmentId = commitmentId, intendedAt = Instant.ofEpochMilli(intendedAt),
    )
}
