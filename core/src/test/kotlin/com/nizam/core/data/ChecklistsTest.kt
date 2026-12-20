package com.nizam.core.data

import com.nizam.core.energy.Energy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

class ChecklistsTest {

    private val t0: Instant = Instant.parse("2026-12-20T08:00:00Z")
    private val d0: LocalDate = LocalDate.of(2026, 12, 20)

    @Test
    fun `newChecklist trims title and rejects blank`() {
        val list = Checklists.newChecklist("  خطوات البحث  ", taskId = "t1", date = null, now = t0)
        assertEquals("خطوات البحث", list.title)
        assertEquals("t1", list.taskId)
        assertThrows(IllegalArgumentException::class.java) {
            Checklists.newChecklist("   ", taskId = "t1", date = null, now = t0)
        }
    }

    @Test
    fun `newItem assigns incrementing position and rejects blank`() {
        val first = Checklists.newItem("c1", "أول خطوة", emptyList())
        val second = Checklists.newItem("c1", "ثاني خطوة", listOf(first))
        assertEquals(0, first.position)
        assertEquals(1, second.position)
        assertThrows(IllegalArgumentException::class.java) {
            Checklists.newItem("c1", "  ", listOf(first))
        }
    }

    @Test
    fun `renameChecklist and renameItem trim values`() {
        val list = Checklists.newChecklist("قديم", date = d0, now = t0)
        val item = Checklists.newItem(list.id, "عنصر قديم", emptyList())
        assertEquals("جديد", Checklists.renameChecklist(list, "  جديد ").title)
        assertEquals("عنصر جديد", Checklists.renameItem(item, " عنصر جديد  ").text)
    }

    @Test
    fun `reindex compacts sparse positions`() {
        val a = ChecklistItem(id = "a", checklistId = "c1", text = "أ", position = 5)
        val b = ChecklistItem(id = "b", checklistId = "c1", text = "ب", position = 2)
        val c = ChecklistItem(id = "c", checklistId = "c1", text = "ج", position = 9)
        val reindexed = Checklists.reindex(listOf(a, b, c))
        assertEquals(listOf("b", "a", "c"), reindexed.map { it.id })
        assertEquals(listOf(0, 1, 2), reindexed.map { it.position })
    }

    @Test
    fun `checking every item never completes the parent task`() {
        val task = Task(id = "t1", title = "مهمة", energy = Energy.HIGH, status = TaskStatus.OPEN)
        val list = Checklists.newChecklist("تحقق", taskId = task.id, now = t0)
        val i1 = Checklists.newItem(list.id, "خطوة 1", emptyList()).toggle(t0)
        val i2 = Checklists.newItem(list.id, "خطوة 2", listOf(i1)).toggle(t0)
        val view = ChecklistView(list, listOf(i1, i2))

        assertTrue(view.allItemsChecked)
        assertEquals(2, view.doneCount)
        assertEquals(TaskStatus.OPEN, task.status)
        assertFalse(task.isDone)
    }

    @Test
    fun `empty checklist view is not marked allItemsChecked`() {
        val list = Checklists.newChecklist("فارغة", date = d0, now = t0)
        val view = ChecklistView(list, emptyList())
        assertFalse(view.allItemsChecked)
        assertEquals(0, view.doneCount)
        assertEquals(0, view.totalCount)
    }

    @Test
    fun `toggle back to undone clears doneAt`() {
        val item = Checklists.newItem("c1", "خطوة", emptyList())
        val done = item.toggle(t0)
        assertTrue(done.isDone)
        assertEquals(t0, done.doneAt)
        val undone = done.toggle(t0.plusSeconds(30))
        assertFalse(undone.isDone)
        assertNull(undone.doneAt)
    }

    @Test
    fun `estimate accuracy returns null when no task has both estimate and actual`() {
        val tasks = listOf(
            Task(title = "بلا فعلي", estimateMinutes = 30, actualFocusSeconds = 0L),
            Task(title = "بلا تقدير", estimateMinutes = null, actualFocusSeconds = 1200L),
            Task(title = "مؤرشفة", estimateMinutes = 30, actualFocusSeconds = 1800L, status = TaskStatus.DROPPED),
        )
        assertNull(Checklists.summarizeEstimateAccuracy(tasks))
    }

    @Test
    fun `estimate accuracy computes odd median and counts`() {
        val tasks = listOf(
            Task(title = "أسرع", estimateMinutes = 30, actualFocusSeconds = 20 * 60L),   // -10
            Task(title = "دقيق", estimateMinutes = 25, actualFocusSeconds = 25 * 60L),   // 0
            Task(title = "أطول", estimateMinutes = 30, actualFocusSeconds = 45 * 60L),   // +15
        )
        val s = Checklists.summarizeEstimateAccuracy(tasks)
        assertNotNull(s)
        assertEquals(3, s!!.measuredTaskCount)
        assertEquals(85L, s.totalEstimatedMinutes)
        assertEquals(90L, s.totalActualMinutes)
        assertEquals(5L, s.totalDeltaMinutes)
        assertEquals(0.0, s.medianDeltaMinutes)
        assertEquals(1, s.overCount)
        assertEquals(1, s.underCount)
        assertEquals(1, s.exactCount)
    }

    @Test
    fun `estimate accuracy computes even median correctly`() {
        val tasks = listOf(
            Task(title = "أ", estimateMinutes = 20, actualFocusSeconds = 30 * 60L), // +10
            Task(title = "ب", estimateMinutes = 40, actualFocusSeconds = 60 * 60L), // +20
        )
        val s = Checklists.summarizeEstimateAccuracy(tasks)!!
        assertEquals(15.0, s.medianDeltaMinutes)
        assertEquals(2, s.overCount)
        assertEquals(0, s.underCount)
        assertEquals(0, s.exactCount)
    }

    @Test
    fun `estimate accuracy ignores dropped tasks`() {
        val tasks = listOf(
            Task(title = "نشطة", estimateMinutes = 30, actualFocusSeconds = 35 * 60L),
            Task(title = "مؤرشفة", estimateMinutes = 10, actualFocusSeconds = 90 * 60L, status = TaskStatus.DROPPED),
        )
        val s = Checklists.summarizeEstimateAccuracy(tasks)!!
        assertEquals(1, s.measuredTaskCount)
        assertEquals(5L, s.totalDeltaMinutes)
    }

    @Test
    fun `estimate accuracy floors partial focus seconds to minutes`() {
        val tasks = listOf(
            Task(title = "دقيقة أقل", estimateMinutes = 1, actualFocusSeconds = 45L), // actual 0 min -> -1
        )
        val s = Checklists.summarizeEstimateAccuracy(tasks)!!
        assertEquals(0L, s.totalActualMinutes)
        assertEquals(-1L, s.totalDeltaMinutes)
        assertEquals(1, s.underCount)
    }
}
