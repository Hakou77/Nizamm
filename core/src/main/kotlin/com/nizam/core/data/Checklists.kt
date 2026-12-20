package com.nizam.core.data

import java.time.Instant
import java.time.LocalDate

/**
 * Read-only projection of a checklist and its ordered items.
 * Checking every item never changes a Task's status.
 */
data class ChecklistView(
    val checklist: Checklist,
    val items: List<ChecklistItem>,
) {
    val doneCount: Int get() = items.count { it.isDone }
    val totalCount: Int get() = items.size
    val allItemsChecked: Boolean get() = items.isNotEmpty() && doneCount == totalCount
}

/**
 * Honest mirror of estimate vs actual focus across tasks that have BOTH values.
 * Never invents missing estimates or evaluates the user.
 */
data class EstimateAccuracySummary(
    val measuredTaskCount: Int,
    val totalEstimatedMinutes: Long,
    val totalActualMinutes: Long,
    val totalDeltaMinutes: Long,
    val medianDeltaMinutes: Double,
    val overCount: Int,
    val underCount: Int,
    val exactCount: Int,
)

object Checklists {

    fun newChecklist(
        title: String,
        taskId: String? = null,
        date: LocalDate? = null,
        now: Instant,
        id: String = Ids.new(),
    ): Checklist {
        val clean = title.trim()
        require(clean.isNotEmpty()) { "checklist title required" }
        return Checklist(
            id = id,
            title = clean,
            taskId = taskId,
            date = date,
            createdAt = now,
        )
    }

    fun newItem(
        checklistId: String,
        text: String,
        existingItems: List<ChecklistItem>,
        id: String = Ids.new(),
    ): ChecklistItem {
        val clean = text.trim()
        require(checklistId.isNotBlank()) { "checklist id required" }
        require(clean.isNotEmpty()) { "checklist item text required" }
        val nextPos = (existingItems.maxOfOrNull { it.position } ?: -1) + 1
        return ChecklistItem(
            id = id,
            checklistId = checklistId,
            text = clean,
            isDone = false,
            doneAt = null,
            position = nextPos,
        )
    }

    fun renameChecklist(checklist: Checklist, newTitle: String): Checklist {
        val clean = newTitle.trim()
        require(clean.isNotEmpty()) { "checklist title required" }
        return checklist.copy(title = clean)
    }

    fun renameItem(item: ChecklistItem, newText: String): ChecklistItem {
        val clean = newText.trim()
        require(clean.isNotEmpty()) { "checklist item text required" }
        return item.copy(text = clean)
    }

    fun reindex(items: List<ChecklistItem>): List<ChecklistItem> =
        items.sortedBy { it.position }.mapIndexed { index, item -> item.copy(position = index) }

    /**
     * Returns null when no active task has both an estimate and recorded focus time.
     * Delta is `actualMinutes - estimatedMinutes` (positive = took longer than estimated).
     */
    fun summarizeEstimateAccuracy(tasks: List<Task>): EstimateAccuracySummary? {
        val eligible = tasks.filter { task ->
            task.status != TaskStatus.DROPPED &&
                task.estimateMinutes != null &&
                task.actualFocusSeconds > 0L
        }
        if (eligible.isEmpty()) return null

        val deltas = eligible.map { task ->
            val actualMin = task.actualFocusSeconds / 60L
            actualMin - task.estimateMinutes!!.toLong()
        }.sorted()

        val median = if (deltas.size % 2 == 1) {
            deltas[deltas.size / 2].toDouble()
        } else {
            val mid = deltas.size / 2
            (deltas[mid - 1] + deltas[mid]) / 2.0
        }

        val totalEst = eligible.sumOf { it.estimateMinutes!!.toLong() }
        val totalAct = eligible.sumOf { it.actualFocusSeconds / 60L }

        return EstimateAccuracySummary(
            measuredTaskCount = eligible.size,
            totalEstimatedMinutes = totalEst,
            totalActualMinutes = totalAct,
            totalDeltaMinutes = totalAct - totalEst,
            medianDeltaMinutes = median,
            overCount = deltas.count { it > 0L },
            underCount = deltas.count { it < 0L },
            exactCount = deltas.count { it == 0L },
        )
    }
}
