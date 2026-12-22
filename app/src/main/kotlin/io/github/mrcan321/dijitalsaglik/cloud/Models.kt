package io.github.mrcan321.dijitalsaglik.cloud

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.Timestamp
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import kotlinx.serialization.Serializable

/** `devices/{uid}` belgesi. */
data class DeviceDoc(
    val id: String,
    val name: String,
    val managerUid: String?,
    val managerName: String?,
    /** setup: eşleşti, koruma henüz başlamadı. active: kurallar işliyor. released: koruma kaldırıldı. */
    val protection: String,
    val lastSeenMillis: Long?,
    val usageAccess: Boolean,
    val releaseRequested: Boolean,
    val pairedAtMillis: Long?,
)

enum class EventType {
    /** ADB çıkış komutu çalıştırıldı. */
    ADB_RELEASE,

    /** Yönetici denetimi bitirdi. */
    MANAGER_RELEASE,

    /** Device Owner yetkisi uygulamanın haberi olmadan kalktı (acil çıkış komutu). */
    PROTECTION_LOST,

    /** Kullanım erişimi kapatıldı, süre ölçülemiyor. */
    USAGE_ACCESS_OFF,
}

data class DeviceEvent(val id: String, val type: EventType, val atMillis: Long)

/** Bir günün uygulama bazında süreleri; yöneticinin gördüğü rapor. */
@Serializable
data class UsageReport(
    val day: String,
    val totalMillis: Long,
    val totalLimitMillis: Long? = null,
    val byPackage: Map<String, Long> = emptyMap(),
)

@Serializable
data class AppList(val apps: List<InstalledApp>)

internal fun DocumentSnapshot.toDevice() = DeviceDoc(
    id = id,
    name = getString("name") ?: "Telefon",
    managerUid = getString("managerUid"),
    managerName = getString("managerName"),
    protection = getString("protection") ?: "setup",
    lastSeenMillis = estimatedMillis("lastSeenAt"),
    usageAccess = getBoolean("usageAccess") ?: true,
    releaseRequested = get("releaseRequestedAt") != null,
    pairedAtMillis = estimatedMillis("pairedAt"),
)

internal fun DocumentSnapshot.toEvent(): DeviceEvent? {
    val type = runCatching { EventType.valueOf(getString("type").orEmpty()) }.getOrNull() ?: return null
    return DeviceEvent(id, type, getLong("at") ?: return null)
}

internal fun DocumentSnapshot.toRequest(): SupervisionRequest? = runCatching {
    SupervisionRequest(
        id = id,
        kind = RequestKind.valueOf(getString("kind")!!),
        status = RequestStatus.valueOf(getString("status")!!),
        createdAtMillis = getLong("createdAt")!!,
        reason = getString("reason").orEmpty(),
        label = getString("label").orEmpty(),
        target = getString("targetType")?.let { TimeTarget(TargetType.valueOf(it), getString("targetId").orEmpty()) },
        requestedMinutes = getLong("requestedMinutes")?.toInt(),
        proposedPolicy = getString("proposedPolicy"),
        packageName = getString("packageName"),
        grantedMinutes = getLong("grantedMinutes")?.toInt(),
        decidedAtMillis = estimatedMillis("decidedAt"),
        autoGrantedAtMillis = getLong("autoGrantedAt"),
    )
}.getOrNull()

internal fun SupervisionRequest.toMap(): Map<String, Any?> = mapOf(
    "kind" to kind.name,
    "status" to status.name,
    "createdAt" to createdAtMillis,
    "reason" to reason,
    "label" to label,
    "targetType" to target?.type?.name,
    "targetId" to target?.id,
    "requestedMinutes" to requestedMinutes,
    "proposedPolicy" to proposedPolicy,
    "packageName" to packageName,
    "grantedMinutes" to null,
    "decidedAt" to null,
    "autoGrantedAt" to null,
)

internal val now: FieldValue get() = FieldValue.serverTimestamp()

/** Sunucuya henüz ulaşmamış zaman damgasını da tahminiyle okur. */
private fun DocumentSnapshot.estimatedMillis(field: String): Long? =
    (get(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) as? Timestamp)?.toDate()?.time
