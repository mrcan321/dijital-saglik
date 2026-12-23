package io.github.mrcan321.dijitalsaglik.cloud

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.DayRoute
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.core.Bonus
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.InstantBlock
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.InternetCut
import io.github.mrcan321.dijitalsaglik.core.LocationReport
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.RingCommand
import io.github.mrcan321.dijitalsaglik.core.RoutePoint
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.UsageReport
import io.github.mrcan321.dijitalsaglik.core.isActive
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import java.security.SecureRandom
import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Kullanıcıya olduğu gibi gösterilebilecek hata. */
class CloudException(message: String) : Exception(message)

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
                    .build(),
            )
        }
        if (FirebaseApp.getApps(context).isEmpty()) return false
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

    /** Kısa ömürlü eşleşme kodu üretir. Kodu gören yönetici bu telefonu yönetmeye başlayabilir. */
    suspend fun createPairingCode(deviceName: String, consent: Int): String {
        val uid = signIn()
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

    fun ownDevice(uid: String): Flow<DeviceDoc?> = device(uid).snapshots { it.takeIf { d -> d.exists() }?.toDevice() }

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
        device(it).collection("state").document("apps")
            .set(mapOf("json" to CoreJson.encodeToString(AppList.serializer(), AppList(apps)), "updatedAt" to now))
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
    suspend fun deletePrivateData() {
        deleteLocations(keepFrom = null)
        val uid = uid ?: return
        device(uid).collection("photos").get().await().documents.forEach { it.reference.delete() }
    }

    /** Eski rotaları siler. @param keepFrom bu günden öncekiler silinir; `null` ise son konum dahil hepsi */
    suspend fun deleteLocations(keepFrom: String?) {
        val uid = uid ?: return
        val old = if (keepFrom == null) routes(uid) else routes(uid).whereLessThan(FieldPath.documentId(), keepFrom)
        old.get().await().documents.forEach { it.reference.delete() }
        if (keepFrom == null) locationRef(uid).delete()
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

    /** @return eşleşen telefonun adı */
    suspend fun claim(code: String, managerName: String): String {
        val uid = signIn()
        val normalized = code.uppercase().filter { it.isLetterOrDigit() }
        if (normalized.length != CODE_LENGTH) throw CloudException("Kod $CODE_LENGTH karakter olmalı")
        val pairing = db.document("pairings/$normalized").get(Source.SERVER).await()
        val deviceUid = pairing.getString("deviceUid")
            ?: throw CloudException("Bu kod bulunamadı. Diğer telefondaki kodu kontrol et.")
        if (deviceUid == uid) throw CloudException("Bu telefonun kendi kodu. Kodu yönetecek kişinin telefonuna yaz.")
        try {
            device(deviceUid).update(
                mapOf(
                    "managerUid" to uid,
                    "managerName" to managerName,
                    "pairingCode" to normalized,
                    "pairedAt" to now,
                    "protection" to "setup",
                    "releaseRequestedAt" to null,
                ),
            ).await()
        } catch (e: Exception) {
            Log.w(TAG, "Eşleşme reddedildi", e)
            throw CloudException("Eşleşme olmadı. Kodun süresi dolmuş olabilir, diğer telefondan yeni kod üret.")
        }
        val policy = policyRef(deviceUid)
        if (!policy.get(Source.SERVER).await().exists()) savePolicy(deviceUid, Policy())
        // Önceki yönetici döneminden kalmış bir kilit yeni eşleşmede geri gelmesin.
        controlRef(deviceUid).set(mapOf("lock" to null, "blocks" to "[]", "ring" to null, "locate" to null, "sosSeen" to null, "internetCut" to null, "updatedAt" to now)).await()
        return pairing.getString("deviceName") ?: "Telefon"
    }

    fun managedDevices(uid: String): Flow<List<DeviceDoc>> =
        managedQuery(uid).snapshots { result -> result.documents.map { it.toDevice() }.sortedBy { it.name } }

    suspend fun fetchManagedDevices(uid: String): List<DeviceDoc> =
        managedQuery(uid).get(Source.SERVER).await().documents.map { it.toDevice() }

    fun policy(deviceUid: String): Flow<Policy?> = policyRef(deviceUid).snapshots { doc ->
        doc.getString("json")?.let { json ->
            runCatching { Policy.fromJson(json) }
                .onFailure { Log.e(TAG, "Kurallar okunamadı, son bilinenler geçerli kalıyor", it) }
                .getOrNull()
        }
    }

    suspend fun savePolicy(deviceUid: String, policy: Policy) {
        policyRef(deviceUid).set(policyMap(policy)).await()
    }

    /** Kuralların geri kalanına dokunmadan tek bir şeyi değiştirir. */
    suspend fun changePolicy(deviceUid: String, change: (Policy) -> Policy) {
        val ref = policyRef(deviceUid)
        val done = withTimeoutOrNull(COMMAND_TIMEOUT) {
            db.runTransaction { tx ->
                val current = tx.get(ref).getString("json")?.let(Policy::fromJson) ?: Policy()
                tx.set(ref, policyMap(change(current)))
                true
            }.await()
        }
        if (done != true) throw CloudException("Kaydedilemedi. İnternet bağlantını kontrol edip yeniden dene.")
    }

    fun requests(deviceUid: String): Flow<List<SupervisionRequest>> =
        requestQuery(deviceUid).snapshots { result -> result.documents.mapNotNull { it.toRequest() } }

    suspend fun fetchRequests(deviceUid: String): List<SupervisionRequest> =
        requestQuery(deviceUid).get(Source.SERVER).await().documents.mapNotNull { it.toRequest() }

    fun events(deviceUid: String): Flow<List<DeviceEvent>> =
        eventQuery(deviceUid).snapshots { result -> result.documents.mapNotNull { it.toEvent() } }

    suspend fun fetchEvents(deviceUid: String): List<DeviceEvent> =
        eventQuery(deviceUid).get(Source.SERVER).await().documents.mapNotNull { it.toEvent() }

    fun apps(deviceUid: String): Flow<List<InstalledApp>> =
        device(deviceUid).collection("state").document("apps").snapshots { doc ->
            doc.getString("json")
                ?.let { runCatching { CoreJson.decodeFromString(AppList.serializer(), it).apps }.getOrNull() }
                .orEmpty()
        }

    /** Son [days] günün raporları, yeniden eskiye. */
    fun usage(deviceUid: String, days: Long): Flow<List<UsageReport>> =
        device(deviceUid).collection("usage")
            // Firestore belge kimliğine göre tersten sıralayamaz; tarih aralığı istenip burada çevrilir.
            .whereGreaterThanOrEqualTo(FieldPath.documentId(), LocalDate.now().minusDays(days).toString())
            .snapshots { result ->
                result.documents.asReversed().mapNotNull { doc ->
                    doc.getString("json")
                        ?.let { runCatching { CoreJson.decodeFromString(UsageReport.serializer(), it) }.getOrNull() }
                }
            }

    /**
     * İsteği cevaplar. [newPolicy] verilirse kurallar aynı anda değişir; biri olup diğeri olmaz.
     */
    suspend fun decide(
        deviceUid: String,
        request: SupervisionRequest,
        approved: Boolean,
        grantedMinutes: Int? = null,
        grantedOpenings: Int? = null,
        newPolicy: Policy? = null,
    ) {
        val batch = db.batch()
        batch.update(
            requestRef(deviceUid, request.id),
            mapOf(
                "status" to (if (approved) RequestStatus.APPROVED else RequestStatus.DENIED).name,
                "grantedMinutes" to grantedMinutes,
                "grantedOpenings" to grantedOpenings,
                "decidedAt" to now,
            ),
        )
        if (newPolicy != null) batch.set(policyRef(deviceUid), policyMap(newPolicy))
        // Fotoğraf karardan sonra gerekmez.
        if (request.kind == RequestKind.TASK) batch.delete(photoRef(deviceUid, request.id))
        batch.commit().await()
    }

    /** Görev fotoğrafı (JPEG); yoksa `null`. */
    fun photo(deviceUid: String, requestId: String): Flow<PhotoDoc> =
        photoRef(deviceUid, requestId).snapshots { PhotoDoc(it.getBlob("jpeg")?.toBytes()) }

    /** Kilitler; [lock] `null` ise kilidi açar. İnternet yoksa kuyruğa girmez, hata verir: saatler sonra gelen kilit şaşırtır. */
    suspend fun setLock(deviceUid: String, lock: InstantLock?) = control(deviceUid) { mapOf("lock" to lock?.toMap()) }

    /** @param ring `null` ise susturur */
    suspend fun setRing(deviceUid: String, ring: RingCommand?) =
        control(deviceUid) { mapOf("ring" to ring?.toMap()) }

    suspend fun askLocation(deviceUid: String, command: RingCommand) = control(deviceUid) { mapOf("locate" to command.toMap()) }

    suspend fun markSosSeen(deviceUid: String, sosId: String) = control(deviceUid) { mapOf("sosSeen" to sosId) }

    /** @param cut `null` ise interneti açar */
    suspend fun setInternetCut(deviceUid: String, cut: InternetCut?) = control(deviceUid) { mapOf("internetCut" to cut?.toMap()) }

    fun location(deviceUid: String): Flow<LocationReport?> = locationRef(deviceUid).snapshots { doc ->
        doc.getString("json")?.let { runCatching { CoreJson.decodeFromString(LocationReport.serializer(), it) }.getOrNull() }
    }

    fun route(deviceUid: String, day: String): Flow<List<RoutePoint>> = routes(deviceUid).document(day).snapshots { doc ->
        doc.getString("json")?.let { runCatching { CoreJson.decodeFromString(DayRoute.serializer(), it).points }.getOrNull() }.orEmpty()
    }

    suspend fun changeBlocks(deviceUid: String, change: (List<InstantBlock>) -> List<InstantBlock>) = control(deviceUid) { current ->
        val live = current().blocks.filter { it.isActive(System.currentTimeMillis()) }
        mapOf("blocks" to CoreJson.encodeToString(BLOCKS, change(live)))
    }

    private suspend fun control(deviceUid: String, change: (current: () -> RemoteControl) -> Map<String, Any?>) {
        signIn()
        val ref = controlRef(deviceUid)
        val done = try {
            withTimeoutOrNull(COMMAND_TIMEOUT) {
                db.runTransaction { tx ->
                    // Firestore aynı işlemde önce okuma, sonra yazma ister; okuma yalnızca gereken komutta yapılır.
                    tx.set(ref, change { tx.get(ref).toControl() } + ("updatedAt" to now), SetOptions.merge())
                    true
                }.await()
            }
        } catch (e: FirebaseFirestoreException) {
            Log.w(TAG, "Komut gönderilemedi", e)
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                throw CloudException("Kendi telefonun kilitliyken veya kilitlenmek üzereyken başkasını kilitleyemezsin.")
            }
            null
        }
        if (done != true) throw CloudException("Gönderilemedi. İnternet bağlantını kontrol edip yeniden dene.")
    }

    suspend fun giveBonus(deviceUid: String, bonus: Bonus) {
        device(deviceUid).collection("bonuses").document(bonus.id).set(
            mapOf(
                "targetType" to bonus.target.type.name,
                "targetId" to bonus.target.id,
                "label" to bonus.label,
                "minutes" to bonus.minutes,
                "note" to bonus.note,
                "at" to now,
            ),
        ).await()
    }

    fun secret(deviceUid: String): Flow<String?> =
        device(deviceUid).collection("state").document("secret").snapshots { it.getString("secret") }

    suspend fun requestRelease(deviceUid: String) {
        device(deviceUid).update("releaseRequestedAt", now).await()
    }

    suspend fun forget(deviceUid: String) {
        device(deviceUid).update(mapOf("managerUid" to null, "managerName" to null)).await()
    }

    // --- Ortak ---

    fun control(deviceUid: String): Flow<RemoteControl> = controlRef(deviceUid).snapshots { it.toControl() }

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

    private fun cleanMessages(result: QuerySnapshot): List<Message> {
        val oldest = System.currentTimeMillis() - MESSAGE_DAYS * 86_400_000L
        val (fresh, old) = result.documents.mapNotNull { doc -> doc.toMessage()?.let { doc to it } }
            .partition { (_, message) -> message.atMillis >= oldest }
        // Sunucu saati biraz geride olabilir, o yüzden silmek için bir saat daha beklenir.
        old.filter { (_, message) -> message.atMillis < oldest - 3_600_000L }.forEach { (doc, _) ->
            doc.reference.delete().addOnFailureListener { Log.w(TAG, "Eski mesaj silinemedi", it) }
        }
        return fresh.map { it.second }.sortedByDescending { it.atMillis }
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

    private fun <T> DocumentReference.snapshots(map: (DocumentSnapshot) -> T): Flow<T> = callbackFlow {
        val registration = addSnapshotListener { doc, error ->
            if (error != null) close(error) else if (doc != null) trySend(map(doc))
        }
        awaitClose { registration.remove() }
    }.retryForever()

    private fun <T> Query.snapshots(map: (QuerySnapshot) -> T): Flow<T> = callbackFlow {
        val registration = addSnapshotListener { result, error ->
            if (error != null) close(error) else if (result != null) trySend(map(result))
        }
        awaitClose { registration.remove() }
    }.retryForever()

    /** Firestore hata veren dinleyiciyi kapatır; biz artan aralıklarla yeniden açarız. */
    private fun <T> Flow<T>.retryForever(): Flow<T> = retryWhen { cause, attempt ->
        Log.w(TAG, "Dinleyici kapandı, yeniden denenecek", cause)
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
        private val COMMAND_TIMEOUT = 10.seconds

        /** Karıştırılan harf ve rakamlar (0/O, 1/I) yok. */
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
