package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant

/**
 * Yönetici cevap vermediyse günde bir kez [AUTO_GRANT_MINUTES] dakika açılır. Şu an açılması gereken
 * isteği döner. Saat kilidi sürerken açılmaz; kilit aynı gün içinde biterse sıra yeniden gelir.
 */
fun autoGrantCandidate(
    now: Instant,
    policy: Policy,
    evaluation: Evaluation,
    requests: List<SupervisionRequest>,
    /** Telefonda ayrıca saklanan son otomatik açılış günü ([UsageDay.key]). */
    lastAutoGrantDay: String?,
): SupervisionRequest? {
    val day = evaluation.day
    if (lastAutoGrantDay == day.key) return null
    if (requests.any { r -> r.autoGrantedAtMillis?.let { Instant.ofEpochMilli(it) in day } == true }) return null

    val waitMillis = policy.noAnswerWaitMinutes * MILLIS_PER_MINUTE
    return requests
        .filter {
            it.kind == RequestKind.EXTRA_TIME && it.status == RequestStatus.PENDING && it.target != null &&
                Instant.ofEpochMilli(it.createdAtMillis) in day &&
                now.toEpochMilli() - it.createdAtMillis >= waitMillis
        }
        .sortedBy { it.createdAtMillis }
        .firstOrNull { !isWindowLocked(it.target!!, policy, evaluation) }
}

private fun isWindowLocked(target: TimeTarget, policy: Policy, evaluation: Evaluation): Boolean =
    evaluation.activeWindows.any { (window, _) ->
        window.wholePhone || when (target.type) {
            TargetType.APP -> window.groupIds.any { target.id in policy.group(it)?.packages.orEmpty() }
            TargetType.GROUP -> target.id in window.groupIds
            TargetType.DEVICE -> false
        }
    }
