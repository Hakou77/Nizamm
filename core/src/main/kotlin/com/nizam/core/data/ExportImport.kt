package com.nizam.core.data

import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * MODULE 4 (part) — OPEN IMPORT / EXPORT.
 *
 * Design goals:
 *  - human-readable first (the user will paste this into Obsidian later);
 *  - loss-free round trip for the fields that matter (title, energy, estimate, tags,
 *    checklist state, ids);
 *  - stable ids embedded as `^nizam-<id>` so re-import is idempotent instead of
 *    creating duplicates;
 *  - a `nizam_schema` number in the front-matter so a future format change is
 *    detectable by the importing side.
 *
 * No Obsidian/Notion API is used or required. The file is just text.
 */

data class ExportBundle(
    val date: LocalDate,
    val zone: ZoneId,
    val blocks: List<DayBlock>,
    val tasks: List<Task>,
    val checklists: List<Checklist> = emptyList(),
    val items: List<ChecklistItem> = emptyList(),
    val sessions: List<SessionRecord> = emptyList(),
    val generatedAt: Instant = Instant.EPOCH,
)

object MarkdownExport {
    const val SCHEMA = 1
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mmXXX")

    fun day(bundle: ExportBundle): String = buildString {
        val offline = bundle.generatedAt.atZone(bundle.zone)
        appendLine("---")
        appendLine("nizam_schema: $SCHEMA")
        appendLine("kind: day")
        appendLine("date: ${bundle.date}")
        appendLine("timezone: ${bundle.zone.id}")
        appendLine("generated_at: ${stamp.format(offline)}")
        appendLine("---")
        appendLine()
        appendLine("# نِظام · ${bundle.date}")
        appendLine()

        val byBlock = bundle.tasks.groupBy { it.blockId }
        bundle.blocks.sortedBy { it.startMinuteOfDay }.forEach { block ->
            appendLine(blockHeader(block))
            val tasks = byBlock[block.id].orEmpty().sortedBy { it.positionInBlock }
            if (tasks.isEmpty()) appendLine("_لا شيء بعد_") else tasks.forEach { task ->
                appendTask(this, task, bundle)
            }
            appendLine()
        }

        val inbox = byBlock[null].orEmpty().sortedBy { it.createdAt }
        appendLine("## 📥 مهام غير مجدولة / Inbox")
        if (inbox.isEmpty()) appendLine("_فارغة_") else inbox.forEach { appendTask(this, it, bundle) }
        appendLine()

        val standalone = bundle.checklists.filter { it.taskId == null }
        if (standalone.isNotEmpty()) {
            appendLine("## ✅ قوائم مستقلة / Standalone checklists")
            standalone.forEach { cl ->
                appendLine("### ${cl.title}")
                bundle.items.filter { it.checklistId == cl.id }
                    .sortedBy { it.position }
                    .forEach { item ->
                        appendLine("- [${if (item.isDone) "x" else " "}] ${item.text}")
                    }
                appendLine()
            }
        }
    }

    private fun blockHeader(block: DayBlock): String {
        val kindAr = block.kind.ar
        val energy = block.energy?.let { " · ${it.name}" } ?: ""
        val title = block.title.ifBlank { kindAr }
        return "## ${clock(block.startMinuteOfDay)}–${clock(block.endMinuteOfDay)} · $title$energy"
    }

    private fun appendTask(sb: StringBuilder, task: Task, bundle: ExportBundle) {
        val box = if (task.isDone) "x" else " "
        val energy = if (task.energyReviewPending) "@?REVIEW" else "@${task.energy.name}"
        val estimate = task.estimateMinutes?.let { " ~${it}m" } ?: ""
        val tags = task.tags.joinToString("") { " #$it" }
        val ref = task.externalRef?.let { " ^nizam-$it" } ?: " ^nizam-${task.id}"
        sb.appendLine("- [$box] ${task.title} $energy$estimate$tags$ref")
        task.estimateErrorMinutes?.let { err ->
            val sign = if (err >= 0) "+" else ""
            sb.appendLine("  > est ${task.estimateMinutes}m · actual ${task.actualFocusSeconds / 60}m · Δ${sign}${err}m")
        }
        bundle.checklists.filter { it.taskId == task.id }.forEach { cl ->
            bundle.items.filter { it.checklistId == cl.id }.sortedBy { it.position }.forEach { item ->
                sb.appendLine("    - [${if (item.isDone) "x" else " "}] ${item.text}")
            }
        }
    }

    private fun clock(minuteOfDay: Int): String =
        "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)
}

// ---------------------------------------------------------------------- CSV

object CsvCodec {
    fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else value

    fun row(cells: List<String>): String = cells.joinToString(",") { escape(it) }

    /** RFC4180-ish parser: handles quotes, doubled quotes, CRLF and embedded newlines. */
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var field = StringBuilder()
        var row = mutableListOf<String>()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                    field.append('"'); i++
                }
                c == '"' -> inQuotes = !inQuotes
                !inQuotes && c == ',' -> {
                    row.add(field.toString()); field = StringBuilder()
                }
                !inQuotes && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row.add(field.toString()); field = StringBuilder()
                    if (row.any { it.isNotEmpty() }) rows.add(row)
                    row = mutableListOf()
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotEmpty() }) rows.add(row)
        }
        return rows
    }
}

object TaskCsv {
    val HEADER = listOf(
        "id", "title", "energy", "estimate_minutes", "status",
        "block_id", "project_id", "tags", "notes", "created_at", "completed_at",
        "checklist_done", "checklist_total", "external_ref", "source",
    )

    fun export(tasks: List<Task>, items: List<ChecklistItem>, checklists: List<Checklist>): String {
        val sb = StringBuilder(CsvCodec.row(HEADER)).append("\r\n")
        tasks.forEach { t ->
            val clIds = checklists.filter { it.taskId == t.id }.map { it.id }.toSet()
            val clItems = items.filter { it.checklistId in clIds }
            sb.append(
                CsvCodec.row(
                    listOf(
                        t.id, t.title, t.energy.name, t.estimateMinutes?.toString() ?: "",
                        t.status.name, t.blockId ?: "", t.projectId ?: "",
                        t.tags.joinToString(";"), t.notes,
                        t.createdAt.toString(), t.completedAt?.toString() ?: "",
                        clItems.count { it.isDone }.toString(), clItems.size.toString(),
                        t.externalRef ?: "", t.source.name,
                    ),
                ),
            ).append("\r\n")
        }
        return sb.toString()
    }

    fun import(text: String): ImportResult {
        val rows = CsvCodec.parse(text)
        if (rows.isEmpty()) return ImportResult(emptyList(), emptyList(), listOf("empty csv"))
        val header = rows.first().map { it.trim().lowercase() }
        val idx = header.withIndex().associate { it.value to it.index }
        fun cell(r: List<String>, name: String): String = idx[name]?.let { r.getOrNull(it)?.trim() } ?: ""
        val warnings = mutableListOf<String>()
        val tasks = rows.drop(1).mapNotNull { r ->
            val title = cell(r, "title")
            if (title.isBlank()) { warnings += "row without title skipped"; return@mapNotNull null }
            ImportedTask(
                title = title,
                energy = cell(r, "energy").takeIf { it.isNotBlank() }
                    ?.let { runCatching { Energy.valueOf(it.uppercase()) }.getOrNull() },
                estimateMinutes = cell(r, "estimate_minutes").toIntOrNull(),
                tags = cell(r, "tags").split(';').map { it.trim() }.filter { it.isNotEmpty() },
                done = cell(r, "status").equals("DONE", true),
                externalRef = cell(r, "id").ifBlank { null } ?: cell(r, "external_ref").ifBlank { null },
                notes = cell(r, "notes"),
            )
        }
        return ImportResult(tasks, emptyList(), warnings)
    }
}

// -------------------------------------------------------------- Markdown / share

data class ImportedItem(val text: String, val done: Boolean)

data class ImportedTask(
    val title: String,
    val energy: Energy? = null,
    val estimateMinutes: Int? = null,
    val tags: List<String> = emptyList(),
    val done: Boolean = false,
    val externalRef: String? = null,
    val items: List<ImportedItem> = emptyList(),
    val notes: String = "",
)

data class ImportedChecklist(val title: String, val items: List<ImportedItem>)

data class ImportResult(
    val tasks: List<ImportedTask>,
    val checklists: List<ImportedChecklist>,
    val warnings: List<String>,
) {
    /**
     * Maps to domain [Task]s. Energy is never invented silently: a task imported
     * without a tag becomes MEDIUM with `energyReviewPending = true`, and the UI
     * shows it as "يحتاج مراجعة الطاقة".
     */
    fun toTasks(now: Instant, source: TaskSource, blockId: String? = null): List<Task> =
        tasks.mapIndexed { index, imported ->
            Task(
                id = imported.externalRef ?: Ids.new(),
                title = imported.title,
                notes = imported.notes,
                energy = imported.energy ?: Energy.MEDIUM,
                energyReviewPending = imported.energy == null,
                estimateMinutes = imported.estimateMinutes,
                status = if (imported.done) TaskStatus.DONE else TaskStatus.OPEN,
                blockId = blockId,
                tags = imported.tags,
                positionInBlock = index,
                createdAt = now,
                updatedAt = now,
                completedAt = if (imported.done) now else null,
                source = source,
            )
        }
}

object MarkdownImport {
    private val checkboxLine = Regex("""^(\s*)[-*+•]\s+\[( |x|X)]\s*(.*)$""")
    private val bulletLine = Regex("""^(\s*)[-*+•]\s+(?!\[)(.*)$""")

    // NOTE: no \b after Arabic alternatives — \w is ASCII-only in java.util.regex, so
    // "\b" would never match after "دقيقة". Use a negative letter lookahead instead.
    private val energyTag = Regex("""@(HIGH|MEDIUM|LOW|REVIEW|\?REVIEW)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val estimateTag =
        Regex("""~(\d{1,4})\s*(?:دقيقة|دقائق|min|m|د)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val tagToken = Regex("""(?:^|\s)#([\p{L}\p{N}_-]+)""")
    private val idToken = Regex("""\^nizam-([A-Za-z0-9-]+)\s*$""")

    /** Parses the inline metadata Nizam itself writes: `title @HIGH ~50m #tag ^nizam-id`. */
    internal fun parseTaskContent(raw: String, done: Boolean): ImportedTask {
        var content = raw.trim()
        val ref = idToken.find(content)?.groupValues?.get(1)
        content = content.replace(idToken, "").trim()

        val energy = energyTag.find(content)?.groupValues?.get(1)?.let {
            runCatching { Energy.valueOf(it.uppercase()) }.getOrNull()
        }
        val estimate = estimateTag.find(content)?.groupValues?.get(1)?.toIntOrNull()
        val tags = tagToken.findAll(content).map { it.groupValues[1] }.toList()

        content = content
            .replace(energyTag, "")
            .replace(estimateTag, "")
            .replace(tagToken, "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

        return ImportedTask(
            title = content,
            energy = energy,
            estimateMinutes = estimate,
            tags = tags,
            done = done,
            externalRef = ref,
        )
    }

    fun parse(text: String, allowPlainBullets: Boolean = true): ImportResult {
        val tasks = mutableListOf<ImportedTask>()
        val checklists = mutableListOf<ImportedChecklist>()
        val warnings = mutableListOf<String>()
        var currentTaskIndex = -1
        var currentChecklistIndex = -1
        var inFrontMatter = false
        var seenFrontMatter = false

        text.lineSequence().forEachIndexed { index, rawLine ->
            val line = rawLine.trimEnd()
            if (line == "---") {
                if (!seenFrontMatter) {
                    inFrontMatter = true
                    seenFrontMatter = true
                } else if (inFrontMatter) {
                    inFrontMatter = false
                }
                return@forEachIndexed
            }
            if (inFrontMatter) return@forEachIndexed
            if (line.isBlank()) return@forEachIndexed
            if (line.trimStart().startsWith(">")) return@forEachIndexed // session metadata

            if (line.startsWith("#")) {
                // "## block / inbox" closes standalone-checklist mode, "### title" opens it.
                currentChecklistIndex = if (line.startsWith("###")) {
                    checklists.add(ImportedChecklist(line.removePrefix("###").trim(), emptyList()))
                    checklists.lastIndex
                } else {
                    -1
                }
                currentTaskIndex = -1
                return@forEachIndexed
            }

            val checkbox = checkboxLine.find(line)
            if (checkbox != null) {
                val indent = checkbox.groupValues[1].length
                val done = checkbox.groupValues[2].lowercase() == "x"
                val content = checkbox.groupValues[3].trim()
                if (content.isBlank()) return@forEachIndexed

                if (indent >= 2 && currentTaskIndex >= 0) {
                    val owner = tasks[currentTaskIndex]
                    tasks[currentTaskIndex] =
                        owner.copy(items = owner.items + ImportedItem(content, done))
                } else if (currentChecklistIndex >= 0) {
                    val cl = checklists[currentChecklistIndex]
                    checklists[currentChecklistIndex] =
                        cl.copy(items = cl.items + ImportedItem(content, done))
                } else {
                    val parsed = parseTaskContent(content, done)
                    if (parsed.title.isBlank()) {
                        warnings += "line ${index + 1}: empty task skipped"
                    } else {
                        tasks.add(parsed)
                        currentTaskIndex = tasks.lastIndex
                    }
                }
                return@forEachIndexed
            }

            if (allowPlainBullets && currentChecklistIndex < 0) {
                val bullet = bulletLine.find(line)
                if (bullet != null) {
                    val parsed = parseTaskContent(bullet.groupValues[2], done = false)
                    if (parsed.title.isNotBlank()) {
                        tasks.add(parsed)
                        currentTaskIndex = tasks.lastIndex
                    }
                }
            }
        }
        return ImportResult(tasks, checklists.filter { it.items.isNotEmpty() }, warnings)
    }
}

/**
 * Android Share Intent (plain text) -> tasks.
 *
 * One non-empty line = one task. Nothing is interpreted, split, enriched or
 * reworded: the app is not allowed to invent work. Only presentation noise
 * (bullets, checkboxes, numbering, a trailing dash) is stripped.
 */
object ShareTextParser {
    private val leadingMarker = Regex("""^\s*(?:[-*+•]|\d{1,2}[.)])\s+""")
    private val checkboxMarker = Regex("""^\s*[-*+•]?\s*\[( |x|X)]\s*""")
    private val bareUrl = Regex("""^(https?://|www\.)\S+$""")
    private val trailingSeparators = charArrayOf('—', '-', '·', ':', '.', ',', ' ')

    fun parse(sharedText: String): ImportResult {
        val tasks = mutableListOf<ImportedTask>()
        sharedText.lineSequence().forEach { raw ->
            var line = raw.trim()
            if (line.isEmpty()) return@forEach
            if (line.all { !it.isLetterOrDigit() }) return@forEach // "—" separators
            if (bareUrl.matches(line)) return@forEach            // shared link, not a task
            if (line.startsWith("#")) line = line.trimStart('#').trim()
            line = line.replace(checkboxMarker, "").replace(leadingMarker, "").trim()
            line = line.trimEnd(*trailingSeparators)
            if (line.isBlank()) return@forEach
            tasks.add(
                MarkdownImport.parseTaskContent(line.take(300), done = false),
            )
        }
        return ImportResult(tasks, emptyList(), emptyList())
    }
}
