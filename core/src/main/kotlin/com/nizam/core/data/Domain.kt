package com.nizam.core.data

import com.nizam.core.energy.Energy
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * MODULE 4 — DOMAIN MODEL (storage-agnostic).
 *
 * These are plain Kotlin data classes. The Room entities in the `:app` module mirror
 * them one-to-one and map explicitly, so storage can change (Room -> SQLDelight ->
 * files) and integrations can be added without touching the other three modules.
 *
 * Future-proofing for Obsidian/Notion is built in from day one:
 *  - [externalRef]  : foreign key inside the other system (stable, nullable)
 *  - [source]       : where the row came from, so imports can be de-duplicated
 *  - [updatedAt]    : last-writer-wins merge basis for a future two-way sync
 *  - schema version : see data/Export
 */
object Ids {
    fun new(): String = UUID.randomUUID().toString()
}

enum class TaskStatus(val ar: String, val en: String) {
    OPEN("مفتوحة", "Open"),
    IN_PROGRESS("قيد التنفيذ", "In progress"),
    DONE("منجزة", "Done"),
    DROPPED("مؤرشفة / قرار ترك", "Archived"),
}

enum class TaskSource { MANUAL, SHARE_INTENT, MARKDOWN_IMPORT, CSV_IMPORT, EXTERNAL }

data class Task(
    val id: String = Ids.new(),
    val title: String,
    val notes: String = "",
    /** Always set explicitly; imports start as MEDIUM + energyReviewPending = true. */
    val energy: Energy = Energy.MEDIUM,
    val energyReviewPending: Boolean = false,
    val estimateMinutes: Int? = null,
    val status: TaskStatus = TaskStatus.OPEN,
    /** null = inbox (not yet placed in a block). Placement is always manual. */
    val blockId: String? = null,
    val projectId: String? = null,
    val tags: List<String> = emptyList(),
    val positionInBlock: Int = 0,
    val createdAt: Instant = Instant.EPOCH,
    val updatedAt: Instant = Instant.EPOCH,
    val completedAt: Instant? = null,
    val source: TaskSource = TaskSource.MANUAL,
    val externalRef: String? = null,
    /** Fed by [SessionRecord] so estimates calibrate themselves over time. */
    val actualFocusSeconds: Long = 0,
) {
    init {
        require(title.isNotBlank()) { "task title required" }
        require(estimateMinutes == null || estimateMinutes > 0)
    }

    val isDone: Boolean get() = status == TaskStatus.DONE

    /** Estimation error in minutes (actual - estimate), null until both exist. */
    val estimateErrorMinutes: Long?
        get() {
            val est = estimateMinutes ?: return null
            if (actualFocusSeconds == 0L) return null
            return actualFocusSeconds / 60 - est
        }

    fun complete(at: Instant): Task = copy(
        status = TaskStatus.DONE,
        completedAt = at,
        updatedAt = at,
    )

    fun moveTo(blockId: String?, position: Int, at: Instant): Task =
        copy(blockId = blockId, positionInBlock = position, updatedAt = at)
}

data class Checklist(
    val id: String = Ids.new(),
    val title: String,
    /** Attached to a task, or standalone (taskId = null) for a block/day checklist. */
    val taskId: String? = null,
    val date: LocalDate? = null,
    val createdAt: Instant = Instant.EPOCH,
)

data class ChecklistItem(
    val id: String = Ids.new(),
    val checklistId: String,
    val text: String,
    val isDone: Boolean = false,
    val doneAt: Instant? = null,
    val position: Int = 0,
) {
    init { require(text.isNotBlank()) }

    /** Where the dopamine loop lives: the UI listens for false -> true only. */
    fun toggle(at: Instant): ChecklistItem =
        if (isDone) copy(isDone = false, doneAt = null) else copy(isDone = true, doneAt = at)
}

data class SessionRecord(
    val id: String = Ids.new(),
    /** Null for an ad-hoc focus session that was not linked to a task. */
    val taskId: String?,
    val blockId: String?,
    val startedAt: Instant,
    val endedAt: Instant,
    val focusSeconds: Long,
    val breaksDue: Int = 0,
    val breaksTaken: Int = 0,
    /** Non-null only when the user forced an early exit; used for honest self-review. */
    val overrideReason: String? = null,
    /**
     * What the user wrote they were doing in focus mode. Stored so the session
     * keeps its meaning even when no task was linked. Null for block sessions.
     */
    val label: String? = null,
) {
    val wallSeconds: Long get() = java.time.Duration.between(startedAt, endedAt).seconds
}

/** Any deliberate bypass (early exit from a block, escaping charging mode). Auditable, not punished. */
data class OverrideEvent(
    val id: String = Ids.new(),
    val kind: OverrideKind,
    val at: Instant,
    val note: String = "",
)

enum class OverrideKind(val ar: String, val en: String) {
    CHARGING_ESCAPE("خروج من وضع الشحن", "Charging exit"),
    BLOCK_ENDED_EARLY("إنهاء كتلة مبكراً", "Block ended early"),
    BREAK_SKIPPED_BY_KILL("انقطاع أثناء راحة", "Break interrupted"),
    ADHAN_MISSED("أذان فائت", "Adhan missed"),
}
