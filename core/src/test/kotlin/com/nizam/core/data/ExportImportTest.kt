package com.nizam.core.data

import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ExportImportTest {

    private val zone = ZoneId.of("Africa/Algiers")
    private val date = LocalDate.of(2026, 12, 16)
    private val now = Instant.parse("2026-12-16T15:00:00Z")

    private val block = DayBlock("b1", date, BlockKind.DEEP_WORK, "عمل عميق", 340, 440, Energy.HIGH)
    private val task1 = Task(
        id = "t1", title = "كتابة الفصل الثالث", energy = Energy.HIGH, estimateMinutes = 50,
        blockId = "b1", tags = listOf("كتاب", "عمل"), createdAt = now, updatedAt = now,
        actualFocusSeconds = 62 * 60,
    )
    private val task2 = Task(
        id = "t2", title = "الرد على البريد", energy = Energy.LOW, estimateMinutes = 25,
        blockId = null, createdAt = now, updatedAt = now,
    )
    private val checklist = Checklist("c1", "خطوات الفصل", taskId = "t1", createdAt = now)
    private val items = listOf(
        ChecklistItem("i1", "c1", "المخطط", isDone = true, doneAt = now, position = 0),
        ChecklistItem("i2", "c1", "المسودة الأولى", isDone = false, position = 1),
    )
    private val standalone = Checklist("c2", "مراجعة المساء", createdAt = now)
    private val standaloneItems = listOf(ChecklistItem("i3", "c2", "قراءة 20 دقيقة", position = 0))

    private val bundle = ExportBundle(
        date = date, zone = zone, blocks = listOf(block),
        tasks = listOf(task1, task2),
        checklists = listOf(checklist, standalone),
        items = items + standaloneItems,
        generatedAt = now,
    )

    @Test
    fun `markdown export contains schema, blocks, tasks and checklist state`() {
        val md = MarkdownExport.day(bundle)
        assertTrue(md.contains("nizam_schema: 1"))
        assertTrue(md.contains("date: 2026-12-16"))
        assertTrue(md.contains("## 05:40–07:20"))
        assertTrue(md.contains("- [ ] كتابة الفصل الثالث @HIGH ~50m"))
        assertTrue(md.contains("^nizam-t1"))
        assertTrue(md.contains("    - [x] المخطط"))
        assertTrue(md.contains("### مراجعة المساء"))
        assertTrue(md.contains("> est 50m · actual 62m · Δ+12m"))
    }

    @Test
    fun `markdown round trip preserves title, energy, estimate, tags, ids and checklist state`() {
        val md = MarkdownExport.day(bundle)
        val result = MarkdownImport.parse(md)
        assertEquals(2, result.tasks.size)

        val t1 = result.tasks.single { it.externalRef == "t1" }
        assertEquals("كتابة الفصل الثالث", t1.title)
        assertEquals(Energy.HIGH, t1.energy)
        assertEquals(50, t1.estimateMinutes)
        assertEquals(listOf("كتاب", "عمل"), t1.tags)
        assertEquals(2, t1.items.size)
        assertEquals(true, t1.items[0].done)
        assertEquals(false, t1.items[1].done)
        assertEquals("المسودة الأولى", t1.items[1].text)

        val t2 = result.tasks.single { it.externalRef == "t2" }
        assertEquals("الرد على البريد", t2.title)
        assertEquals(Energy.LOW, t2.energy)
        assertEquals(25, t2.estimateMinutes)
    }

    @Test
    fun `standalone checklists survive the round trip`() {
        val md = MarkdownExport.day(bundle)
        val result = MarkdownImport.parse(md)
        val cl = result.checklists.single { it.title == "مراجعة المساء" }
        assertEquals(1, cl.items.size)
        assertEquals("قراءة 20 دقيقة", cl.items[0].text)
    }

    @Test
    fun `imported tasks keep their ids so re-import is idempotent`() {
        val md = MarkdownExport.day(bundle)
        val tasksA = MarkdownImport.parse(md).toTasks(now, TaskSource.MARKDOWN_IMPORT)
        val tasksB = MarkdownImport.parse(md).toTasks(now, TaskSource.MARKDOWN_IMPORT)
        assertEquals(tasksA.map { it.id }, tasksB.map { it.id })
        assertTrue(tasksA.any { it.id == "t1" })
    }

    @Test
    fun `tasks imported without an energy tag are marked for review instead of guessed`() {
        val result = MarkdownImport.parse("- [ ] مهمة بلا وسم")
        val task = result.toTasks(now, TaskSource.SHARE_INTENT).single()
        assertEquals(Energy.MEDIUM, task.energy)
        assertTrue(task.energyReviewPending)
    }

    @Test
    fun `energy tag syntax variants are accepted`() {
        val result = MarkdownImport.parse(
            """
            - [ ] مهمة أ @high ~30m #عمل
            - [x] مهمة ب @LOW
            - [ ] مهمة ج ~45 دقيقة
            """.trimIndent(),
        )
        assertEquals(3, result.tasks.size)
        assertEquals(Energy.HIGH, result.tasks[0].energy)
        assertEquals(30, result.tasks[0].estimateMinutes)
        assertTrue(result.tasks[1].done)
        assertEquals(Energy.LOW, result.tasks[1].energy)
        assertEquals(45, result.tasks[2].estimateMinutes)
        assertNull(result.tasks[2].energy)
    }

    @Test
    fun `csv export and import round trip`() {
        val csv = TaskCsv.export(listOf(task1, task2), items, listOf(checklist))
        val lines = csv.trim().split("\r\n")
        assertEquals(TaskCsv.HEADER.size, CsvCodec.parse(lines.first()).first().size)
        val result = TaskCsv.import(csv)
        assertEquals(2, result.tasks.size)
        assertEquals("كتابة الفصل الثالث", result.tasks[0].title)
        assertEquals(Energy.HIGH, result.tasks[0].energy)
        assertEquals(50, result.tasks[0].estimateMinutes)
        assertEquals(listOf("كتاب", "عمل"), result.tasks[0].tags)
    }

    @Test
    fun `csv codec survives commas, quotes and newlines inside a field`() {
        val tricky = Task(
            id = "t9", title = "عنوان, يحتوي \"علامات\" وسطر\nجديد",
            energy = Energy.MEDIUM, notes = "ملاحظة, مع فاصلة",
            createdAt = now, updatedAt = now,
        )
        val csv = TaskCsv.export(listOf(tricky), emptyList(), emptyList())
        val parsed = TaskCsv.import(csv)
        assertEquals(tricky.title, parsed.tasks.single().title)
        assertEquals("ملاحظة, مع فاصلة", parsed.tasks.single().notes)
    }

    @Test
    fun `share intent text becomes one task per line without interpretation`() {
        val shared = "شراء دواء للوالدة\n—\nمراجعة عقد الإيجار -"
        val result = ShareTextParser.parse(shared)
        assertEquals(2, result.tasks.size)
        assertEquals("شراء دواء للوالدة", result.tasks[0].title)
        assertEquals("مراجعة عقد الإيجار", result.tasks[1].title)
    }

    @Test
    fun `estimation error is computed from recorded sessions`() {
        assertEquals(12L, task1.estimateErrorMinutes)
        assertNull(task2.estimateErrorMinutes)
    }

    @Test
    fun `checklist toggle never auto-completes a task`() {
        val item = ChecklistItem("i9", "c1", "خطوة")
        val done = item.toggle(now)
        assertTrue(done.isDone)
        assertNotNull(done.doneAt)
        assertEquals(false, done.toggle(now).isDone)
        // The task status is a separate, explicit decision.
        assertEquals(TaskStatus.OPEN, task1.status)
    }
}
