package com.nizam.core.rhythm

import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.Energy
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * MODULE 3 — BIOLOGICAL RHYTHM ENFORCER.
 *
 * This is the differentiator: it does not care *what* the user works on, only that
 * the nervous system is used according to its own rules. It is a deterministic
 * state machine driven by an injectable [Clock], with zero Android dependencies, so
 * every rule below is unit-testable without a device.
 *
 * Enforced rules
 *  1. Ultradian cap: a deep-work block cannot exceed [RhythmPolicy.deepWorkCap]
 *     (default 100 min, hard-clamped to 90..120).
 *  2. Suggested breaks: every [RhythmPolicy.focus] the enforcer only *suggests* a
 *     short break (and a big one after [RhythmPolicy.cyclesBeforeBigBreak] cycles).
 *     Focus is never paused or blocked by a break; continuing to work is normal
 *     and is never recorded as an override or a missed break.
 *  3. Big recovery suggestion after [RhythmPolicy.cyclesBeforeBigBreak] cycles (no screens).
 *  4. 20-20-20 eye rule suggested at every cycle boundary.
 *  5. Posture prompt every [RhythmPolicy.postureEvery] of focus.
 *  6. Coffee reminder at the start of the first deep-work block of the day
 *     (not on waking) — caffeine 60-90 min after waking, at the block start.
 *  7. Post-block recovery: after a block ends, [RhythmPolicy.recoveryAfterBlock]
 *     must pass before another deep block can start.
 *  8. Integrity: if the app is away for more than [RhythmPolicy.gapTolerance] during
 *     a block, the block is closed as invalid instead of silently resuming.
 */
data class RhythmPolicy(
    val focus: Duration = Duration.ofMinutes(25),
    val shortBreak: Duration = Duration.ofMinutes(5),
    val bigBreak: Duration = Duration.ofMinutes(18),
    val cyclesBeforeBigBreak: Int = 3,
    /** Ultradian focus cap for a deep-work block (focus time; suggestions never pause it). */
    val deepWorkCap: Duration = Duration.ofMinutes(100),
    val shallowWorkCap: Duration = Duration.ofMinutes(180),
    val hardDeepCeiling: Duration = Duration.ofMinutes(120),
    val minDeepCap: Duration = Duration.ofMinutes(90),
    val recoveryAfterBlock: Duration = Duration.ofMinutes(15),
    val postureEvery: Duration = Duration.ofMinutes(20),
    val eyeRuleSeconds: Int = 20,
    val eyeRuleDistanceFeet: Int = 20,
    val coffeeReminderEnabled: Boolean = true,
    /** If set, coffee reminder will not fire after this local clock time in [timeZone]. */
    val coffeeCutoffTime: LocalTime? = null,
    val timeZone: ZoneId = ZoneId.of("Africa/Algiers"),
    val postureReminderEnabled: Boolean = true,
    /** Leaving the app longer than this during a block invalidates the block. */
    val gapTolerance: Duration = Duration.ofMinutes(5),
) {
    init {
        require(deepWorkCap >= minDeepCap && deepWorkCap <= hardDeepCeiling) {
            "deepWorkCap must stay within ${minDeepCap.toMinutes()}–${hardDeepCeiling.toMinutes()} min"
        }
        require(shortBreak >= Duration.ofMinutes(5)) { "a short break of <5 min does not restore attention" }
        require(cyclesBeforeBigBreak in 2..4)
        require(focus >= Duration.ofMinutes(10) && focus <= Duration.ofMinutes(50))
        require(!bigBreak.isNegative)
    }

    fun capFor(kind: BlockKind): Duration = if (kind.deepWork) deepWorkCap else shallowWorkCap
}

enum class RhythmPhase { IDLE, FOCUS, SHORT_BREAK, BIG_BREAK, BLOCK_ENDED }

data class BlockRuntime(
    val blockId: String,
    val kind: BlockKind,
    val startedAt: Instant,
    val energy: Energy? = null,
    /** Lets the enforcer fire the coffee prompt exactly once per day. */
    val isFirstDeepBlockOfDay: Boolean = false,
)

sealed interface RhythmEvent {
    val at: Instant

    data class FocusStarted(override val at: Instant, val cycle: Int, val plannedEnd: Instant) : RhythmEvent

    /** Optional suggestion only: focus keeps running and continuing is never penalised. */
    data class ShortBreakSuggested(override val at: Instant, val minutes: Int) : RhythmEvent

    /** Optional suggestion only: focus keeps running and continuing is never penalised. */
    data class BigBreakSuggested(override val at: Instant, val minutes: Int) : RhythmEvent
    data class EyeRuleDue(override val at: Instant, val seconds: Int, val feet: Int) : RhythmEvent
    data class PostureCheckDue(override val at: Instant) : RhythmEvent
    data class CoffeeReminderDue(override val at: Instant) : RhythmEvent
    data class BlockCapReached(override val at: Instant, val focusTotal: Duration) : RhythmEvent
    data class BlockClosed(override val at: Instant, val reason: CloseReason) : RhythmEvent
}

enum class CloseReason { CAP_REACHED, TARGET_REACHED, USER_ENDED, INTEGRITY_GAP }

data class RhythmSnapshot(
    val phase: RhythmPhase,
    val blockId: String?,
    val blockKind: BlockKind?,
    val phaseEndsAt: Instant?,
    val phaseRemaining: Duration,
    val cycle: Int,
    val focusTotal: Duration,
    val cap: Duration,
    val capRemaining: Duration,
    val cyclesUntilBigBreak: Int,
    val postureDueAt: Instant?,
    val canStartNewDeepBlock: Boolean,
    val recoveryEndsAt: Instant?,
)

/**
 * The enforcer. Create one per app process (wrapped by a foreground service in the
 * Android layer) and feed it [tick] from a 1-second coroutine loop.
 *
 * Work is never interrupted by a forced break: when a cycle boundary arrives the
 * enforcer only emits a suggestion event and keeps the focus clock running until
 * the cap. The only way out of a block early is [endBlockEarly] with an explicit
 * reason, which is recorded so the user can see his own pattern later.
 */
class RhythmEnforcer(
    val policy: RhythmPolicy = RhythmPolicy(),
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private var block: BlockRuntime? = null
    private var phase: RhythmPhase = RhythmPhase.IDLE
    private var phaseEndsAt: Instant? = null
    private var focusStart: Instant? = null
    private var focusAccumulated: Duration = Duration.ZERO
    private var completedCycles: Int = 0
    private var nextPostureAt: Instant? = null
    private var lastTickAt: Instant? = null
    private var capAt: Instant? = null
    private var lastCap: Duration = Duration.ZERO
    private var recoveryEndsAt: Instant? = null
    private var coffeeDoneToday: Boolean = false
    private val outbox = ArrayDeque<RhythmEvent>()

    // ---------------------------------------------------------------- public API

    fun startBlock(runtime: BlockRuntime): RhythmSnapshot {
        require(block == null) { "block already running: ${block?.blockId}" }
        if (runtime.kind.deepWork) {
            val until = recoveryEndsAt
            require(until == null || !runtime.startedAt.isBefore(until)) {
                "recovery break not finished (until $until) — deep work cannot restart yet"
            }
        }
        block = runtime
        lastCap = policy.capFor(runtime.kind)
        capAt = runtime.startedAt.plus(lastCap)
        completedCycles = 0
        focusAccumulated = Duration.ZERO
        lastTickAt = runtime.startedAt
        beginFocus(runtime.startedAt)
        return snapshot(runtime.startedAt)
    }

    /**
     * Advance the machine to [now]. Idempotent: calling it twice with the same
     * instant changes nothing. Safe to call from a 1 Hz loop.
     */
    fun tick(now: Instant = clock.instant()): RhythmSnapshot {
        if (block == null) return snapshot(now)
        lastTickAt = now

        // Replay every transition that should already have happened, exactly at its
        // scheduled instant, so cycles stay aligned to wall clock rather than to the
        // tick that happened to fire.
        var guard = 0
        while (guard++ < 200) {
            val boundary = phaseEndsAt ?: break
            if (now.isBefore(boundary)) break
            advanceAt(boundary)
            if (block == null) break
        }

        // Posture reminders (can be overdue by more than one interval).
        if (policy.postureReminderEnabled && phase == RhythmPhase.FOCUS) {
            var due = nextPostureAt
            while (due != null && !now.isBefore(due)) {
                outbox.add(RhythmEvent.PostureCheckDue(due))
                due = due.plus(policy.postureEvery)
            }
            nextPostureAt = due
        }

        // Hard cap: even if a custom block was created longer than the cap, the
        // enforcer stops the session at the cap.
        val cap = capAt
        if (cap != null && !now.isBefore(cap) && phase == RhythmPhase.FOCUS) {
            focusAccumulated = focusAccumulated.plus(focusElapsed(cap))
            outbox.add(RhythmEvent.BlockCapReached(cap, focusAccumulated))
            closeBlock(cap, CloseReason.CAP_REACHED)
        }
        return snapshot(now)
    }

    /**
     * Call this when the process was *not* running (foreground service restarted,
     * app killed, device rebooted). A wall-clock gap inside a block is an honesty
     * problem, not a timing detail, so the block is closed instead of silently
     * resumed. Ordinary [tick] jumps are NOT treated this way — tick cadence is an
     * implementation detail of the service.
     */
    fun resumeAfterSuspension(now: Instant = clock.instant()): RhythmSnapshot {
        val previous = lastTickAt
        if (block != null && previous != null && Duration.between(previous, now) > policy.gapTolerance) {
            focusAccumulated = focusAccumulated.plus(focusElapsed(previous))
            closeBlock(now, CloseReason.INTEGRITY_GAP)
            return snapshot(now)
        }
        return tick(now)
    }

    /** The only legitimate early exit. Records the reason; starts the recovery window. */
    fun endBlockEarly(now: Instant = clock.instant()): RhythmSnapshot {
        if (block == null) return snapshot(now)
        focusAccumulated = focusAccumulated.plus(focusElapsed(minOf(now, capAt ?: now)))
        closeBlock(now, CloseReason.USER_ENDED)
        return snapshot(now)
    }

    /**
     * Closes the block because an explicit focus target was reached (see [FocusMode]).
     * This is a completion, not an early exit: no override is recorded. It is only
     * valid in a `FOCUS` phase (use [FocusMode.targetReached] after a [tick]); breaks
     * are optional suggestions, so the target can be reached without waiting.
     */
    fun completeAtTarget(now: Instant = clock.instant()): RhythmSnapshot {
        if (block == null) return snapshot(now)
        require(phase == RhythmPhase.FOCUS) { "focus target can only complete during a FOCUS phase" }
        focusAccumulated = focusAccumulated.plus(focusElapsed(minOf(now, capAt ?: now)))
        closeBlock(now, CloseReason.TARGET_REACHED)
        return snapshot(now)
    }

    fun canStartNewDeepBlock(now: Instant = clock.instant()): Boolean {
        val until = recoveryEndsAt ?: return true
        return !now.isBefore(until)
    }

    /** Consume queued events (notifications, UI prompts). Each event is delivered once. */
    fun drainEvents(): List<RhythmEvent> {
        if (outbox.isEmpty()) return emptyList()
        val list = outbox.toList()
        outbox.clear()
        return list
    }

    fun snapshot(now: Instant = clock.instant()): RhythmSnapshot {
        val runtime = block
        val endsAt = phaseEndsAt
        val remaining = when {
            phase == RhythmPhase.FOCUS && endsAt != null -> maxOf(Duration.ZERO, Duration.between(now, endsAt))
            phase == RhythmPhase.SHORT_BREAK || phase == RhythmPhase.BIG_BREAK ->
                endsAt?.let { maxOf(Duration.ZERO, Duration.between(now, it)) } ?: Duration.ZERO
            else -> Duration.ZERO
        }
        val focusNow = focusAccumulated.plus(focusElapsed(now))
        val cap = runtime?.let { policy.capFor(it.kind) } ?: lastCap
        val capLeft = runtime?.let { maxOf(Duration.ZERO, Duration.between(now, capAt!!)) } ?: Duration.ZERO
        return RhythmSnapshot(
            phase = phase,
            blockId = runtime?.blockId,
            blockKind = runtime?.kind,
            phaseEndsAt = endsAt,
            phaseRemaining = remaining,
            cycle = completedCycles + if (phase == RhythmPhase.FOCUS) 1 else 0,
            focusTotal = focusNow,
            cap = cap,
            capRemaining = capLeft,
            cyclesUntilBigBreak = policy.cyclesBeforeBigBreak - (completedCycles % policy.cyclesBeforeBigBreak),
            postureDueAt = nextPostureAt,
            canStartNewDeepBlock = canStartNewDeepBlock(now),
            recoveryEndsAt = recoveryEndsAt,
        )
    }

    // --------------------------------------------------------------- transitions

    private fun beginFocus(at: Instant) {
        val runtime = block ?: return
        val cap = capAt!!
        if (!at.isBefore(cap)) {
            outbox.add(RhythmEvent.BlockCapReached(at, focusAccumulated))
            closeBlock(at, CloseReason.CAP_REACHED)
            return
        }
        phase = RhythmPhase.FOCUS
        focusStart = at
        val plannedEnd = minOf(at.plus(policy.focus), cap)
        phaseEndsAt = plannedEnd
        nextPostureAt = minOf(at.plus(policy.postureEvery), plannedEnd)
        outbox.add(RhythmEvent.FocusStarted(at, cycle = completedCycles + 1, plannedEnd = plannedEnd))
        val withinCoffeeWindow = policy.coffeeCutoffTime?.let { cutoff ->
            !at.atZone(policy.timeZone).toLocalTime().isAfter(cutoff)
        } ?: true
        if (runtime.kind.deepWork && runtime.isFirstDeepBlockOfDay &&
            policy.coffeeReminderEnabled && !coffeeDoneToday && withinCoffeeWindow
        ) {
            coffeeDoneToday = true
            outbox.add(RhythmEvent.CoffeeReminderDue(at))
        }
    }

    private fun advanceAt(boundary: Instant) {
        if (block == null) return
        if (phase != RhythmPhase.FOCUS) return
        val cap = capAt!!
        focusAccumulated = focusAccumulated.plus(focusElapsed(boundary))
        if (!boundary.isBefore(cap)) {
            outbox.add(RhythmEvent.BlockCapReached(cap, focusAccumulated))
            closeBlock(cap, CloseReason.CAP_REACHED)
            return
        }
        completedCycles++
        val big = completedCycles % policy.cyclesBeforeBigBreak == 0
        val suggestedMinutes = (if (big) policy.bigBreak else policy.shortBreak).toMinutes().toInt()
        outbox.add(
            if (big) RhythmEvent.BigBreakSuggested(boundary, suggestedMinutes)
            else RhythmEvent.ShortBreakSuggested(boundary, suggestedMinutes),
        )
        outbox.add(
            RhythmEvent.EyeRuleDue(boundary, policy.eyeRuleSeconds, policy.eyeRuleDistanceFeet),
        )
        // A break is only a suggestion. Focus keeps running straight through the
        // boundary until the cap; continuing to work is never penalised.
        focusStart = boundary
        phaseEndsAt = minOf(boundary.plus(policy.focus), cap)
    }

    private fun closeBlock(at: Instant, reason: CloseReason) {
        focusStart = null
        phase = RhythmPhase.BLOCK_ENDED
        phaseEndsAt = null
        nextPostureAt = null
        recoveryEndsAt = at.plus(policy.recoveryAfterBlock)
        block = null
        outbox.add(RhythmEvent.BlockClosed(at, reason))
    }

    private fun focusElapsed(now: Instant): Duration {
        if (phase != RhythmPhase.FOCUS) return Duration.ZERO
        val start = focusStart ?: return Duration.ZERO
        val end = minOf(now, phaseEndsAt ?: now)
        return if (end.isAfter(start)) Duration.between(start, end) else Duration.ZERO
    }
}
