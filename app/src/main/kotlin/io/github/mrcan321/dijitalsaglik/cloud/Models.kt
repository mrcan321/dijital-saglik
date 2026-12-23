package io.github.mrcan321.dijitalsaglik.cloud

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.Timestamp
import io.github.mrcan321.dijitalsaglik.core.Bonus
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.InstantBlock
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.InternetCut
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.RingCommand
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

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
    val ack: Ack,
    val consent: Int,
)

/** Telefonun aldığı ve uyguladığı komutların kimlikleri. Yönetici komutun ulaşıp ulaşmadığını buradan görür. */
data class Ack(
    val lock: String? = null,
    val ring: String? = null,
    /** Çalma, telefonda susturuldu veya süresi doldu. */
    val ringStopped: String? = null,
    /** İnternetsiz açma koduyla açılmış kilit. */
    val opened: String? = null,
    /** Süren acil durum çağrısı. */
    val sos: String? = null,
    val sosAtMillis: Long? = null,
    /** Uygulanmakta olan internet kesintisi. */
    val internetCut: String? = null,
    /** Yetişkin filtresi çalışıyor mu? `null`: istenmiyor. */
    val filterWorks: Boolean? = null,
    /** Bildirim sessizliği ve renksiz ekran için gereken erişim açık mı? `null`: gerekmiyor. */
    val modesWork: Boolean? = null,
)

data class Message(val id: String, val fromManager: Boolean, val text: String, val atMillis: Long)

enum class EventType {
    /** ADB çıkış komutu çalıştırıldı. */
    ADB_RELEASE,

    /** Yönetici denetimi bitirdi. */
    MANAGER_RELEASE,

    /** Device Owner yetkisi uygulamanın haberi olmadan kalktı (acil çıkış komutu). */
    PROTECTION_LOST,

    /** Kullanım erişimi kapatıldı, süre ölçülemiyor. */
    USAGE_ACCESS_OFF,

    /** İnternetsiz açma kodu kullanıldı. */
    CODE_USED,

    /** Ayrıntı: yerin adı. */
    PLACE_ENTER,
    PLACE_EXIT,

    /** Acil durum düğmesi. Ayrıntı: çağrının kimliği. */
    SOS,
    SOS_ENDED,
    BATTERY_LOW,
    SIM_CHANGED,
    SHUTDOWN,
}

data class DeviceEvent(val id: String, val type: EventType, val atMillis: Long, val detail: String)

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
    ack = (get("ack") as? Map<*, *>).orEmpty().let {
        Ack(
            it["lock"] as? String, it["ring"] as? String, it["ringStopped"] as? String, it["opened"] as? String,
            it["sos"] as? String, (it["sosAtMillis"] as? Number)?.toLong(),
            it["internetCut"] as? String, it["filterWorks"] as? Boolean, it["modesWork"] as? Boolean,
        )
    },
    consent = getLong("consent")?.toInt() ?: 0,
)

internal fun Ack.toMap() = mapOf(
    "lock" to lock, "ring" to ring, "ringStopped" to ringStopped, "opened" to opened, "sos" to sos, "sosAtMillis" to sosAtMillis,
    "internetCut" to internetCut, "filterWorks" to filterWorks, "modesWork" to modesWork,
)

/** @param jpeg silinmiş veya hiç gelmemişse `null` */
class PhotoDoc(val jpeg: ByteArray?)

internal val BLOCKS = ListSerializer(InstantBlock.serializer())

/** Okunamayan komut yok sayılır; bozuk bir kayıt yüzünden telefon kilitli kalmaz. */
internal fun DocumentSnapshot.toControl() = RemoteControl(
    lock = runCatching {
        (get("lock") as? Map<*, *>)?.let {
            InstantLock(
                id = it["id"] as String,
                sentAtMillis = (it["sentAtMillis"] as Number).toLong(),
                startsAtMillis = (it["startsAtMillis"] as Number).toLong(),
                untilMillis = (it["untilMillis"] as Number?)?.toLong(),
                note = it["note"] as? String ?: "",
            )
        }
    }.getOrNull(),
    blocks = getString("blocks")?.let { runCatching { CoreJson.decodeFromString(BLOCKS, it) }.getOrNull() }.orEmpty(),
    ring = toCommand("ring"),
    locate = toCommand("locate"),
    sosSeen = getString("sosSeen"),
    internetCut = runCatching {
        (get("internetCut") as? Map<*, *>)?.let {
            InternetCut(it["id"] as String, (it["sentAtMillis"] as Number).toLong(), (it["untilMillis"] as Number?)?.toLong())
        }
    }.getOrNull(),
)

private fun DocumentSnapshot.toCommand(field: String): RingCommand? = runCatching {
    (get(field) as? Map<*, *>)?.let { RingCommand(it["id"] as String, (it["sentAtMillis"] as Number).toLong()) }
}.getOrNull()

internal fun RingCommand.toMap() = mapOf("id" to id, "sentAtMillis" to sentAtMillis)

internal fun InternetCut.toMap() = mapOf("id" to id, "sentAtMillis" to sentAtMillis, "untilMillis" to untilMillis)

internal fun InstantLock.toMap() = mapOf(
    "id" to id,
    "sentAtMillis" to sentAtMillis,
    "startsAtMillis" to startsAtMillis,
    "untilMillis" to untilMillis,
    "note" to note,
)

internal fun DocumentSnapshot.toBonus(): Bonus? = runCatching {
    Bonus(
        id = id,
        target = TimeTarget(TargetType.valueOf(getString("targetType")!!), getString("targetId").orEmpty()),
        minutes = getLong("minutes")!!.toInt(),
        givenAtMillis = estimatedMillis("at")!!,
        label = getString("label").orEmpty(),
        note = getString("note").orEmpty(),
    )
}.getOrNull()

internal fun DocumentSnapshot.toMessage(): Message? = runCatching {
    Message(id, getString("from") == "manager", getString("text")!!, estimatedMillis("at")!!)
}.getOrNull()

internal fun DocumentSnapshot.toEvent(): DeviceEvent? {
    val type = runCatching { EventType.valueOf(getString("type").orEmpty()) }.getOrNull() ?: return null
    return DeviceEvent(id, type, getLong("at") ?: return null, getString("detail").orEmpty())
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
        requestedOpenings = getLong("requestedOpenings")?.toInt(),
        proposedPolicy = getString("proposedPolicy"),
        packageName = getString("packageName"),
        ruleId = getString("ruleId"),
        grantedMinutes = getLong("grantedMinutes")?.toInt(),
        grantedOpenings = getLong("grantedOpenings")?.toInt(),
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
    "requestedOpenings" to requestedOpenings,
    "proposedPolicy" to proposedPolicy,
    "packageName" to packageName,
    "ruleId" to ruleId,
    "grantedMinutes" to null,
    "grantedOpenings" to null,
    "decidedAt" to null,
    "autoGrantedAt" to null,
)

internal val now: FieldValue get() = FieldValue.serverTimestamp()

/** Sunucuya henüz ulaşmamış zaman damgasını da tahminiyle okur. */
private fun DocumentSnapshot.estimatedMillis(field: String): Long? =
    (get(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) as? Timestamp)?.toDate()?.time
