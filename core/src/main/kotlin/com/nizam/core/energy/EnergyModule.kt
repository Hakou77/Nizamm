package com.nizam.core.energy

import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerId
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/** Energy cost of a task, chosen by the user. Never inferred by the app. */
enum class Energy(val ar: String, val en: String) {
    HIGH("طاقة عالية", "High"),
    MEDIUM("طاقة متوسطة", "Medium"),
    LOW("طاقة منخفضة", "Low"),
}

/**
 * The four block types the product is built around. The app never decides what
 * goes inside a block — it only knows what *kind* of block it is so it can apply
 * the right internal rules.
 */
enum class BlockKind(
    val ar: String,
    val en: String,
    val deepWork: Boolean,
    val interruptible: Boolean,
) {
    DEEP_WORK("عمل عميق", "Deep work", deepWork = true, interruptible = false),
    SHALLOW_WORK("عمل سطحي", "Shallow work", deepWork = false, interruptible = true),
    REST("راحة", "Rest", deepWork = false, interruptible = true),
    CHARGING("شحن الصباح", "Morning charging", deepWork = false, interruptible = true),
}

/**
 * Where an energy window starts. Anchoring to a prayer instead of a clock time is
 * the whole point: the profile stays correct as Fajr moves through the year.
 */
sealed interface EnergyAnchor {
    data class Clock(val time: LocalTime) : EnergyAnchor
    data class AfterPrayer(val id: PrayerId, val offsetMinutes: Int = 0) : EnergyAnchor {
        init {
            require(offsetMinutes in -720..720) { "prayer offset must be within ±12 hours" }
        }
    }
}

data class EnergyWindowSpec(
    val anchor: EnergyAnchor,
    val durationMinutes: Int,
    val energy: Energy,
    val labelAr: String,
    val labelEn: String,
) {
    init {
        require(durationMinutes in 1..1440) { "window duration must be within 1..1440 minutes" }
        require(labelAr.isNotBlank() || labelEn.isNotBlank()) { "a window needs a label" }
    }
}

/** A window resolved to absolute instants for one specific day. */
data class ResolvedEnergyWindow(
    val start: Instant,
    val end: Instant,
    val energy: Energy,
    val labelAr: String,
    val labelEn: String,
) {
    fun contains(i: Instant): Boolean = !i.isBefore(start) && i.isBefore(end)
}

/**
 * MODULE 2 (part) — ENERGY PROFILE.
 *
 * Stored as plain data, edited by the user in Settings. The default below is a
 * *starting suggestion*, not a plan: it describes when the user tends to be
 * sharp or dull, and he is expected to correct it.
 */
data class EnergyProfile(val windows: List<EnergyWindowSpec>) {

    fun resolve(day: PrayerDay): List<ResolvedEnergyWindow> =
        windows.mapNotNull { spec ->
            val start = when (val a = spec.anchor) {
                is EnergyAnchor.Clock -> day.date.atTime(a.time).atZone(day.zone).toInstant()
                is EnergyAnchor.AfterPrayer ->
                    if (day.has(a.id)) day.instantOf(a.id).plusSeconds(a.offsetMinutes * 60L) else null
            } ?: return@mapNotNull null
            ResolvedEnergyWindow(
                start = start,
                end = start.plusSeconds(spec.durationMinutes * 60L),
                energy = spec.energy,
                labelAr = spec.labelAr,
                labelEn = spec.labelEn,
            )
        }.sortedBy { it.start }

    /** Energy band covering [at], or null if the user has not defined that part of the day. */
    fun energyAt(day: PrayerDay, at: Instant): Energy? =
        resolve(day).firstOrNull { it.contains(at) }?.energy

    companion object {
        /**
         * Prayer-anchored default. Note the gaps: Nizam deliberately leaves parts
         * of the day undefined rather than inventing an energy level for them.
         */
        fun default(): EnergyProfile = EnergyProfile(
            listOf(
                // After Fajr + 45 min (i.e. after charging mode ends) -> first peak.
                EnergyWindowSpec(
                    anchor = EnergyAnchor.AfterPrayer(PrayerId.FAJR, 45),
                    durationMinutes = 180,
                    energy = Energy.HIGH,
                    labelAr = "ذروة الصباح",
                    labelEn = "Morning peak",
                ),
                // Around Dhuhr -> the post-lunch dip, protected by the rest block.
                EnergyWindowSpec(
                    anchor = EnergyAnchor.Clock(LocalTime.of(13, 0)),
                    durationMinutes = 120,
                    energy = Energy.LOW,
                    labelAr = "هبوط ما بعد الظهر",
                    labelEn = "Afternoon dip",
                ),
                // After Asr -> moderate, good for shallow/administrative work.
                EnergyWindowSpec(
                    anchor = EnergyAnchor.AfterPrayer(PrayerId.ASR, 20),
                    durationMinutes = 110,
                    energy = Energy.MEDIUM,
                    labelAr = "نافذة متوسطة",
                    labelEn = "Moderate window",
                ),
                // After Maghrib -> second peak.
                EnergyWindowSpec(
                    anchor = EnergyAnchor.AfterPrayer(PrayerId.MAGHRIB, 45),
                    durationMinutes = 150,
                    energy = Energy.HIGH,
                    labelAr = "ذروة المساء",
                    labelEn = "Evening peak",
                ),
                // After Isha, late -> wind-down.
                EnergyWindowSpec(
                    anchor = EnergyAnchor.AfterPrayer(PrayerId.ISHA, 120),
                    durationMinutes = 150,
                    energy = Energy.LOW,
                    labelAr = "الاسترخاء الليلي",
                    labelEn = "Night wind-down",
                ),
            ),
        )
    }
}

/** A user-created block on one local date. Minutes are wall-clock minutes (0..1440). */
data class DayBlock(
    val id: String,
    val date: java.time.LocalDate,
    val kind: BlockKind,
    val title: String,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val energy: Energy? = null,
    val isTemplateFrame: Boolean = false,
) {
    init {
        require(startMinuteOfDay in 0..1440)
        require(endMinuteOfDay in 0..1440)
        require(endMinuteOfDay > startMinuteOfDay) { "block must have positive length" }
    }

    val lengthMinutes: Int get() = endMinuteOfDay - startMinuteOfDay

    fun startInstant(zone: java.time.ZoneId): Instant =
        date.atStartOfDay(zone).toInstant().plusSeconds(startMinuteOfDay * 60L)

    fun endInstant(zone: java.time.ZoneId): Instant =
        date.atStartOfDay(zone).toInstant().plusSeconds(endMinuteOfDay * 60L)

    fun range(): IntRange = startMinuteOfDay until endMinuteOfDay

    fun overlaps(other: DayBlock): Boolean =
        date == other.date && startMinuteOfDay < other.endMinuteOfDay && other.startMinuteOfDay < endMinuteOfDay
}

/** Severity used by the UI: BLOCK = red, WARN = amber, INFO = blue. Never auto-resolved. */
enum class WarningSeverity { BLOCK, WARN, INFO }

data class PlacementWarning(
    val code: String,
    val severity: WarningSeverity,
    val messageAr: String,
    val messageEn: String,
)

/**
 * MODULE 2 (part) — ENERGY / BLOCK LOGIC.
 *
 * Contract: this object is *pure* and *read-only*. It inspects a placement and
 * returns warnings. It never moves, splits, renames or deletes a task, and it never
 * proposes a different time. The user stays the scheduler.
 */
object BlockValidator {

    fun validateBlock(block: DayBlock, day: PrayerDay): List<PlacementWarning> {
        val out = mutableListOf<PlacementWarning>()
        val dayStart = block.date.atStartOfDay(day.zone).toInstant()
        day.prayers().forEach { p ->
            val pMinute = Duration.between(dayStart, p.at).toMinutes().toInt()
            val pEndMinute = pMinute + 15 // protection band around the prayer
            if (pMinute < block.endMinuteOfDay && block.startMinuteOfDay < pEndMinute) {
                out += PlacementWarning(
                    code = "BLOCK_OVERLAPS_PRAYER",
                    severity = WarningSeverity.BLOCK,
                    messageAr = "الكتلة تتقاطع مع وقت ${p.id.arabicName}",
                    messageEn = "Block overlaps ${p.id.name.lowercase()} prayer",
                )
            }
            if (block.startMinuteOfDay < pMinute && pMinute < block.endMinuteOfDay) {
                val t = p.at.atZone(day.zone).toLocalTime()
                val clock = "%02d:%02d".format(java.util.Locale.ROOT, t.hour, t.minute)
                out += PlacementWarning(
                    code = "CROSSES_ADHAN",
                    severity = WarningSeverity.WARN,
                    messageAr = "الكتلة تعبر أذان ${p.id.arabicName} ($clock) — القرار لك عند دخول الوقت",
                    messageEn = "Block crosses ${p.id.name.lowercase()} adhan ($clock)",
                )
            }
        }
        return out
    }

    fun validate(
        task: TaskEnergyView,
        block: DayBlock,
        profile: EnergyProfile,
        day: PrayerDay,
        siblingTasks: List<TaskEnergyView> = emptyList(),
    ): List<PlacementWarning> {
        val out = mutableListOf<PlacementWarning>()
        val zone = day.zone
        val blockStart = block.startInstant(zone)

        // 1. Block collides with / crosses a prayer anchor -> surface read-only warnings.
        out += validateBlock(block, day)

        // 2. Energy mismatch. Warning only — the app will not move the task.
        val windowEnergy = profile.energyAt(day, blockStart) ?: block.energy
        if (windowEnergy != null) {
            val delta = task.energy.ordinal - windowEnergy.ordinal // HIGH=0, LOW=2
            if (delta < 0) {
                out += PlacementWarning(
                    code = "ENERGY_MISMATCH_HARD",
                    severity = WarningSeverity.WARN,
                    messageAr = "مهمة ${task.energy.ar} داخل نافذة ${windowEnergy.ar} — قد تستهلك أكثر مما تنتج",
                    messageEn = "${task.energy.en}-energy task inside a ${windowEnergy.en}-energy window",
                )
            } else if (delta > 0) {
                out += PlacementWarning(
                    code = "ENERGY_MISMATCH_SOFT",
                    severity = WarningSeverity.INFO,
                    messageAr = "مهمة ${task.energy.ar} في نافذة ${windowEnergy.ar} — طاقة غير مستغلة",
                    messageEn = "${task.energy.en}-energy task in a ${windowEnergy.ar.lowercase()} window: unused capacity",
                )
            }
        }

        // 3. Deep work inside a protected rest window (13:00-15:00 by default).
        if (block.kind == BlockKind.DEEP_WORK) {
            if (windowEnergy == Energy.LOW) {
                out += PlacementWarning(
                    code = "DEEP_WORK_IN_DIP",
                    severity = WarningSeverity.WARN,
                    messageAr = "عمل عميق في فترة هبوط حيوي — الأفضل راحة أو عمل سطحي",
                    messageEn = "Deep work scheduled during your biological dip",
                )
            }
            // 4. Block longer than the ultradian cap: the enforcer will hard-stop it,
            //    so warn at planning time instead of surprising the user mid-flow.
            if (block.lengthMinutes > 120) {
                out += PlacementWarning(
                    code = "BLOCK_LONGER_THAN_ULTRADIAN_CAP",
                    severity = WarningSeverity.WARN,
                    messageAr = "الكتلة ${block.lengthMinutes} دقيقة — سيتوقف العدّاد إجبارياً عند 100 دقيقة",
                    messageEn = "Block is ${block.lengthMinutes} min — the enforcer will hard-stop at the ultradian cap",
                )
            }
        }

        // 5. Capacity: sum of estimates (including this task) vs block length.
        val estimate = task.estimateMinutes
        if (estimate != null) {
            val used = siblingTasks.sumOf { it.estimateMinutes ?: 0 } + estimate
            if (used > block.lengthMinutes) {
                out += PlacementWarning(
                    code = "BLOCK_OVERLOADED",
                    severity = WarningSeverity.WARN,
                    messageAr = "مجموع التقديرات $used دقيقة > طول الكتلة ${block.lengthMinutes} دقيقة",
                    messageEn = "Estimates total $used min > block length ${block.lengthMinutes} min",
                )
            }
        } else {
            out += PlacementWarning(
                code = "NO_ESTIMATE",
                severity = WarningSeverity.INFO,
                messageAr = "بدون تقدير زمني — لن تتعلم تقديرك الحقيقي",
                messageEn = "No time estimate — you will not calibrate your estimation skill",
            )
        }

        return out
    }
}

/** Minimal, immutable projection of a task that the validator is allowed to see. */
data class TaskEnergyView(
    val id: String,
    val energy: Energy,
    val estimateMinutes: Int?,
    val blockId: String?,
)
