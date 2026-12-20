package com.nizam.core.prayer

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The eight anchors Nizam can place on the day timeline.
 *
 * The five prayers are *fixed* anchors. SUNRISE, MIDNIGHT and LAST_THIRD are
 * derived anchors used for rhythm decisions (e.g. the night split for Qiyam,
 * the "no deep work before sunrise" guard, the ultradian boundary markers).
 */
enum class PrayerId(
    val arabicName: String,
    val isPrayer: Boolean,
) {
    FAJR("الفجر", true),
    SUNRISE("الشروق", false),
    DHUHR("الظهر", true),
    ASR("العصر", true),
    MAGHRIB("المغرب", true),
    ISHA("العشاء", true),
    MIDNIGHT("منتصف الليل", false),
    LAST_THIRD("الثلث الأخير", false),
    ;

    companion object {
        /** The five obligatory prayers, in order. */
        val five: List<PrayerId> = listOf(FAJR, DHUHR, ASR, MAGHRIB, ISHA)
    }
}

enum class MadhabChoice(val arabicName: String) {
    SHAFI("الشافعي"), // earlier Asr
    HANAFI("الحنفي"), // later Asr
}

/** High-latitude night adjustment. The adhan library offers exactly these three rules. */
enum class HighLatRule(val arabicName: String) {
    MIDDLE_OF_THE_NIGHT("منتصف الليل"),
    SEVENTH_OF_THE_NIGHT("سُبع الليل"),
    TWILIGHT_ANGLE("زاوية الشفق"),
}

/**
 * Calculation convention. Angles are the ones published by each authority.
 *
 * Algeria note: the Ministry of Religious Affairs and Endowments (وزارة الشؤون
 * الدينية والأوقاف) publishes Fajr 18° / Isha 17°, which is numerically equal to
 * the Muslim World League angles but is listed separately so the label shown to
 * the user is honest and so offsets can be tuned per-region (Algeria spans a lot
 * of longitude: Tizi Ouzou -> Tamanrasset are ~2h apart in solar time).
 */
enum class PrayerMethod(
    val arabicName: String,
    val fajrAngle: Double,
    val ishaAngle: Double,
    val ishaIntervalMinutes: Int? = null,
) {
    ALGERIA_MINISTRY("وزارة الشؤون الدينية الجزائرية", 18.0, 17.0),
    MUSLIM_WORLD_LEAGUE("رابطة العالم الإسلامي", 18.0, 17.0),
    EGYPTIAN("الهيئة المصرية العامة للمساحة", 19.5, 17.5),
    KARACHI("جامعة العلوم الإسلامية بكراتشي", 18.0, 18.0),
    UMM_AL_QURA("أم القرى", 18.5, 0.0, ishaIntervalMinutes = 90),
    DUBAI("الإمارات", 18.2, 18.2),
    KUWAIT("الكويت", 18.0, 17.5),
    NORTH_AMERICA("ISNA", 15.0, 15.0),
    CUSTOM("مخصص", 0.0, 0.0),
}

/**
 * Everything the prayer engine needs. Fully local, no network, no external app.
 * Stored in the `prayer_settings` table (single row).
 */
data class PrayerSettings(
    val latitude: Double = 36.7169,   // Tizi Ouzou
    val longitude: Double = 4.0497,
    val timeZone: ZoneId = ZoneId.of("Africa/Algiers"),
    val method: PrayerMethod = PrayerMethod.ALGERIA_MINISTRY,
    val madhab: MadhabChoice = MadhabChoice.SHAFI,
    val highLatitudeRule: HighLatRule = HighLatRule.MIDDLE_OF_THE_NIGHT,
    /** Manual per-prayer offsets in minutes (-60..+60), applied on top of the calculation. */
    val manualOffsetsMinutes: Map<PrayerId, Int> = emptyMap(),
    /** Custom angles, used only when [method] == CUSTOM. */
    val customFajrAngle: Double = 18.0,
    val customIshaAngle: Double = 17.0,
    val showMidnight: Boolean = true,
    val showQiyam: Boolean = true,
    /** Which anchor counts as "woke up" for morning charging mode. */
    val wakeAnchor: PrayerId = PrayerId.FAJR,
    val adhanEnabled: Boolean = true,
    val preAdhanMinutes: Int = 0,
) {
    init {
        require(latitude in -89.9..89.9) { "latitude out of range" }
        require(longitude in -180.0..180.0) { "longitude out of range" }
        require(customFajrAngle in 10.0..22.0)
        require(customIshaAngle in 10.0..22.0)
        require(preAdhanMinutes in 0..60)
        manualOffsetsMinutes.forEach { (id, v) ->
            require(v in -60..60) { "offset for $id must be within ±60 minutes" }
        }
    }

    val effectiveFajrAngle: Double
        get() = if (method == PrayerMethod.CUSTOM) customFajrAngle else method.fajrAngle

    val effectiveIshaAngle: Double
        get() = if (method == PrayerMethod.CUSTOM) customIshaAngle else method.ishaAngle

    fun offsetOf(id: PrayerId): Int = manualOffsetsMinutes[id] ?: 0

    /** Sets (or, for 0, clears) one manual offset; the copy re-validates the ±60 bound. */
    fun withOffset(id: PrayerId, minutes: Int): PrayerSettings = copy(
        manualOffsetsMinutes = if (minutes == 0) manualOffsetsMinutes - id
        else manualOffsetsMinutes + (id to minutes),
    )
}

/** One anchor, resolved to an absolute instant. */
data class PrayerMoment(
    val id: PrayerId,
    val at: Instant,
) {
    fun zoned(zone: ZoneId): ZonedDateTime = at.atZone(zone)
}

/**
 * Immutable, fully-resolved prayer times for one local date.
 * This is the object every other module consumes; nothing else calls the
 * astronomical library directly.
 */
class PrayerDay(
    val date: LocalDate,
    val zone: ZoneId,
    private val times: Map<PrayerId, Instant>,
    private val visible: Set<PrayerId>,
    val settings: PrayerSettings,
) {
    fun instantOf(id: PrayerId): Instant =
        times[id] ?: error("Prayer $id not available for $date")

    fun at(id: PrayerId): ZonedDateTime = instantOf(id).atZone(zone)

    fun has(id: PrayerId): Boolean = times.containsKey(id)

    /** Visible anchors, ordered by time (the timeline the user sees). */
    fun anchors(): List<PrayerMoment> =
        visible.map { PrayerMoment(it, instantOf(it)) }.sortedBy { it.at }

    /** Only the five prayers, ordered. */
    fun prayers(): List<PrayerMoment> =
        PrayerId.five.map { PrayerMoment(it, instantOf(it)) }.sortedBy { it.at }

    /** Next obligatory prayer strictly after [now]. */
    fun nextPrayer(now: Instant): PrayerMoment? =
        prayers().firstOrNull { it.at.isAfter(now) }

    /** Next anchor of any kind strictly after [now]. */
    fun nextAnchor(now: Instant): PrayerMoment? =
        anchors().firstOrNull { it.at.isAfter(now) }

    /**
     * The gap (free window) between the anchor before [now] and the anchor after
     * it. This is what the user drags blocks into.
     */
    fun currentGap(now: Instant): PrayerGap? {
        val list = anchors()
        val before = list.lastOrNull { !it.at.isAfter(now) } ?: return null
        val after = list.firstOrNull { it.at.isAfter(now) } ?: return null
        return PrayerGap(before, after)
    }

    /** All free windows of the day, so the calendar can render them. */
    fun gaps(): List<PrayerGap> = anchors().zipWithNext { a, b -> PrayerGap(a, b) }

    /** Seconds until the next obligatory prayer (null if the day is over). */
    fun secondsUntilNextPrayer(now: Instant): Long? =
        nextPrayer(now)?.let { Duration.between(now, it.at).seconds }

    override fun toString(): String =
        "PrayerDay($date, " + times.entries.sortedBy { it.value }
            .joinToString { "${it.key}=${it.value.atZone(zone).toLocalTime()}" } + ")"
}

/** A prayer-free window between two anchors. */
data class PrayerGap(val from: PrayerMoment, val to: PrayerMoment) {
    val duration: Duration get() = Duration.between(from.at, to.at)
    fun contains(i: Instant): Boolean = !i.isBefore(from.at) && i.isBefore(to.at)
}
