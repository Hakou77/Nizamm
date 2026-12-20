package com.nizam.core.planning

import com.nizam.core.data.Ids
import com.nizam.core.data.Task
import com.nizam.core.data.TaskSource
import com.nizam.core.data.TaskStatus
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerMoment
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/**
 * MODULE 5 — CALENDAR / MANUAL ENTRY (pure, offline, deterministic).
 *
 * Everything the "Today + week" screen needs to decide lives here so the Android
 * layer only renders values and forwards explicit user actions:
 *  - parsing what the user typed (Arabic-Indic digits included);
 *  - validating a manually created task/block;
 *  - merging anchors, free gaps and the user's blocks into one chronological
 *    timeline;
 *  - the Saturday-first week strip with per-day counts.
 *
 * What is deliberately absent: any function that creates, fills, moves or
 * suggests something on its own. Every constructor here is called from an
 * explicit button press; an empty list stays empty.
 */
object ManualEntry {

    /** Arabic-first input: ٠١٢٣٤٥٦٧٨٩ and ۰۱۲۳۴۵۶۷۸۹ are accepted wherever Latin digits are. */
    fun normalizeDigits(text: String): String = buildString(text.length) {
        text.forEach { ch ->
            when (ch) {
                in '\u0660'..'\u0669' -> append('0' + (ch - '\u0660'))   // Arabic-Indic
                in '\u06F0'..'\u06F9' -> append('0' + (ch - '\u06F0'))   // Extended Arabic-Indic (Persian)
                else -> append(ch)
            }
        }
    }

    /**
     * "HH:mm" / "H:mm" (Arabic-Indic digits accepted) -> minute of day.
     * Minutes must be two digits; hours are 0..23. "24:00" is accepted as the
     * end of the day (1440). Anything else returns null.
     */
    fun parseClock(text: String): Int? {
        val t = normalizeDigits(text).trim()
        val parts = t.split(':')
        if (parts.size != 2) return null
        val hText = parts[0].trim()
        val mText = parts[1].trim()
        if (hText.isEmpty() || hText.length > 2 || mText.length != 2) return null
        if (!hText.all { it in '0'..'9' } || !mText.all { it in '0'..'9' }) return null
        val h = hText.toInt()
        val m = mText.toInt()
        if (m !in 0..59) return null
        return when {
            h == 24 && m == 0 -> 1440
            h in 0..23 -> h * 60 + m
            else -> null
        }
    }

    /** 90 -> "01:30", 1440 -> "24:00". */
    fun formatClock(minuteOfDay: Int): String {
        require(minuteOfDay in 0..1440) { "minute of day out of range: $minuteOfDay" }
        return "%02d:%02d".format(Locale.ROOT, minuteOfDay / 60, minuteOfDay % 60)
    }

    /**
     * Task estimate field: blank means "no estimate" (null).
     * Otherwise it must be a whole number of minutes in 1..1440; anything else throws.
     */
    fun parseEstimateOrNull(text: String): Int? {
        val t = normalizeDigits(text).trim()
        if (t.isEmpty()) return null
        require(t.all { it in '0'..'9' }) { "estimate must be a whole number of minutes" }
        val value = t.toIntOrNull()
        require(value != null && value in 1..1440) { "estimate must be between 1 and 1440 minutes" }
        return value
    }

    /** Manual task creation: title is trimmed, energy is explicit, nothing is inferred. */
    fun newTask(
        title: String,
        energy: Energy,
        estimateMinutes: Int?,
        now: Instant,
        blockId: String? = null,
        position: Int = 0,
        tags: List<String> = emptyList(),
    ): Task {
        val clean = title.trim()
        require(clean.isNotBlank()) { "task title required" }
        require(estimateMinutes == null || estimateMinutes > 0) { "estimate must be positive" }
        return Task(
            title = clean,
            energy = energy,
            estimateMinutes = estimateMinutes,
            blockId = blockId,
            positionInBlock = position,
            tags = tags,
            createdAt = now,
            updatedAt = now,
            source = TaskSource.MANUAL,
        )
    }

    /** User-created block. A blank title falls back to the kind label; times are wall-clock minutes. */
    fun newBlock(
        date: LocalDate,
        kind: BlockKind,
        title: String,
        startMinute: Int,
        endMinute: Int,
        energy: Energy? = null,
        id: String = Ids.new(),
    ): DayBlock {
        require(startMinute in 0..1439) { "block start must be within the day" }
        require(endMinute in 1..1440) { "block end must be within the day" }
        require(endMinute > startMinute) { "block must end after it starts" }
        return DayBlock(
            id = id,
            date = date,
            kind = kind,
            title = title.trim().ifBlank { kind.ar },
            startMinuteOfDay = startMinute,
            endMinuteOfDay = endMinute,
            energy = energy,
        )
    }

    /** The existing block on the same date that [candidate] would overlap, or null. */
    fun overlappingBlock(candidate: DayBlock, existing: List<DayBlock>): DayBlock? =
        existing.firstOrNull { it.id != candidate.id && it.overlaps(candidate) }

    /** End-of-list position for a task added/moved into a block (never interleaves silently). */
    fun nextPosition(existing: List<Task>): Int =
        (existing.maxOfOrNull { it.positionInBlock } ?: -1) + 1
}

// ------------------------------------------------------------------ timeline

/**
 * One row of the day timeline, in chronological order.
 *
 * [startMinute] counts wall-clock minutes from the start of the local day and is
 * allowed to pass 1440: the last third of the night is after midnight and stays
 * after `MIDNIGHT` instead of jumping to the top of the list.
 */
sealed interface TimelineEntry {
    val startMinute: Int

    data class Anchor(
        val moment: PrayerMoment,
        override val startMinute: Int,
    ) : TimelineEntry

    data class Gap(
        val from: PrayerMoment,
        val to: PrayerMoment,
        override val startMinute: Int,
        val endMinute: Int,
    ) : TimelineEntry {
        init {
            require(endMinute >= startMinute) { "gap cannot end before it starts" }
        }
        val lengthMinutes: Int get() = endMinute - startMinute
    }

    data class Block(val block: DayBlock) : TimelineEntry {
        override val startMinute: Int get() = block.startMinuteOfDay
    }
}

object DayTimeline {

    /** Absolute minutes since the start of the local day (after-midnight times keep counting). */
    fun minuteOf(day: PrayerDay, instant: Instant): Int =
        Duration.between(day.date.atStartOfDay(day.zone).toInstant(), instant).toMinutes().toInt()

    /**
     * Interleaves the visible anchors (up to 8), every gap between consecutive
     * anchors, and the blocks the user created for [day]. Pure: the same inputs
     * always produce the same order; an empty block list produces no block rows.
     */
    fun build(day: PrayerDay, blocks: List<DayBlock>): List<TimelineEntry> {
        val anchors = day.anchors()
        val anchorEntries = anchors.map { TimelineEntry.Anchor(it, minuteOf(day, it.at)) }
        val gapEntries = day.gaps().map { gap ->
            TimelineEntry.Gap(
                from = gap.from,
                to = gap.to,
                startMinute = minuteOf(day, gap.from.at),
                endMinute = minuteOf(day, gap.to.at),
            )
        }
        val blockEntries = blocks
            .filter { it.date == day.date }
            .sortedBy { it.startMinuteOfDay }
            .map { TimelineEntry.Block(it) }
        return (anchorEntries + gapEntries + blockEntries).sortedWith(
            compareBy<TimelineEntry> { it.startMinute }
                .thenBy { kindOrder(it) }
                .thenBy { endMinuteOf(it) },
        )
    }

    private fun kindOrder(entry: TimelineEntry): Int = when (entry) {
        is TimelineEntry.Anchor -> 0
        is TimelineEntry.Gap -> 1
        is TimelineEntry.Block -> 2
    }

    private fun endMinuteOf(entry: TimelineEntry): Int = when (entry) {
        is TimelineEntry.Anchor -> entry.startMinute
        is TimelineEntry.Gap -> entry.endMinute
        is TimelineEntry.Block -> entry.block.endMinuteOfDay
    }
}

// ------------------------------------------------------------------ calendar

/** Arabic labels for the calendar: Saturday-first week, Algerian month names. */
object ArabicCalendar {
    private val weekdays = mapOf(
        DayOfWeek.SATURDAY to "السبت",
        DayOfWeek.SUNDAY to "الأحد",
        DayOfWeek.MONDAY to "الاثنين",
        DayOfWeek.TUESDAY to "الثلاثاء",
        DayOfWeek.WEDNESDAY to "الأربعاء",
        DayOfWeek.THURSDAY to "الخميس",
        DayOfWeek.FRIDAY to "الجمعة",
    )

    private val shortWeekdays = mapOf(
        DayOfWeek.SATURDAY to "سبت",
        DayOfWeek.SUNDAY to "أحد",
        DayOfWeek.MONDAY to "اثنين",
        DayOfWeek.TUESDAY to "ثلاثاء",
        DayOfWeek.WEDNESDAY to "أربعاء",
        DayOfWeek.THURSDAY to "خميس",
        DayOfWeek.FRIDAY to "جمعة",
    )

    private val months = listOf(
        "جانفي", "فيفري", "مارس", "أفريل", "ماي", "جوان",
        "جويلية", "أوت", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر",
    )

    fun weekdayName(date: LocalDate): String = weekdays.getValue(date.dayOfWeek)
    fun shortWeekdayName(date: LocalDate): String = shortWeekdays.getValue(date.dayOfWeek)
    fun monthName(date: LocalDate): String = months[date.monthValue - 1]

    /** e.g. "الأربعاء 16 ديسمبر 2026". */
    fun longDate(date: LocalDate): String =
        "${weekdayName(date)} ${date.dayOfMonth} ${monthName(date)} ${date.year}"

    /** e.g. "ديسمبر 2026". */
    fun monthYear(date: LocalDate): String = "${monthName(date)} ${date.year}"

    /** "1س 33د" / "45د" — used for gap lengths. */
    fun formatDuration(minutes: Int): String {
        require(minutes >= 0) { "duration cannot be negative" }
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}س ${m}د"
            h > 0 -> "${h}س"
            else -> "${m}د"
        }
    }
}

/** One cell of the week strip. Counts only; the timeline itself is built on demand. */
data class WeekDaySummary(
    val date: LocalDate,
    val weekdayName: String,
    val shortWeekdayName: String,
    val dayOfMonth: Int,
    val isToday: Boolean,
    val isTomorrow: Boolean,
    val blockCount: Int,
    val taskCount: Int,
)

object WeekPlanner {

    /**
     * Seven consecutive dates of the week containing [date].
     * The week starts on Saturday (Algerian calendar: السبت أول أيام الأسبوع).
     */
    fun weekOf(date: LocalDate): List<LocalDate> {
        // DayOfWeek.value: MONDAY=1 .. SATURDAY=6, SUNDAY=7.
        val daysSinceSaturday = (date.dayOfWeek.value - DayOfWeek.SATURDAY.value + 7) % 7
        val start = date.minusDays(daysSinceSaturday.toLong())
        return (0L..6L).map { start.plusDays(it) }
    }

    /**
     * Per-day counts for the strip. [blocks] and [tasks] may span the whole week;
     * only blocks on each date and tasks explicitly placed in those blocks are
     * counted. Nothing is invented for empty days.
     */
    fun summarize(
        dates: List<LocalDate>,
        today: LocalDate,
        blocks: List<DayBlock>,
        tasks: List<Task>,
    ): List<WeekDaySummary> {
        val blocksByDate = blocks.groupBy { it.date }
        val tomorrow = today.plusDays(1)
        return dates.map { date ->
            val dateBlocks = blocksByDate[date].orEmpty()
            val blockIds = dateBlocks.map { it.id }.toSet()
            val planned = tasks.count { task ->
                task.status != TaskStatus.DROPPED && task.blockId != null && task.blockId in blockIds
            }
            WeekDaySummary(
                date = date,
                weekdayName = ArabicCalendar.weekdayName(date),
                shortWeekdayName = ArabicCalendar.shortWeekdayName(date),
                dayOfMonth = date.dayOfMonth,
                isToday = date == today,
                isTomorrow = date == tomorrow,
                blockCount = dateBlocks.size,
                taskCount = planned,
            )
        }
    }
}
