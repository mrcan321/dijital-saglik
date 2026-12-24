package io.github.mrcan321.dijitalsaglik.cloud

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.DayRoute
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.core.Bonus
import io.github.mrcan321.dijitalsaglik.core.Change
import io.github.mrcan321.dijitalsaglik.core.ChangeNote
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.Deputy
import io.github.mrcan321.dijitalsaglik.core.InstantBlock
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.InternetCut
import io.github.mrcan321.dijitalsaglik.core.LocationReport
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_DAY
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.RingCommand
import io.github.mrcan321.dijitalsaglik.core.RoutePoint
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.UsageReport
import io.github.mrcan321.dijitalsaglik.core.blocksNote
import io.github.mrcan321.dijitalsaglik.core.bonusNote
import io.github.mrcan321.dijitalsaglik.core.decisionNote
import io.github.mrcan321.dijitalsaglik.core.internetNote
import io.github.mrcan321.dijitalsaglik.core.isActive
import io.github.mrcan321.dijitalsaglik.core.lockNote
import io.github.mrcan321.dijitalsaglik.core.mergeReports
import io.github.mrcan321.dijitalsaglik.core.rulesNote
import io.github.mrcan321.dijitalsaglik.core.without
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import io.github.mrcan321.dijitalsaglik.ui.dateTime
import java.security.SecureRandom
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Kullanıcıya olduğu gibi gösterilebilecek hata. */
class CloudException(message: String) : Exception(message)

/** Yazılan kodun ne işe yaradığı. */
sealed interface CodeUse {
    /** Telefonun yöneticisi olundu. */
    data object Claimed : CodeUse

    /** [managerName] adlı yöneticinin [deviceIds] telefonlarına geçici vekil olundu. */
    data class Deputized(val deviceIds: Set<String>, val managerName: String) : CodeUse
}

/**
 * Firestore ile bütün konuşma. Her telefon anonim bir kimlikle (uid) giriş yapar ve kendi
 * `devices/{uid}` belgesini yazar. Kimin neyi yazabildiği `firebase/firestore.rules` içindedir.
 */
class Cloud(context: Context) {
    /** Projeye `google-services.json` konmadıysa false. */
    val available: Boolean = initialize(context)

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
    private val signInLock = Mutex()

    val uid: String? get() = if (available) auth.currentUser?.uid else null

    private fun initialize(context: Context): Boolean {
        val emulator = BuildConfig.FIREBASE_EMULATOR_HOST
        if (emulator.isNotEmpty() && FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-dijital-saglik")
                    .setApplicationId("1:1:android:1")
                    .setApiKey("demo")
                    .setGcmSenderId("1")
                    .build(),
            )
        }
        if (FirebaseApp.getApps(context).isEmpty()) return false
        installAppCheck() // Auth ve Firestore'dan önce
        if (emulator.isNotEmpty()) {
            FirebaseAuth.getInstance().useEmulator(emulator, 9099)
            FirebaseFirestore.getInstance().useEmulator(emulator, 8080)
        }
        return true
    }

    suspend fun signIn(): String {
        if (!available) throw CloudException("Firebase ayarı yok")
        return signInLock.withLock { auth.currentUser?.uid ?: auth.signInAnonymously().await().user!!.uid }
    }

    // --- Denetlenen telefon ---

    /**
     * Kısa ömürlü eşleşme kodu üretir. Kodu gören yönetici bu telefonu yönetmeye başlayabilir.
     * @param previous bir önceki kod; artık işe yaramaz
     */
    suspend fun createPairingCode(deviceName: String, consent: Int, previous: String?): String {
        val uid = signIn()
        previous?.let(::deletePairingCode)
        val ref = device(uid)
        if (ref.get(Source.SERVER).await().exists()) {
            ref.update(mapOf("name" to deviceName, "consent" to consent)).await()
        } else {
            ref.set(
                mapOf(
                    "name" to deviceName,
                    "managerUid" to null,
                    "managerName" to null,
                    "protection" to "setup",
                    "lastSeenAt" to now,
                    "appVersion" to BuildConfig.VERSION_CODE,
                    "usageAccess" to true,
                    "releaseRequestedAt" to null,
                    "consent" to consent,
                ),
            ).await()
        }
        val code = randomCode()
        db.document("pairings/$code")
            .set(mapOf("deviceUid" to uid, "deviceName" to deviceName, "createdAt" to now))
            .await()
        return code
    }

    fun deletePairingCode(code: String) = quietly { db.document("pairings/$code").delete() }

    /** Belge yoksa `null`. Boş önbellek de "yok" dediği için bu ancak sunucu doğrulayınca verilir. */
    fun ownDevice(uid: String): Flow<DeviceDoc?> = callbackFlow {
        val registration = device(uid).addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
            when {
                error != null -> close(error)
                doc == null -> Unit
                doc.exists() -> trySend(doc.toDevice())
                !doc.metadata.isFromCache -> trySend(null)
            }
        }
        awaitClose { registration.remove() }
    }.retryForever(denied = null).distinctUntilChanged()

    /** İnternet yoksa kuyrukta bekler, bağlantı gelince gider. */
    fun reportStatus(protection: String, usageAccess: Boolean) = quietly {
        device(it).update(
            mapOf(
                "protection" to protection,
                "usageAccess" to usageAccess,
                "appVersion" to BuildConfig.VERSION_CODE,
                "lastSeenAt" to now,
            ),
        )
    }

    /** Olayı yazar ve sunucuya ulaşmasını bekler. Beklemekten vazgeçilse bile kayıt kuyrukta kalır. */
    suspend fun reportEvent(type: EventType, protection: String? = null, detail: String = ""): Boolean {
        val uid = uid ?: return false
        val batch = db.batch()
        batch.set(
            device(uid).collection("events").document(),
            mapOf("type" to type.name, "at" to System.currentTimeMillis(), "detail" to detail),
        )
        if (protection != null) {
            batch.update(
                device(uid),
                mapOf("protection" to protection, "releaseRequestedAt" to null, "lastSeenAt" to now),
            )
        }
        batch.commit().await()
        return true
    }

    fun publishApps(apps: List<InstalledApp>) = quietly {
        appsRef(it).set(mapOf("json" to CoreJson.encodeToString(AppList.serializer(), AppList(apps)), "updatedAt" to now))
    }

    fun publishUsage(report: UsageReport) = quietly {
        device(it).collection("usage").document(report.day)
            .set(mapOf("json" to CoreJson.encodeToString(UsageReport.serializer(), report), "updatedAt" to now))
    }

    /** Kişi yeni özellikleri de anlatan metni kabul etti. */
    fun reportConsent(consent: Int) = quietly { device(it).update("consent", consent) }

    fun publishLocation(managerUid: String, report: LocationReport) = quietly {
        locationRef(it).set(locationMap(managerUid, CoreJson.encodeToString(LocationReport.serializer(), report)))
    }

    fun publishRoute(managerUid: String, route: DayRoute) = quietly {
        routes(it).document(route.day).set(locationMap(managerUid, CoreJson.encodeToString(DayRoute.serializer(), route)))
    }

    /** Görev isteği ve fotoğrafı birlikte gider. İnternet yoksa kuyrukta bekler. */
    fun sendTask(managerUid: String, request: SupervisionRequest, jpeg: ByteArray) = quietly {
        val batch = db.batch()
        batch.set(requestRef(it, request.id), request.toMap())
        batch.set(photoRef(it, request.id), mapOf("managerUid" to managerUid, "jpeg" to Blob.fromBytes(jpeg), "at" to now))
        batch.commit()
    }

    fun withdrawTask(requestId: String) = quietly {
        val batch = db.batch()
        batch.update(requestRef(it, requestId), "status", RequestStatus.EXPIRED.name)
        batch.delete(photoRef(it, requestId))
        batch.commit()
    }

    /** Yönetici değişti: konumlar ve cevaplanmamış görev fotoğrafları silinir. */
    suspend fun deletePrivateData(managerUid: String?) {
        deleteLocations(keepFrom = null)
        val root = device(uid ?: return)
        deleteAll(root.collection("photos"))
        for (name in listOf("messages", "changes")) deleteAll(root.collection(name).whereNotEqualTo("managerUid", managerUid ?: ""))
    }

    /** Denetlenen telefon, sunucudaki [RECORD_DAYS] günden eski kayıtlarını siler. */
    suspend fun deleteOldRecords() {
        val root = device(uid ?: return)
        // Telefonun saati biraz ileri olabilir; sunucu erken silmeyi reddeder.
        val oldest = System.currentTimeMillis() - RECORD_DAYS * MILLIS_PER_DAY - 3_600_000L
        val oldestDate = Timestamp(Date(oldest))
        deleteAll(root.collection("usage").whereLessThan("updatedAt", oldestDate).limit(100))
        deleteAll(root.collection("bonuses").whereLessThan("at", oldestDate).limit(100))
        deleteAll(root.collection("requests").whereLessThan("createdAt", oldest).limit(100))
        deleteAll(root.collection("events").whereLessThan("at", oldest).limit(100))
    }

    private suspend fun deleteAll(query: Query) = deleteAll(query.get(Source.SERVER).await().documents.map { it.reference })

    // Toplu yazımda güvenlik kurallarının bakabileceği belge sayısı sınırlı olduğu için tek tek silinir.
    private suspend fun deleteAll(records: List<DocumentReference>) =
        records.chunked(20).forEach { some -> some.map { it.delete() }.forEach { it.await() } }

    /** Eski rotaları siler. @param keepFrom bu günden öncekiler silinir; `null` ise son konum dahil hepsi */
    suspend fun deleteLocations(keepFrom: String?) {
        val uid = uid ?: return
        val old = if (keepFrom == null) routes(uid) else routes(uid).whereLessThan(FieldPath.documentId(), keepFrom)
        deleteAll(old)
        if (keepFrom == null) locationRef(uid).delete().await()
    }

    fun sendRequest(request: SupervisionRequest) = quietly {
        requestRef(it, request.id).set(request.toMap())
    }

    fun markAutoGranted(requestId: String, atMillis: Long) = quietly {
        requestRef(it, requestId).update("autoGrantedAt", atMillis)
    }

    fun markExpired(requestId: String) = quietly {
        requestRef(it, requestId).update("status", RequestStatus.EXPIRED.name)
    }

    fun reportAck(ack: Ack) = quietly { device(it).update("ack", ack.toMap()) }

    fun publishSecret(secret: String) = quietly {
        device(it).collection("state").document("secret").set(mapOf("secret" to secret, "updatedAt" to now))
    }

    // --- Yönetici telefonu ---

    /** Yazılan kod ya bir telefonun eşleşme kodudur ya da bir yöneticinin geçici vekil daveti. */
    suspend fun useCode(code: String, ownName: String): CodeUse {
        val uid = signIn()
        val normalized = code.uppercase().filter { it.isLetterOrDigit() }
        if (normalized.length != CODE_LENGTH) throw CloudException("Kod $CODE_LENGTH karakter olmalı")
        val pairing = db.document("pairings/$normalized").get(Source.SERVER).await()
        if (pairing.exists()) return claim(uid, normalized, pairing, ownName)
        val invite = db.document("invites/$normalized").get(Source.SERVER).await()
        if (invite.exists()) return becomeDeputy(uid, normalized, invite, ownName)
        throw CloudException("Bu kod bulunamadı. Diğer telefondaki kodu kontrol et.")
    }

    private suspend fun claim(uid: String, code: String, pairing: DocumentSnapshot, managerName: String): CodeUse {
        val deviceUid = pairing.getString("deviceUid")!!
        if (deviceUid == uid) throw CloudException("Bu telefonun kendi kodu. Kodu yönetecek kişinin telefonuna yaz.")
        try {
            device(deviceUid).update(
                mapOf(
                    "managerUid" to uid,
                    "managerName" to managerName,
                    "pairingCode" to code,
                    "pairedAt" to now,
                    "protection" to "setup",
                    "releaseRequestedAt" to null,
                    "deputies" to emptyMap<String, Any>(),
                    "siblings" to emptyMap<String, String>(),
                ),
            ).await()
        } catch (e: Exception) {
            Log.w(TAG, "Eşleşme reddedildi", e)
            throw CloudException("Eşleşme olmadı. Kodun süresi dolmuş olabilir, diğer telefondan yeni kod üret.")
        }
        val policy = policyRef(deviceUid)
        if (!policy.get(Source.SERVER).await().exists()) policy.set(policyMap(Policy())).await()
        // Önceki yönetici döneminden kalmış bir kilit yeni eşleşmede geri gelmesin.
        controlRef(deviceUid).set(mapOf("lock" to null, "blocks" to "[]", "ring" to null, "locate" to null, "sosSeen" to null, "internetCut" to null, "updatedAt" to now)).await()
        return CodeUse.Claimed
    }

    private suspend fun becomeDeputy(uid: String, code: String, invite: DocumentSnapshot, ownName: String): CodeUse {
        val ids = (invite.get("deviceIds") as List<*>).map { "$it" }
        val managerUid = invite.getString("managerUid")!!
        if (managerUid == uid) throw CloudException("Bu daveti sen oluşturdun. Kodu vekilin telefonuna yaz.")
        if (uid in ids) throw CloudException("Kendi telefonunun vekili olamazsın.")
        val until = invite.getTimestamp("until")!!
        val deputy = mapOf("name" to ownName, "can" to invite.get("can"), "until" to until, "code" to code)
        try {
            db.runBatch { batch -> ids.forEach { batch.update(device(it), "deputies.$uid", deputy) } }.await()
        } catch (e: Exception) {
            Log.w(TAG, "Vekillik reddedildi", e)
            throw CloudException("Vekil olunamadı. Kodun süresi dolmuş olabilir, yöneticiden yeni kod iste.")
        }
        val powers = invite.get("can").toPowers()
        val note = ChangeNote("$ownName geçici vekil oldu", powers.map { it.title } + "Bitiş: ${dateTime(until.toDate().time)}")
        quietly { db.runBatch { batch -> ids.forEach { id -> batch.set(newChange(id), changeMap(managerUid, ownName, note)) } } }
        return CodeUse.Deputized(ids.toSet(), invite.getString("managerName").orEmpty())
    }

    /** Geçici vekil daveti: kodu yazan kişi [untilMillis] zamanına kadar [powers] yetkilerini kullanır. */
    suspend fun createInvite(device: DeviceDoc, powers: Set<Power>, untilMillis: Long): String {
        val code = randomCode()
        db.document("invites/$code").set(
            mapOf(
                "managerUid" to signIn(),
                "managerName" to device.access.name,
                "deviceIds" to device.rulesGroup,
                "can" to powers.map { it.name },
                "until" to Timestamp(Date(untilMillis)),
                "createdAt" to now,
            ),
        ).await()
        return code
    }

    /** Yönetici vekili kaldırır veya vekil kendisi ayrılır. */
    suspend fun endDeputy(device: DeviceDoc, deputy: Deputy) {
        if (device.access.isOwner) {
            // Kod 10 dakika geçerlidir; silinmezse çıkarılan kişi aynı kodla geri gelebilir.
            try {
                val code = device(device.id).get(Source.SERVER).await().getString("deputies.${deputy.uid}.code")
                if (code != null) db.document("invites/$code").delete().await()
            } catch (e: FirebaseFirestoreException) {
                Log.w(TAG, "Vekil kodu silinemedi", e)
            }
        }
        val note = ChangeNote("${deputy.name} artık vekil değil")
        db.runBatch { batch ->
            device.rulesGroup.forEach { id ->
                batch.update(device(id), "deputies.${deputy.uid}", FieldValue.delete())
                batch.set(newChange(id), changeMap(device, note))
            }
        }.await()
    }

    /**
     * Cihazları aynı kişiye bağlar: süre ortak sayılır, kurallar ve kilit birlikte uygulanır.
     * Hepsi [source] cihazının kurallarını alır.
     */
    suspend fun linkDevices(source: DeviceDoc, others: List<DeviceDoc>, appLabel: (String) -> String) {
        val all = listOf(source) + others
        transact("Cihazlar bağlanamadı.") { tx ->
            val policies = all.associate { it.id to tx.get(policyRef(it.id)).toPolicy() }
            val shared = policies.getValue(source.id)
            all.forEach { device ->
                val siblings = all.filter { it.id != device.id }.associate { it.id to it.name }
                tx.update(device(device.id), "siblings", siblings)
                tx.set(newChange(device.id), changeMap(device, ChangeNote("Süreler ${siblings.values.joinToString(" ve ")} ile birlikte sayılıyor")))
                if (device.id == source.id) return@forEach
                tx.set(policyRef(device.id), policyMap(shared))
                rulesNote(policies.getValue(device.id), shared, "${source.name} kuralları uygulandı", appLabel)
                    ?.let { tx.set(newChange(device.id), changeMap(device, it)) }
            }
        }
    }

    /** Cihazı aynı kişinin diğer cihazlarından ayırır. Kuralları olduğu gibi kalır. */
    suspend fun unlinkDevice(device: DeviceDoc) {
        db.runBatch { batch ->
            batch.update(device(device.id), "siblings", emptyMap<String, String>())
            batch.set(newChange(device.id), changeMap(device, ChangeNote("Süreler artık ayrı sayılıyor")))
            device.siblings.keys.forEach {
                batch.update(device(it), "siblings.${device.id}", FieldValue.delete())
                batch.set(newChange(it), changeMap(device, ChangeNote("${device.name} artık ayrı sayılıyor")))
            }
        }.await()
    }

    /**
     * Kişinin yönettiği ve geçici vekili olduğu telefonlar.
     * @param onEnded vekilliği bitmiş telefon; sunucu artık göstermiyor
     */
    fun devices(uid: String, deputyOf: Set<String>, onEnded: (String) -> Unit): Flow<List<DeviceDoc>> {
        val managed = managedQuery(uid).snapshots { result -> result.documents.map { it.toDevice() } }
        val deputized = deputyOf.map { id ->
            device(id).snapshots(denied = emptyList()) { listOf(it.toDevice()) }.onEach { if (it.isEmpty()) onEnded(id) }
        }
        return combine(listOf(managed) + deputized) { all -> all.toList().flatten().seenBy(uid, System.currentTimeMillis()) }
    }

    suspend fun fetchDevices(uid: String, deputyOf: Set<String>, onEnded: (String) -> Unit): List<DeviceDoc> {
        val managed = managedQuery(uid).get(Source.SERVER).await().documents
        val deputized = deputyOf.mapNotNull { id ->
            try {
                device(id).get(Source.SERVER).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
                onEnded(id)
                null
            }
        }
        return (managed + deputized).map { it.toDevice() }.seenBy(uid, System.currentTimeMillis())
    }

    fun policy(deviceUid: String): Flow<Policy?> = policyRef(deviceUid).snapshots { doc ->
        doc.getString("json")?.let { json ->
            runCatching { Policy.fromJson(json) }
                .onFailure { Log.e(TAG, "Kurallar okunamadı, son bilinenler geçerli kalıyor", it) }
                .getOrNull()
        }
    }

    /**
     * Kuralları, kişinin bütün cihazlarında birlikte değiştirir ve değişikliği geçmişe yazar.
     * [change] sunucudaki son kuralları alır; başkasının arada yaptığı değişiklik ezilmez.
     */
    suspend fun changePolicy(device: DeviceDoc, appLabel: (String) -> String, title: String = RULES_CHANGED, change: (Policy) -> Policy) =
        transact("Kaydedilemedi.") { tx ->
            val old = device.rulesGroup.associateWith { tx.get(policyRef(it)).toPolicy() }
            val new = change(old.getValue(device.id))
            old.forEach { (id, before) ->
                val note = rulesNote(before, new, title, appLabel) ?: return@forEach
                tx.set(policyRef(id), policyMap(new))
                tx.set(newChange(id), changeMap(device, note))
            }
        }

    private fun DocumentSnapshot.toPolicy() = getString("json")?.let(Policy::fromJson) ?: Policy()

    fun requests(deviceUid: String): Flow<List<SupervisionRequest>> =
        requestQuery(deviceUid).snapshots { result -> result.documents.mapNotNull { it.toRequest() } }

    suspend fun fetchRequests(deviceUid: String): List<SupervisionRequest> =
        requestQuery(deviceUid).get(Source.SERVER).await().documents.mapNotNull { it.toRequest() }

    fun events(deviceUid: String): Flow<List<DeviceEvent>> =
        eventQuery(deviceUid).snapshots { result -> result.documents.mapNotNull { it.toEvent() } }

    suspend fun fetchEvents(deviceUid: String): List<DeviceEvent> =
        eventQuery(deviceUid).get(Source.SERVER).await().documents.mapNotNull { it.toEvent() }

    /** Bir kişinin bütün cihazlarındaki uygulamalar. */
    fun apps(deviceIds: List<String>): Flow<List<InstalledApp>> =
        combine(deviceIds.map { appsRef(it).snapshots(map = ::toApps) }) { all -> all.toList().flatten().distinctBy { it.packageName } }

    suspend fun fetchApps(deviceIds: List<String>): List<InstalledApp> =
        deviceIds.flatMap { toApps(appsRef(it).get(Source.SERVER).await()) }.distinctBy { it.packageName }

    private fun toApps(doc: DocumentSnapshot): List<InstalledApp> = doc.getString("json")
        ?.let { runCatching { CoreJson.decodeFromString(AppList.serializer(), it).apps }.getOrNull() }
        .orEmpty()

    /** Son [days] günün raporları, yeniden eskiye. Birden çok cihaz verilirse gün gün toplanır. */
    fun usage(deviceIds: List<String>, days: Long): Flow<List<UsageReport>> =
        // Bağı kopmuş bir cihaz okunamıyorsa diğerlerinin özeti yine görünsün.
        combine(deviceIds.map { usageQuery(it, days).snapshots(denied = emptyList(), ::toReports) }) { mergeReports(it.toList()) }

    suspend fun fetchUsage(deviceIds: List<String>, days: Long): List<UsageReport> =
        mergeReports(deviceIds.map { toReports(usageQuery(it, days).get(Source.SERVER).await()) })

    // Firestore belge kimliğine göre tersten sıralayamaz; tarih aralığı istenip burada çevrilir.
    private fun usageQuery(deviceUid: String, days: Long) = device(deviceUid).collection("usage")
        .whereGreaterThanOrEqualTo(FieldPath.documentId(), LocalDate.now().minusDays(days).toString())

    private fun toReports(result: QuerySnapshot): List<UsageReport> = result.documents.asReversed().mapNotNull { doc ->
        doc.getString("json")?.let { runCatching { CoreJson.decodeFromString(UsageReport.serializer(), it) }.getOrNull() }
    }

    /** Son [HISTORY_DAYS] günün değişiklikleri, yeniden eskiye. Yalnızca [managerUid] dönemindekiler görünür. */
    fun changes(deviceUid: String, managerUid: String): Flow<List<Change>> =
        changes(deviceUid).whereEqualTo("managerUid", managerUid).snapshots { result ->
            result.cleaned(HISTORY_DAYS, DocumentSnapshot::toChange) { it.atMillis }
        }

    /**
     * İsteği cevaplar. [newPolicy] verilirse kurallar da aynı anda, [before] hâlinden değişir; biri olup diğeri olmaz.
     */
    suspend fun decide(
        device: DeviceDoc,
        request: SupervisionRequest,
        approved: Boolean,
        grantedMinutes: Int? = null,
        grantedOpenings: Int? = null,
        before: Policy? = null,
        newPolicy: Policy? = null,
        appLabel: (String) -> String = { it },
    ) {
        db.runBatch { batch ->
            batch.update(
                requestRef(device.id, request.id),
                mapOf(
                    "status" to (if (approved) RequestStatus.APPROVED else RequestStatus.DENIED).name,
                    "grantedMinutes" to grantedMinutes,
                    "grantedOpenings" to grantedOpenings,
                    "decidedAt" to now,
                    "decidedBy" to device.access.name,
                ),
            )
            // Fotoğraf karardan sonra gerekmez.
            if (request.kind == RequestKind.TASK) batch.delete(photoRef(device.id, request.id))
            val decision = decisionNote(request, approved, grantedMinutes, grantedOpenings)
            if (newPolicy == null || before == null) {
                batch.set(newChange(device.id), changeMap(device, decision))
            } else {
                val note = rulesNote(before, newPolicy, decision.title, appLabel) ?: decision
                device.rulesGroup.forEach { id ->
                    batch.set(policyRef(id), policyMap(newPolicy))
                    batch.set(newChange(id), changeMap(device, note))
                }
            }
        }.await()
    }

    /** Görev fotoğrafı (JPEG); yoksa `null`. */
    fun photo(deviceUid: String, requestId: String): Flow<PhotoDoc> =
        photoRef(deviceUid, requestId).snapshots { PhotoDoc(it.getBlob("jpeg")?.toBytes()) }

    /**
     * Kilitler; [lock] `null` ise kilidi açar. Kişinin bütün cihazlarına gider.
     * İnternet yoksa kuyruğa girmez, hata verir: saatler sonra gelen kilit şaşırtır.
     */
    suspend fun setLock(device: DeviceDoc, lock: InstantLock?) = control(device) {
        Command(mapOf("lock" to lock?.copy(by = device.access.name)?.toMap()), lockNote(lock, ZoneId.systemDefault()))
    }

    /** @param ring `null` ise susturur */
    suspend fun setRing(device: DeviceDoc, ring: RingCommand?) =
        control(device, listOf(device.id)) { Command(mapOf("ring" to ring?.toMap())) }

    suspend fun askLocation(device: DeviceDoc, command: RingCommand) =
        control(device, listOf(device.id)) { Command(mapOf("locate" to command.toMap())) }

    suspend fun markSosSeen(device: DeviceDoc, sosId: String) = control(device, listOf(device.id)) { Command(mapOf("sosSeen" to sosId)) }

    /** @param cut `null` ise interneti açar */
    suspend fun setInternetCut(device: DeviceDoc, cut: InternetCut?) = control(device) {
        Command(mapOf("internetCut" to cut?.copy(by = device.access.name)?.toMap()), internetNote(cut, ZoneId.systemDefault()))
    }

    fun location(deviceUid: String): Flow<LocationReport?> = locationRef(deviceUid).snapshots { doc ->
        doc.getString("json")?.let { runCatching { CoreJson.decodeFromString(LocationReport.serializer(), it) }.getOrNull() }
    }

    fun route(deviceUid: String, day: String): Flow<List<RoutePoint>> = routes(deviceUid).document(day).snapshots { doc ->
        doc.getString("json")?.let { runCatching { CoreJson.decodeFromString(DayRoute.serializer(), it).points }.getOrNull() }.orEmpty()
    }

    suspend fun changeBlocks(device: DeviceDoc, change: (List<InstantBlock>) -> List<InstantBlock>) = control(device) { current ->
        val live = current().without(device.ack.opened).blocks.filter { it.isActive(System.currentTimeMillis()) }
        val next = change(live).map { if (it in live) it else it.copy(by = device.access.name) }
        Command(mapOf("blocks" to CoreJson.encodeToString(BLOCKS, next)), blocksNote(live, next, ZoneId.systemDefault()))
    }

    private class Command(val fields: Map<String, Any?>, val note: ChangeNote? = null)

    private suspend fun control(device: DeviceDoc, ids: List<String> = device.commandGroup, change: (current: () -> RemoteControl) -> Command) {
        signIn()
        transact("Gönderilemedi.") { tx ->
            // Firestore aynı işlemde önce okuma, sonra yazma ister; okuma yalnızca gereken komutta yapılır.
            ids.map { id -> id to change { tx.get(controlRef(id)).toControl() } }.forEach { (id, command) ->
                tx.set(controlRef(id), command.fields + ("updatedAt" to now), SetOptions.merge())
                command.note?.let { tx.set(newChange(id), changeMap(device, it)) }
            }
        }
    }

    /** Birlikte olup biten yazım. İnternet yoksa kuyruğa girmez. */
    private suspend fun transact(failure: String, write: (Transaction) -> Unit) {
        val done = try {
            withTimeoutOrNull(COMMAND_TIMEOUT) {
                db.runTransaction { tx ->
                    write(tx)
                    true
                }.await()
            }
        } catch (e: FirebaseFirestoreException) {
            Log.w(TAG, failure, e)
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                throw CloudException("$failure Kendi telefonun kilitliyken veya kilitlenmek üzereyken başkasını kilitleyemezsin. Geçici vekilsen süren dolmuş da olabilir.")
            }
            null
        }
        if (done != true) throw CloudException("$failure İnternet bağlantını kontrol edip yeniden dene.")
    }

    /** Yalnızca [device] için; aynı kişinin diğer cihazında geçerli olmaz. */
    suspend fun giveBonus(device: DeviceDoc, bonus: Bonus) {
        db.runBatch { batch ->
            batch.set(
                device(device.id).collection("bonuses").document(bonus.id),
                mapOf(
                    "targetType" to bonus.target.type.name,
                    "targetId" to bonus.target.id,
                    "label" to bonus.label,
                    "minutes" to bonus.minutes,
                    "note" to bonus.note,
                    "by" to device.access.name,
                    "at" to now,
                ),
            )
            batch.set(newChange(device.id), changeMap(device, bonusNote(bonus)))
        }.await()
    }

    fun secret(deviceUid: String): Flow<String?> =
        device(deviceUid).collection("state").document("secret").snapshots { it.getString("secret") }

    suspend fun requestRelease(deviceUid: String) {
        device(deviceUid).update("releaseRequestedAt", now).await()
    }

    /**
     * Denetimi bitmiş telefonun sunucudaki bütün kayıtlarını siler ve listeden çıkarır. Bitirme isteğini hiç almamış
     * telefon, yeniden bağlandığında belgesini bulamaz ve kuralları kendiliğinden kaldırır.
     */
    suspend fun erase(device: DeviceDoc) {
        val uid = signIn()
        val root = device(device.id)
        val deputies = root.get(Source.SERVER).await().get("deputies") as? Map<*, *>
        if (device.siblings.isNotEmpty()) unlinkDevice(device)
        for (name in listOf("usage", "requests", "bonuses", "events")) deleteAll(root.collection(name))
        // Yönetici koşulu, sonraki yöneticinin eski dönemi görmesini engelleyen güvenlik kuralının gereği.
        for (name in listOf("routes", "photos", "messages", "changes")) deleteAll(root.collection(name).whereEqualTo("managerUid", uid))
        deleteAll(listOf("policy", "control", "secret", "apps", "location").map { root.collection("state").document(it) })
        deputies.orEmpty().values.mapNotNull { (it as? Map<*, *>)?.get("code") as? String }.toSet()
            .forEach { code -> quietly { db.document("invites/$code").delete() } }
        // Silme izni bu belgeye bakar, o yüzden en son gider; yarıda kalırsa baştan denenebilir.
        root.delete().await()
    }

    // --- Ortak ---

    fun control(deviceUid: String): Flow<RemoteControl> = controlRef(deviceUid).snapshots { it.toControl() }

    /** Bu telefona verilmiş komutların sunucudaki son hâli. */
    suspend fun ownControl(): RemoteControl = controlRef(signIn()).get(Source.SERVER).await().toControl()

    fun bonuses(deviceUid: String): Flow<List<Bonus>> =
        device(deviceUid).collection("bonuses").orderBy("at", Query.Direction.DESCENDING).limit(20)
            .snapshots { result -> result.documents.mapNotNull { it.toBonus() } }

    /** Son 7 günün mesajları, yeniden eskiye. Daha eskileri siler. */
    fun messages(deviceUid: String, managerUid: String): Flow<List<Message>> =
        messageQuery(deviceUid, managerUid).snapshots { cleanMessages(it) }

    suspend fun fetchMessages(deviceUid: String, managerUid: String): List<Message> =
        cleanMessages(messageQuery(deviceUid, managerUid).get(Source.SERVER).await())

    // Yönetici koşulu, sonraki yöneticinin eski yazışmaları görmesini engelleyen güvenlik kuralının gereği.
    private fun messageQuery(deviceUid: String, managerUid: String) =
        device(deviceUid).collection("messages").whereEqualTo("managerUid", managerUid)

    private fun cleanMessages(result: QuerySnapshot): List<Message> = result.cleaned(MESSAGE_DAYS, DocumentSnapshot::toMessage) { it.atMillis }

    /** Yeniden eskiye sıralar ve [days] günden eskileri siler. */
    private fun <T : Any> QuerySnapshot.cleaned(days: Int, read: (DocumentSnapshot) -> T?, atMillis: (T) -> Long): List<T> {
        val oldest = System.currentTimeMillis() - days * MILLIS_PER_DAY
        val (fresh, old) = documents.mapNotNull { doc -> read(doc)?.let { doc to it } }.partition { (_, item) -> atMillis(item) >= oldest }
        // Sunucu saati biraz geride olabilir, o yüzden silmek için bir saat daha beklenir.
        old.filter { (_, item) -> atMillis(item) < oldest - 3_600_000L }.forEach { (doc, _) ->
            doc.reference.delete().addOnFailureListener { Log.w(TAG, "Eski kayıt silinemedi", it) }
        }
        return fresh.map { it.second }.sortedByDescending(atMillis)
    }

    /** İnternet yoksa kuyrukta bekler ve sonra gider. */
    fun sendMessage(deviceUid: String, managerUid: String, text: String) = quietly { uid ->
        device(deviceUid).collection("messages").document().set(
            mapOf(
                "from" to if (uid == deviceUid) "device" else "manager",
                "managerUid" to managerUid,
                "text" to text.take(MESSAGE_LENGTH),
                "at" to now,
            ),
        )
    }

    /** İnternetsizken yazılıp kuyrukta kalanların (örneğin çıkış bildiriminin) gitmesini bekler. */
    suspend fun flush() {
        if (uid != null) withTimeoutOrNull(30.seconds) { db.waitForPendingWrites().await() }
    }

    private fun device(uid: String) = db.document("devices/$uid")
    private fun requestRef(uid: String, id: String) = device(uid).collection("requests").document(id)
    private fun photoRef(uid: String, id: String) = device(uid).collection("photos").document(id)
    private fun policyRef(uid: String) = device(uid).collection("state").document("policy")
    private fun controlRef(uid: String) = device(uid).collection("state").document("control")
    private fun locationRef(uid: String) = device(uid).collection("state").document("location")
    private fun appsRef(uid: String) = device(uid).collection("state").document("apps")
    private fun changes(uid: String) = device(uid).collection("changes")
    private fun newChange(uid: String) = changes(uid).document()

    private fun changeMap(device: DeviceDoc, note: ChangeNote) = changeMap(device.managerUid!!, device.access.name, note)

    private fun changeMap(managerUid: String, byName: String, note: ChangeNote) = mapOf(
        "managerUid" to managerUid,
        "byUid" to uid,
        "byName" to byName,
        "title" to note.title.take(200),
        "lines" to note.lines,
        "before" to note.before,
        "at" to now,
    )

    private fun routes(uid: String) = device(uid).collection("routes")
    private fun locationMap(managerUid: String, json: String) = mapOf("managerUid" to managerUid, "json" to json, "updatedAt" to now)
    private fun policyMap(policy: Policy) = mapOf("json" to policy.toJson(), "updatedAt" to now)
    private fun managedQuery(uid: String) = db.collection("devices").whereEqualTo("managerUid", uid)
    private fun requestQuery(uid: String) =
        device(uid).collection("requests").orderBy("createdAt", Query.Direction.DESCENDING).limit(50)

    private fun eventQuery(uid: String) =
        device(uid).collection("events").orderBy("at", Query.Direction.DESCENDING).limit(50)

    private fun quietly(write: (uid: String) -> com.google.android.gms.tasks.Task<*>) {
        val uid = uid ?: return
        write(uid).addOnFailureListener { Log.w(TAG, "Firestore yazımı başarısız", it) }
    }

    /** @param denied okuma izni yokken verilecek değer; `null` ise akış, izin gelene kadar susar */
    private fun <T> DocumentReference.snapshots(denied: T? = null, map: (DocumentSnapshot) -> T): Flow<T> = callbackFlow {
        val registration = addSnapshotListener { doc, error ->
            if (error != null) close(error) else if (doc != null) trySend(map(doc))
        }
        awaitClose { registration.remove() }
    }.retryForever(denied)

    private fun <T> Query.snapshots(denied: T? = null, map: (QuerySnapshot) -> T): Flow<T> = callbackFlow {
        val registration = addSnapshotListener { result, error ->
            if (error != null) close(error) else if (result != null) trySend(map(result))
        }
        awaitClose { registration.remove() }
    }.retryForever(denied)

    /** Firestore hata veren dinleyiciyi kapatır; biz artan aralıklarla yeniden açarız. */
    private fun <T> Flow<T>.retryForever(denied: T?): Flow<T> = retryWhen { cause, attempt ->
        Log.w(TAG, "Dinleyici kapandı, yeniden denenecek", cause)
        if (denied != null && cause is FirebaseFirestoreException && cause.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) emit(denied)
        delay((2_000L shl attempt.coerceAtMost(5).toInt()))
        true
    }

    private fun randomCode(): String {
        val random = SecureRandom()
        return String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })
    }

    companion object {
        const val CODE_LENGTH = 8
        const val CODE_VALID_MINUTES = 10
        const val MESSAGE_DAYS = 7
        const val MESSAGE_LENGTH = 500
        const val HISTORY_DAYS = 30

        /** Süreler, istekler, ek süreler ve olaylar sunucuda bu kadar gün durur. */
        const val RECORD_DAYS = 90
        const val RULES_CHANGED = "Kurallar değişti"
        private val COMMAND_TIMEOUT = 10.seconds

        /** Karıştırılan harf ve rakamlar (0/O, 1/I) yok. */
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
