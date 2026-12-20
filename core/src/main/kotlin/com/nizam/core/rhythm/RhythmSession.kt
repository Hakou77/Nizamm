package com.nizam.core.rhythm

import com.nizam.core.data.Ids
import com.nizam.core.data.OverrideEvent
import com.nizam.core.data.OverrideKind
import com.nizam.core.data.SessionRecord
import java.time.Instant

/**
 * Pure ledger for a finished rhythm block.
 *
 * The Android service only forwards what the enforcer emitted (events, the final
 * snapshot and the close reason). Deciding what becomes a [SessionRecord] or an
 * [OverrideEvent] lives here so the measurement loop is unit-tested on the JVM.
 *
 * Honesty rules:
 *  - focus seconds come from the enforcer's accumulated focus, never wall time;
 *  - an early exit is recorded as [OverrideKind.BLOCK_ENDED_EARLY];
 *  - a process-death gap is kept in `overrideReason` instead of being hidden;
 *  - breaks are optional suggestions, so new sessions record neither missed nor
 *    forced breaks (`breaksDue = 0`, `breaksTaken = 0`; legacy columns kept as-is).
 */
/** Optional, non-judgmental reasons stored inside [OverrideEvent.note] when ending early. */
enum class EarlyExitReason(val labelAr: String, val labelEn: String) {
    FOR_PRAYER("للصلاة", "For prayer"),
    EMERGENCY("طارئ", "Emergency"),
    WORK_DONE("اكتمل العمل", "Work done"),
    FATIGUE("إرهاق", "Fatigue"),
    NONE("بلا سبب", "No reason"),
}

object RhythmSession {

    const val REASON_USER_ENDED = "USER_ENDED"
    const val REASON_INTEGRITY_GAP = "INTEGRITY_GAP"

    fun exitNote(reason: EarlyExitReason?, contextLabel: String? = null): String {
        val cleanContext = contextLabel?.trim()?.takeIf { it.isNotEmpty() }
        if (reason == null) return cleanContext.orEmpty()
        return if (cleanContext == null) reason.labelAr else "${reason.labelAr} · $cleanContext"
    }

    fun parseExitReason(note: String): EarlyExitReason? {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return null
        return EarlyExitReason.entries.firstOrNull { reason ->
            trimmed == reason.labelAr || trimmed.startsWith("${reason.labelAr} · ")
        }
    }

    /** Groups `BLOCK_ENDED_EARLY` override notes into reason counts (legacy/blank -> NONE). */
    fun summarizeExitReasons(overrides: List<OverrideEvent>): Map<EarlyExitReason, Int> {
        val out = linkedMapOf<EarlyExitReason, Int>()
        overrides.filter { it.kind == OverrideKind.BLOCK_ENDED_EARLY }.forEach { event ->
            val reason = parseExitReason(event.note) ?: EarlyExitReason.NONE
            out[reason] = (out[reason] ?: 0) + 1
        }
        return out
    }

    /** Formats e.g. "2 للصلاة، 1 طارئ". Empty string when map is empty. */
    fun formatExitReasonSummary(reasons: Map<EarlyExitReason, Int>): String =
        EarlyExitReason.entries.mapNotNull { reason ->
            val count = reasons[reason] ?: return@mapNotNull null
            if (count <= 0) null else "$count ${reason.labelAr}"
        }.joinToString("، ")

    /**
     * Returns null only when the session has neither a task nor a label. A focus
     * session is always named by the user, so it is recorded even without a task;
     * an anonymous block timing stays unrecorded instead of being invented.
     */
    fun record(
        runtime: BlockRuntime,
        taskId: String?,
        snapshot: RhythmSnapshot,
        closeReason: CloseReason,
        events: List<RhythmEvent>,
        endedAt: Instant,
        label: String? = null,
        id: String = Ids.new(),
    ): SessionRecord? {
        val cleanLabel = label?.trim()?.takeIf { it.isNotEmpty() }
        if (taskId == null && cleanLabel == null) return null
        return SessionRecord(
            id = id,
            taskId = taskId,
            blockId = runtime.blockId,
            startedAt = runtime.startedAt,
            endedAt = endedAt,
            focusSeconds = snapshot.focusTotal.seconds.coerceAtLeast(0L),
            breaksDue = 0,
            breaksTaken = 0,
            overrideReason = when (closeReason) {
                CloseReason.USER_ENDED -> REASON_USER_ENDED
                CloseReason.INTEGRITY_GAP -> REASON_INTEGRITY_GAP
                CloseReason.CAP_REACHED, CloseReason.TARGET_REACHED -> null
            },
            label = cleanLabel,
        )
    }

    /** Only a deliberate early exit is an override; cap/integrity are recorded on the session itself. */
    fun overrideFor(
        closeReason: CloseReason,
        at: Instant,
        note: String = "",
        id: String = Ids.new(),
    ): OverrideEvent? = when (closeReason) {
        CloseReason.USER_ENDED -> OverrideEvent(
            id = id,
            kind = OverrideKind.BLOCK_ENDED_EARLY,
            at = at,
            note = note,
        )
        CloseReason.CAP_REACHED, CloseReason.TARGET_REACHED, CloseReason.INTEGRITY_GAP -> null
    }

    fun closeReasonOf(events: List<RhythmEvent>): CloseReason? =
        events.filterIsInstance<RhythmEvent.BlockClosed>().lastOrNull()?.reason
}
