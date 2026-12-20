package com.nizam.core.rhythm

import java.time.Duration

/**
 * Pure rules for an ad-hoc **focus session** ("what are you doing right now?").
 *
 * Focus mode deliberately ignores day blocks and weekly planning: the user names
 * what they are about to do and picks a net focus target (25 / 50 / 90 minutes).
 * Biology reminders still apply — a gentle break suggestion every 25 minutes,
 * the big recovery suggestion after three cycles and the 20-20-20 eye rule come
 * from [RhythmEnforcer] — but breaks are optional suggestions, never forced:
 * the focus clock keeps running and the user can finish a 90-minute target in
 * 90 minutes without waiting for any break.
 *
 * The target counts *focus* minutes, never wall-clock minutes, and can only be
 * completed during a `FOCUS` phase. Continuing through a suggestion is normal
 * and is not recorded as an override.
 */
object FocusMode {
    const val MIN_TARGET_MINUTES = 10
    const val MAX_TARGET_MINUTES = 120

    /** Offered choices: one pomodoro, two, or three cycles' worth of net focus. */
    val presets: List<Int> = listOf(25, 50, 90)

    fun validateTarget(minutes: Int) {
        require(minutes in MIN_TARGET_MINUTES..MAX_TARGET_MINUTES) {
            "focus target must be within $MIN_TARGET_MINUTES–$MAX_TARGET_MINUTES minutes"
        }
    }

    fun targetDuration(minutes: Int): Duration {
        validateTarget(minutes)
        return Duration.ofMinutes(minutes.toLong())
    }

    /**
     * True only once [targetMinutes] of actual focus have accumulated while the
     * enforcer is in a focus phase. Break suggestions never pause that phase.
     */
    fun targetReached(snapshot: RhythmSnapshot, targetMinutes: Int): Boolean {
        val target = targetDuration(targetMinutes)
        return snapshot.phase == RhythmPhase.FOCUS && snapshot.focusTotal >= target
    }

    /** Net focus still missing to reach the target (zero once reached). */
    fun remainingFocus(snapshot: RhythmSnapshot, targetMinutes: Int): Duration {
        val target = targetDuration(targetMinutes)
        val left = target.minus(snapshot.focusTotal)
        return if (left.isNegative) Duration.ZERO else left
    }
}
