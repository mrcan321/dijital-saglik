package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant

/**
 * Yönetici cevap vermediyse günde bir kez [AUTO_GRANT_MINUTES] dakika açılır. Şu an açılması gereken
 * isteği döner. Saat kilidi, anlık kilit veya mola sürerken açılmaz; kilit aynı gün içinde biterse sıra yeniden gelir.
 */
fun autoGrantCandidate(
    now: Instant,
    evaluation: Evaluation,
    requests: List<SupervisionRequest>,
    /** Telefonda ayrıca saklanan son otomatik açılış günü ([UsageDay.key]). */
    lastAutoGrantDay: String?,
): SupervisionRequest? {
    val day = evaluation.day
    if (lastAutoGrantDay == day.key) return null
    if (requests.any { r -> r.autoGrantedAtMillis?.let { Instant.ofEpochMilli(it) in day } == true }) return null

    val waitMillis = evaluation.policy.noAnswerWaitMinutes * MILLIS_PER_MINUTE
    return requests
        .filter {
            it.kind.isExtra && it.status == RequestStatus.PENDING && it.target != null &&
                Instant.ofEpochMilli(it.createdAtMillis) in day &&
                now.toEpochMilli() - it.createdAtMillis >= waitMillis
        }
        .sortedBy { it.createdAtMillis }
        .firstOrNull { !isLocked(it.target!!, evaluation.policy, evaluation) }
}

private fun isLocked(target: TimeTarget, policy: Policy, evaluation: Evaluation): Boolean =
    evaluation.lockActive || evaluation.breakUntil != null ||
        (target.type == TargetType.APP && evaluation.decisions[target.id]?.reasons.orEmpty().any { it is BlockReason.OutsideHours }) ||
        evaluation.activeBlocks.any { block ->
            block.target == target || (block.target.type == TargetType.GROUP && target.type == TargetType.APP &&
                target.id in policy.group(block.target.id)?.packages.orEmpty())
        } ||
        isWindowLocked(target, policy, evaluation) ||
        isPlaceLocked(target, policy, evaluation)

private fun isPlaceLocked(target: TimeTarget, policy: Policy, evaluation: Evaluation): Boolean = evaluation.activePlaces.any { place ->
    place.lockPhone || when (target.type) {
        TargetType.APP -> target.id in place.closedApps || place.closedGroups.any { target.id in policy.group(it)?.packages.orEmpty() }
        TargetType.GROUP -> target.id in place.closedGroups
        TargetType.DEVICE -> false
    }
}

private fun isWindowLocked(target: TimeTarget, policy: Policy, evaluation: Evaluation): Boolean =
    evaluation.activeWindows.any { (window, _) ->
        window.wholePhone || when (target.type) {
            TargetType.APP -> window.groupIds.any { target.id in policy.group(it)?.packages.orEmpty() }
            TargetType.GROUP -> target.id in window.groupIds
            TargetType.DEVICE -> false
        }
    }
