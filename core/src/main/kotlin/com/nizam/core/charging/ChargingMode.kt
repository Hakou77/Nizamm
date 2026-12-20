package com.nizam.core.charging

import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerId
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * The only things offered during morning charging mode.
 * Two are non-negotiable staples, two are explicitly optional — matching the spec:
 * sunlight, short walk, optional podcast, optional call to family.
 */
enum class ChargingAction(val ar: String, val en: String, val optional: Boolean) {
    SUNLIGHT("ضوء الشمس في العينين (بلا نظارة شمسية)", "Sunlight in the eyes", false),
    WALK("مشي قصير بلا هدف", "Short aimless walk", false),
    PODCAST("بودكاست", "Podcast", true),
    FAMILY_CALL("اتصال بالعائلة", "Call family", true),
}

/** Honest guidance for light exposure relative to actual astronomical sunrise. */
data class SunlightGuidance(
    val beforeSunrise: Boolean,
    val sunriseTimeText: String,
    val textAr: String,
    val textEn: String,
)

enum class ChargingStatus { DISABLED, UPCOMING, ACTIVE, FINISHED, NOT_TODAY }

data class ChargingWindow(val start: Instant, val end: Instant) {
    val duration: Duration get() = Duration.between(start, end)
    fun isActive(now: Instant): Boolean = !now.isBefore(start) && now.isBefore(end)
    fun remaining(now: Instant): Duration =
        if (isActive(now)) Duration.between(now, end) else Duration.ZERO
}

/**
 * Morning routine policy. Duration is clamped to the biologically defensible band
 * of 30–45 minutes: shorter and cortisol/cortisol-awakening-response is still
 * climbing, longer and the user is just avoiding work.
 */
data class ChargingPolicy(
    val enabled: Boolean = true,
    val durationMinutes: Int = 40,
    val hardLock: Boolean = true,
    val escapeHold: Duration = Duration.ofSeconds(10),
    /** Always reachable, because a lock must never be able to prevent an emergency call. */
    val alwaysAllowedPackages: Set<String> = SAFE,
    val extraAllowedPackages: Set<String> = emptySet(),
    val allowCamera: Boolean = true,
) {
    init {
        require(durationMinutes in 30..45) { "charging window must be 30–45 min" }
        require(escapeHold >= Duration.ofSeconds(5))
    }

    companion object {
        val SAFE: Set<String> = setOf(
            // telephony / emergency — never blocked, under any setting
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.server.telecom",
            "com.android.emergency",
            "com.android.phone",
            // SMS (family emergencies, not entertainment)
            "com.android.mms",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            // alarms / clock
            "com.android.deskclock",
            "com.google.android.deskclock",
            "com.sec.android.app.clockpackage",
            // the OS itself
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.permissioncontroller",
        )
    }
}

/** Result of a per-app decision made while the window is active. */
sealed interface AppDecision {
    data object Allow : AppDecision
    data class Block(val reasonAr: String, val reasonEn: String, val openableAction: ChargingAction?) : AppDecision
}

/**
 * MODULE 3 (part) — MORNING CHARGING MODE LOCK (pure policy).
 *
 * The Android layer only *executes* what this decides; keeping the decision here
 * means the lock is testable and the escape hatch is auditable.
 */
class ChargingModeController(
    private val policy: ChargingPolicy = ChargingPolicy(),
    private val ownPackageName: String = "com.nizam.app",
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private var escapeRequestedAt: Instant? = null

    fun actions(): List<List<ChargingAction>> = listOf(ChargingAction.values().toList())

    /**
     * In winter (e.g. Tizi Ouzou December: Fajr 06:17, sunrise 07:50), asking for
     * direct sunlight right after Fajr is dishonest. Before sunrise, show calm
     * dark-morning guidance with the real sunrise time; after sunrise, show sunlight.
     */
    fun sunlightGuidance(day: PrayerDay, now: Instant = clock.instant()): SunlightGuidance {
        val sunrise = day.at(PrayerId.SUNRISE)
        val sunriseText = "%02d:%02d".format(Locale.ROOT, sunrise.hour, sunrise.minute)
        val before = now.isBefore(sunrise.toInstant())
        return if (before) {
            SunlightGuidance(
                beforeSunrise = true,
                sunriseTimeText = sunriseText,
                textAr = "ضوء هادئ / ذكر / مشي — الشروق $sunriseText، الشمس بعده",
                textEn = "Soft light / dhikr / walk — sunrise at $sunriseText, sunlight after",
            )
        } else {
            SunlightGuidance(
                beforeSunrise = false,
                sunriseTimeText = sunriseText,
                textAr = ChargingAction.SUNLIGHT.ar,
                textEn = ChargingAction.SUNLIGHT.en,
            )
        }
    }

    companion object {
        /** Computes an explicit wake instant when the user chooses a manual wake clock time. */
        fun manualWakeInstant(date: LocalDate, manualWakeTime: LocalTime, zone: ZoneId): Instant =
            date.atTime(manualWakeTime).atZone(zone).toInstant()
    }

    /**
     * The window for one prayer day. It starts at the *wake anchor* (Fajr by
     * default, or a manual wake time the user logged) and ends [durationMinutes]
     * later — it never re-anchors to "when the phone was unlocked".
     */
    fun windowFor(day: PrayerDay, wakeOverride: Instant? = null): ChargingWindow {
        val wake = wakeOverride ?: day.instantOf(day.settings.wakeAnchor)
        return ChargingWindow(wake, wake.plusSeconds(policy.durationMinutes * 60L))
    }

    fun status(day: PrayerDay, now: Instant = clock.instant(), wakeOverride: Instant? = null): ChargingStatus {
        if (!policy.enabled || !policy.hardLock) return ChargingStatus.DISABLED
        val w = windowFor(day, wakeOverride)
        return when {
            now.isBefore(w.start) -> ChargingStatus.UPCOMING
            w.isActive(now) -> ChargingStatus.ACTIVE
            else -> ChargingStatus.FINISHED
        }
    }

    /**
     * The single question the accessibility service asks for every window change.
     * Note the order of the checks: safety allowlist first, then the app itself,
     * then the block.
     */
    fun evaluate(packageName: String, day: PrayerDay, now: Instant = clock.instant(), wakeOverride: Instant? = null): AppDecision {
        if (!policy.enabled || !policy.hardLock) return AppDecision.Allow
        if (packageName == ownPackageName) return AppDecision.Allow
        if (packageName in policy.alwaysAllowedPackages) return AppDecision.Allow
        if (packageName in policy.extraAllowedPackages) return AppDecision.Allow
        if (packageName.startsWith("com.android.") && packageName.endsWith(".permissioncontroller")) {
            return AppDecision.Allow
        }
        if (policy.allowCamera && packageName.contains("camera")) return AppDecision.Allow
        val w = windowFor(day, wakeOverride)
        if (!w.isActive(now)) return AppDecision.Allow

        val suggestive = when {
            packageName.contains("instagram") || packageName.contains("tiktok") ||
                packageName.contains("facebook") || packageName.contains("twitter") ||
                packageName.contains("x.android") || packageName.contains("youtube") ->
                "الشاشة ليست شمساً" to "A screen is not sunlight"

            else -> "هذه ليست مهمة — أنت في وضع الشحن" to "Not now — you are in charging mode"
        }
        return AppDecision.Block(suggestive.first, suggestive.second, openableAction = ChargingAction.SUNLIGHT)
    }

    /** A blocking screen must be dismissible by holding a button for [ChargingPolicy.escapeHold]. */
    fun beginEscape(now: Instant = clock.instant()) {
        if (escapeRequestedAt == null) escapeRequestedAt = now
    }

    fun cancelEscape() {
        escapeRequestedAt = null
    }

    fun escapeHoldProgress(now: Instant = clock.instant()): Double {
        val started = escapeRequestedAt ?: return 0.0
        val held = Duration.between(started, now).toMillis().toDouble()
        return (held / policy.escapeHold.toMillis()).coerceIn(0.0, 1.0)
    }

    /** Returns true (once) when the hold completed. The caller must log an OverrideEvent. */
    fun confirmEscape(now: Instant = clock.instant()): Boolean {
        val started = escapeRequestedAt ?: return false
        val done = Duration.between(started, now) >= policy.escapeHold
        if (done) escapeRequestedAt = null
        return done
    }
}
