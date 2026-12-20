package com.nizam.core.wird

import java.time.Instant
import java.time.LocalDate

/**
 * A snapshot of the four relations. Index credits once: a panel, a quota and a
 * week can read the same snapshot without repeatedly joining whole lists.
 * Commands return new snapshots; they do not write to storage.
 */
class WirdLedger(
    commitments: List<Wird> = emptyList(),
    pauses: List<WirdPause> = emptyList(),
    acts: List<WirdAct> = emptyList(),
    credits: List<WirdCredit> = emptyList(),
) {
    val commitments = commitments.toList()
    val pauses = pauses.toList()
    val acts = acts.toList()
    val credits = credits.toList()

    private val commitmentsById = this.commitments.associateBy { it.id }
    private val actsById = this.acts.associateBy { it.id }
    private val creditKeys = this.credits.map { it.actId to it.commitmentId }.toSet()
    private val creditsByAct = this.credits.groupBy { it.actId }
    private val pausesByCommitment = this.pauses.groupBy { it.commitmentId }

    init {
        require(commitmentsById.size == this.commitments.size) { "duplicate commitment id" }
        require(actsById.size == this.acts.size) { "duplicate act id" }
        require(this.pauses.distinctBy { it.id }.size == this.pauses.size) { "duplicate pause id" }
        val sessionIds = this.acts.mapNotNull { it.sessionId }
        require(sessionIds.toSet().size == sessionIds.size) { "duplicate act session id" }
        require(creditKeys.size == this.credits.size) { "duplicate act and commitment pair" }
        require(this.pauses.all { it.commitmentId in commitmentsById }) { "unknown paused commitment" }
        require(this.credits.all { it.actId in actsById && it.commitmentId in commitmentsById }) {
            "credit refers to an unknown act or commitment"
        }
    }

    private val signedByDay = this.credits.groupBy(
        keySelector = { it.commitmentId to actsById.getValue(it.actId).date },
        valueTransform = { actsById.getValue(it.actId) },
    )

    fun commitment(id: String): Wird? = commitmentsById[id]

    fun isPaused(commitmentId: String, date: LocalDate): Boolean =
        pausesByCommitment[commitmentId].orEmpty().any { date in it }

    fun signedActs(commitmentId: String, date: LocalDate): List<WirdAct> =
        signedByDay[commitmentId to date].orEmpty()

    fun intendedIds(actId: String): Set<String> =
        creditsByAct[actId].orEmpty().map { it.commitmentId }.toSet()

    /** A draft selection only. Opening a card never writes a credit. */
    fun initialSelection(openedWirdId: String?): Set<String> =
        if (openedWirdId != null && openedWirdId in commitmentsById) setOf(openedWirdId) else emptySet()

    fun record(act: WirdAct): WirdLedger {
        if (actsById[act.id] == act) return this
        return WirdLedger(commitments, pauses, acts + act, credits)
    }

    /** Repeated confirmation of the same pair keeps the original signature time. */
    fun sign(actId: String, commitmentId: String, intendedAt: Instant): WirdLedger {
        if ((actId to commitmentId) in creditKeys) return this
        val credit = WirdCredit(actId, commitmentId, intendedAt)
        return WirdLedger(commitments, pauses, acts, credits + credit)
    }

    fun withdraw(actId: String, commitmentId: String): WirdLedger {
        if ((actId to commitmentId) !in creditKeys) return this
        return WirdLedger(
            commitments, pauses, acts,
            credits.filterNot { it.actId == actId && it.commitmentId == commitmentId },
        )
    }

    /** Compute before cascading the links, in the same transaction as the deletion. */
    fun orphanedDeclarationsOnDelete(commitmentId: String): Set<String> =
        credits.asSequence()
            .filter { it.commitmentId == commitmentId }
            .map { it.actId }
            .filter { actsById.getValue(it).kind == WirdActKind.DECLARED && creditsByAct.getValue(it).size == 1 }
            .toSet()

    fun withoutCommitment(commitmentId: String): WirdLedger {
        if (commitmentId !in commitmentsById) return this
        val orphans = orphanedDeclarationsOnDelete(commitmentId)
        return WirdLedger(
            commitments.filterNot { it.id == commitmentId },
            pauses.filterNot { it.commitmentId == commitmentId },
            acts.filterNot { it.id in orphans },
            credits.filterNot { it.commitmentId == commitmentId },
        )
    }
}
