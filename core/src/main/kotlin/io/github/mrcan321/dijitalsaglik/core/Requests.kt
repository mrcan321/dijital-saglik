package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable

@Serializable
enum class TargetType { APP, GROUP, DEVICE }

/** Ek sürenin neye verildiği. [id] uygulama için paket adı, grup için grup kimliği, telefon için boştur. */
@Serializable
data class TimeTarget(val type: TargetType, val id: String = "")

@Serializable
enum class RequestKind { EXTRA_TIME, EXTRA_OPENINGS, RULE_PROPOSAL, APP_APPROVAL, TASK }

/** Bir gün için geçerli olan ve cevapsız kalınca [AUTO_GRANT_MINUTES] dakika açılan istekler. */
val RequestKind.isExtra: Boolean get() = this == RequestKind.EXTRA_TIME || this == RequestKind.EXTRA_OPENINGS

/** İsteği cevaplamak için geçici vekilde olması gereken yetki. Güvenlik kurallarında da aynısı geçer. */
val RequestKind.power: Power
    get() = if (this == RequestKind.RULE_PROPOSAL || this == RequestKind.APP_APPROVAL) Power.RULES else Power.REQUESTS

@Serializable
enum class RequestStatus { PENDING, APPROVED, DENIED, EXPIRED }

/** Denetlenen kişinin yöneticiye gönderdiği istek. */
@Serializable
data class SupervisionRequest(
    val id: String,
    val kind: RequestKind,
    val status: RequestStatus = RequestStatus.PENDING,
    val createdAtMillis: Long,
    /** Kişinin yazdığı sebep. */
    val reason: String = "",
    /** Yöneticiye gösterilecek ad ("Instagram", "Sosyal medya"). */
    val label: String = "",
    /** EXTRA_TIME ve EXTRA_OPENINGS: ne için istendiği. */
    val target: TimeTarget? = null,
    val requestedMinutes: Int? = null,
    val requestedOpenings: Int? = null,
    /** RULE_PROPOSAL: önerilen kuralların tamamı ([Policy.toJson]). */
    val proposedPolicy: String? = null,
    /** APP_APPROVAL: yeni yüklenen uygulama. */
    val packageName: String? = null,
    /** TASK: yapılan görev ([EarnRule.id]). Fotoğrafı isteğin kimliğiyle ayrıca saklanır. */
    val ruleId: String? = null,
    /** Yöneticinin verdiği süre; istenen süreden farklı olabilir. */
    val grantedMinutes: Int? = null,
    val grantedOpenings: Int? = null,
    val decidedAtMillis: Long? = null,
    /** Cevaplayanın adı. */
    val decidedBy: String = "",
    /** Cevap gelmediği için telefonun kendiliğinden süre açtığı an. İstek yine yöneticiyi bekler. */
    val autoGrantedAtMillis: Long? = null,
)

enum class GrantSource { MANAGER, AUTO, EARNED }

data class Grant(
    val id: String,
    val target: TimeTarget,
    val minutes: Int,
    val grantedAtMillis: Long,
    val source: GrantSource,
) {
    val millis: Long get() = minutes * MILLIS_PER_MINUTE
}

const val MILLIS_PER_MINUTE = 60_000L
const val MILLIS_PER_DAY = 24 * 60 * MILLIS_PER_MINUTE

/** [day] içinde verilmiş ek süreler. Süre, isteğin yapıldığı değil **onaylandığı** güne yazılır. */
fun List<SupervisionRequest>.grantsFor(day: UsageDay): List<Grant> = flatMap { request ->
    val target = request.target
    if (!request.kind.isExtra || target == null) return@flatMap emptyList()
    buildList {
        request.autoGrantedAtMillis?.let { at ->
            add(Grant("${request.id}#auto", target, AUTO_GRANT_MINUTES, at, GrantSource.AUTO))
        }
        val decidedAt = request.decidedAtMillis
        val minutes = request.grantedMinutes
        if (request.status == RequestStatus.APPROVED && decidedAt != null && minutes != null && minutes > 0) {
            add(Grant("${request.id}#manager", target, minutes, decidedAt, GrantSource.MANAGER))
        }
    }
}.filter { java.time.Instant.ofEpochMilli(it.grantedAtMillis) in day }

/** Önceki günden kalan, artık anlamı olmayan ek süre ve ek açma istekleri. */
fun List<SupervisionRequest>.staleExtras(day: UsageDay): List<SupervisionRequest> = filter {
    it.kind.isExtra && it.status == RequestStatus.PENDING &&
        it.createdAtMillis < day.start.toEpochMilli()
}

/** Yöneticiye sorulması gereken yeni uygulama mı? Deneme onayı biten uygulama yeniden sorulur, reddedilen sorulmaz. */
fun Policy.needsApprovalRequest(app: AppEntry, requests: List<SupervisionRequest>, nowMillis: Long): Boolean {
    if (isApproved(app, nowMillis)) return false
    val trialEnd = trialApps[app.packageName]
    return requests.none {
        it.kind == RequestKind.APP_APPROVAL && it.packageName == app.packageName &&
            (trialEnd == null || it.createdAtMillis >= trialEnd)
    }
}
