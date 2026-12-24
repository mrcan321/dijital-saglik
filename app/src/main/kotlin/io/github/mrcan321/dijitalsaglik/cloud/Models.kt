package io.github.mrcan321.dijitalsaglik.cloud

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.Timestamp
import io.github.mrcan321.dijitalsaglik.core.Bonus
import io.github.mrcan321.dijitalsaglik.core.Change
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.Deputy
import io.github.mrcan321.dijitalsaglik.core.InstantBlock
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.InternetCut
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_DAY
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
    /** Aynı kişinin diğer cihazları: kimlik ve ad. */
    val siblings: Map<String, String> = emptyMap(),
    val deputies: List<Deputy> = emptyList(),
    /** Bu telefona bakan kişinin yetkisi; [seenBy] doldurur. */
    val access: Access = Access(isOwner = false, name = "", powers = emptySet()),
    /** Kurallar bu cihazlara birlikte yazılır: kendisi ve aynı kişinin diğer cihazları. */
    val rulesGroup: List<String> = listOf(id),
    /** Kilit gibi komutlar bunlara birlikte gider; koruması kalkmış cihazlar yoktur. */
    val commandGroup: List<String> = listOf(id),
) {
    fun can(power: Power): Boolean = power in access.powers

    /** Denetim bitti mi? Bitirme isteğine bir gündür cevap vermeyen telefon da (kaybolmuş, sıfırlanmış) bitmiş sayılır. */
    fun hasEnded(nowMillis: Long): Boolean =
        protection == "released" || (releaseRequested && lastSeenMillis != null && nowMillis - lastSeenMillis > MILLIS_PER_DAY)
}

/** Yöneticinin kendisi veya geçici vekili. [name], o telefonda bilinen adıdır ve değişiklik geçmişine yazılır. */
data class Access(val isOwner: Boolean, val name: String, val powers: Set<Power>, val untilMillis: Long? = null)

/** [uid] kimliğinin görebildiği telefonlar, yetkisi ve birlikte yönetilen cihazlarla. */
internal fun List<DeviceDoc>.seenBy(uid: String, nowMillis: Long): List<DeviceDoc> {
    val seen = mapNotNull { device ->
        val deputy = device.deputies.firstOrNull { it.uid == uid && it.isActive(nowMillis) }
        when {
            device.managerUid == uid -> device.copy(access = Access(true, device.managerName.orEmpty(), Power.entries.toSet()))
            deputy != null -> device.copy(access = Access(false, deputy.name, deputy.powers, deputy.untilMillis))
            else -> null
        }
    }
    return seen.map { device ->
        // Vekil, kişinin yalnızca yetkili olduğu cihazlarına dokunur.
        val family = seen.filter { it.id in device.siblings && it.access.copy(untilMillis = null) == device.access.copy(untilMillis = null) }
        device.copy(
            rulesGroup = listOf(device.id) + family.map { it.id },
            commandGroup = listOf(device.id) + family.filter { it.protection != "released" }.map { it.id },
        )
    }.sortedBy { it.name }
}

/** Telefonun aldığı ve uyguladığı komutların kimlikleri. Yönetici komutun ulaşıp ulaşmadığını buradan görür. */
data class Ack(
    val lock: String? = null,
    val ring: String? = null,
    /** Çalma, telefonda susturuldu veya süresi doldu. */
    val ringStopped: String? = null,
    /** Kodla açılmış kilit ve denetim kalkmadan önce verilmiş komutlar; telefonda artık geçerli değiller. */
    val opened: Set<String> = emptySet(),
    /** Süren acil durum çağrısı. */
    val sos: String? = null,
    val sosAtMillis: Long? = null,
    /** Uygulanmakta olan internet kesintisi. */
    val internetCut: String? = null,
    /** Yetişkin filtresi çalışıyor mu? `null`: istenmiyor. */
    val filterWorks: Boolean? = null,
    /** Bildirim sessizliği ve renksiz ekran için gereken erişim açık mı? `null`: gerekmiyor. */
    val modesWork: Boolean? = null,
    /** Play sürümünde kapalı uygulamaları kilitleyen erişilebilirlik izni açık mı? `null`: gerekmiyor. */
    val lockWorks: Boolean? = null,
    /** Konum açıkken telefonda konum izni verilmiş mi? `null`: gerekmiyor. */
    val locationWorks: Boolean? = null,
    /** Play sürümünde telefonun saati kendiliğinden ayarlanıyor mu? `null`: kişi saati zaten değiştiremez. */
    val clockWorks: Boolean? = null,
    /** Play sürümünde Gizli Alan gibi, kuralların işlemediği ikinci bir alan var mı? `null`: olamaz. */
    val otherProfile: Boolean? = null,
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

    /** Play sürümünde erişilebilirlik izni kapatıldı, uygulamalar kilitlenemiyor. */
    LOCK_ACCESS_OFF,

    /** Play sürümünde telefonun saati elle ayarlandı, uygulamalar kapandı. */
    CLOCK_CHANGED,

    /** Play sürümünde telefonda Gizli Alan, iş profili veya kopya uygulama açıldı. */
    OTHER_PROFILE,

    /** Telefonda başka bir kullanıcıya geçildi. */
    USER_SWITCHED,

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
            it["lock"] as? String, it["ring"] as? String, it["ringStopped"] as? String,
            (it["opened"] as? List<*>).orEmpty().mapTo(LinkedHashSet()) { id -> "$id" },
            it["sos"] as? String, (it["sosAtMillis"] as? Number)?.toLong(),
            it["internetCut"] as? String, it["filterWorks"] as? Boolean, it["modesWork"] as? Boolean,
            it["lockWorks"] as? Boolean, it["locationWorks"] as? Boolean, it["clockWorks"] as? Boolean, it["otherProfile"] as? Boolean,
        )
    },
    consent = getLong("consent")?.toInt() ?: 0,
    siblings = (get("siblings") as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to "${it.value}" },
    deputies = (get("deputies") as? Map<*, *>).orEmpty().entries.mapNotNull { (uid, value) ->
        runCatching {
            val fields = value as Map<*, *>
            Deputy("$uid", fields["name"] as String, fields["can"].toPowers(), (fields["until"] as Timestamp).toDate().time)
        }.getOrNull()
    }.sortedBy { it.name },
)

/** Bu sürümün tanımadığı yetkiler yok sayılır. */
internal fun Any?.toPowers(): Set<Power> =
    (this as? List<*>).orEmpty().mapNotNullTo(LinkedHashSet()) { name -> Power.entries.firstOrNull { it.name == name } }

internal fun Ack.toMap() = mapOf(
    "lock" to lock, "ring" to ring, "ringStopped" to ringStopped, "opened" to opened.toList(), "sos" to sos, "sosAtMillis" to sosAtMillis,
    "internetCut" to internetCut, "filterWorks" to filterWorks, "modesWork" to modesWork,
    "lockWorks" to lockWorks, "locationWorks" to locationWorks, "clockWorks" to clockWorks, "otherProfile" to otherProfile,
)

/** @param jpeg silinmiş veya hiç gelmemişse `null` */
class PhotoDoc(val jpeg: ByteArray?)

internal val BLOCKS = ListSerializer(InstantBlock.serializer())

internal fun DocumentSnapshot.toControl(): RemoteControl = remoteControl(data.orEmpty())

/** Okunamayan komut yok sayılır; bozuk bir kayıt yüzünden telefon kilitli kalmaz, diğer komutlar da kaybolmaz. */
internal fun remoteControl(fields: Map<String, Any?>) = RemoteControl(
    lock = fields.command("lock") {
        InstantLock(
            id = it["id"] as String,
            sentAtMillis = (it["sentAtMillis"] as Number).toLong(),
            startsAtMillis = (it["startsAtMillis"] as Number).toLong(),
            untilMillis = (it["untilMillis"] as Number?)?.toLong(),
            note = it["note"] as? String ?: "",
            by = it["by"] as? String ?: "",
        )
    },
    blocks = runCatching { CoreJson.decodeFromString(BLOCKS, fields["blocks"] as String) }.getOrNull().orEmpty(),
    ring = fields.command("ring", ::ringCommand),
    locate = fields.command("locate", ::ringCommand),
    sosSeen = fields["sosSeen"] as? String,
    internetCut = fields.command("internetCut") {
        InternetCut(
            it["id"] as String, (it["sentAtMillis"] as Number).toLong(), (it["untilMillis"] as Number?)?.toLong(), it["by"] as? String ?: "",
        )
    },
)

private fun ringCommand(fields: Map<*, *>) = RingCommand(fields["id"] as String, (fields["sentAtMillis"] as Number).toLong())

private fun <T> Map<String, Any?>.command(field: String, read: (Map<*, *>) -> T): T? =
    runCatching { (get(field) as? Map<*, *>)?.let(read) }.getOrNull()

internal fun RingCommand.toMap() = mapOf("id" to id, "sentAtMillis" to sentAtMillis)

internal fun InternetCut.toMap() = mapOf("id" to id, "sentAtMillis" to sentAtMillis, "untilMillis" to untilMillis, "by" to by)

internal fun InstantLock.toMap() = mapOf(
    "id" to id,
    "sentAtMillis" to sentAtMillis,
    "startsAtMillis" to startsAtMillis,
    "untilMillis" to untilMillis,
    "note" to note,
    "by" to by,
)

internal fun DocumentSnapshot.toBonus(): Bonus? = runCatching {
    Bonus(
        id = id,
        target = TimeTarget(TargetType.valueOf(getString("targetType")!!), getString("targetId").orEmpty()),
        minutes = getLong("minutes")!!.toInt(),
        givenAtMillis = estimatedMillis("at")!!,
        label = getString("label").orEmpty(),
        note = getString("note").orEmpty(),
        by = getString("by").orEmpty(),
    )
}.getOrNull()

internal fun DocumentSnapshot.toChange(): Change? = runCatching {
    Change(
        id = id,
        byName = getString("byName").orEmpty(),
        title = getString("title")!!,
        lines = (get("lines") as? List<*>).orEmpty().map { "$it" },
        before = getString("before"),
        atMillis = estimatedMillis("at")!!,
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
        decidedBy = getString("decidedBy").orEmpty(),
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
