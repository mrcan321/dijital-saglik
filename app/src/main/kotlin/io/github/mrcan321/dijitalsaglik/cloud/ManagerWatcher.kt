package io.github.mrcan321.dijitalsaglik.cloud

import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.SOS_LIVE_MILLIS
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.power
import io.github.mrcan321.dijitalsaglik.ui.dateTime
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Yönetici telefonunda: istekleri ve uyarıları bildirime çevirir. Geçici vekile yalnızca cevaplayabileceği istekler düşer. */
class ManagerWatcher(private val app: App) {
    /** Kişinin yönettiği ve geçici vekili olduğu telefonlar. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun devices(uid: String): Flow<List<DeviceDoc>> =
        app.store.state.map { it.deputyOf }.distinctUntilChanged().flatMapLatest { app.cloud.devices(uid, it, ::onDeputyEnded) }

    private suspend fun fetchDevices(uid: String) = app.cloud.fetchDevices(uid, app.store.value.deputyOf, ::onDeputyEnded)

    private fun onDeputyEnded(deviceId: String) = app.store.update { it.copy(deputyOf = it.deputyOf - deviceId) }

    /** [watch] sürüyor. */
    @Volatile
    private var watching = false

    /** Sürekli dinler; servis çalıştığı sürece istekler hemen düşer. */
    suspend fun watch() {
        val uid = app.cloud.signIn()
        watching = true
        try {
            listen(uid)
        } finally {
            watching = false
        }
    }

    private suspend fun listen(uid: String) {
        coroutineScope {
            launch {
                devices(uid)
                    .distinctUntilChangedBy { devices -> devices.map { Triple(it.id, it.name, it.access) } }
                    .collectLatest { devices ->
                        coroutineScope {
                            devices.forEach { device ->
                                if (device.seesRequests) launch { app.cloud.requests(device.id).collect { notifyRequests(device, it) } }
                                if (!device.access.isOwner) return@forEach
                                launch { app.cloud.events(device.id).collect { notifyEvents(device, it) } }
                                launch { app.cloud.messages(device.id, uid).collect { notifyMessages(device, it) } }
                            }
                        }
                    }
            }
            launch {
                while (true) {
                    runCatching { fetchDevices(uid) }.onSuccess { it.forEach(::notifySilence) }
                    delay(SILENCE_CHECK_MILLIS)
                }
            }
        }
    }

    /** Arka plan görevi çağırır. Sürekli dinlenirken aynı kayıtlar sunucudan yeniden okunmaz, yalnızca sessiz kalan telefona bakılır. */
    suspend fun checkOnce() {
        val uid = app.cloud.signIn()
        fetchDevices(uid).forEach { device ->
            if (!watching) {
                if (device.seesRequests) notifyRequests(device, app.cloud.fetchRequests(device.id))
                if (device.access.isOwner) {
                    notifyEvents(device, app.cloud.fetchEvents(device.id))
                    notifyMessages(device, app.cloud.fetchMessages(device.id, uid))
                }
            }
            notifySilence(device)
        }
    }

    /** Geçen haftanın özeti. Aynı kişinin cihazları tek bildirimde toplanır. */
    suspend fun sendDigests(sunday: LocalDate) {
        val people = fetchDevices(app.cloud.signIn()).filter { it.access.isOwner && it.protection == "active" }.groupBy { it.rulesGroup.min() }
        people.forEach { (id, devices) ->
            app.digests.send(id, sunday, devices.map { it.id }) { text ->
                app.notifier.digest(devices.first().id, "${devices.joinToString(" ve ") { it.name }}: haftalık özet", text)
            }
        }
    }

    private val DeviceDoc.seesRequests get() = can(Power.REQUESTS) || can(Power.RULES)

    private fun notifyRequests(device: DeviceDoc, requests: List<SupervisionRequest>) {
        requests.filter { device.can(it.kind.power) }.forEach { request ->
            if (request.status == RequestStatus.PENDING) {
                once("istek-${request.id}") {
                    app.notifier.request(device.id, request.id, "${device.name}: ${titleOf(request)}", textOf(request))
                }
            } else {
                app.notifier.cancel(request.id)
            }
        }
    }

    private fun titleOf(request: SupervisionRequest) = when (request.kind) {
        RequestKind.EXTRA_TIME -> "${request.label} için ${formatMinutes(request.requestedMinutes ?: 0)} istiyor"
        RequestKind.EXTRA_OPENINGS -> "${request.label} için ${request.requestedOpenings ?: 0} açma daha istiyor"
        RequestKind.RULE_PROPOSAL -> "kural değişikliği öneriyor"
        RequestKind.APP_APPROVAL -> "${request.label} yükledi"
        RequestKind.TASK -> "${request.label} görevini yaptı, fotoğraf gönderdi"
    }

    private fun textOf(request: SupervisionRequest) = when (request.kind) {
        RequestKind.APP_APPROVAL -> "Sen onaylayana kadar kilitli kalacak."
        else -> request.reason
    }

    private fun notifyEvents(device: DeviceDoc, all: List<DeviceEvent>) {
        // Önceki yönetici dönemine ait olaylar yeni yöneticiyi ilgilendirmez.
        val events = all.filter { it.atMillis >= (device.pairedAtMillis ?: 0) }
        val ended = events.filter { it.type == EventType.SOS_ENDED }.mapTo(HashSet()) { it.detail }
        events.asReversed().forEach { event ->
            when (event.type) {
                EventType.SOS -> notifySos(device, event, ended = event.detail in ended)
                EventType.SOS_ENDED -> once("olay-${event.id}") { app.sosAlarm.stop() }
                EventType.PLACE_ENTER, EventType.PLACE_EXIT -> once("olay-${event.id}") {
                    val what = if (event.type == EventType.PLACE_ENTER) "bölgesine girdi" else "bölgesinden çıktı"
                    val id = "yer-${device.id}-${event.detail}"
                    app.notifier.place(device.id, id, "${device.name}: ${event.detail} $what", dateTime(event.atMillis))
                }
                else -> notifyEvent(device, event)
            }
        }
    }

    private fun notifySos(device: DeviceDoc, event: DeviceEvent, ended: Boolean) {
        val id = "acil-${device.id}"
        if (ended) {
            once("acil-bitti-${event.id}") {
                app.notifier.sos(device.id, id, "${device.name}: güvende olduğunu bildirdi", "Acil durum çağrısı bitti.", withSound = false)
            }
            return
        }
        once("olay-${event.id}") {
            val fresh = System.currentTimeMillis() - event.atMillis < SOS_LIVE_MILLIS
            val sound = fresh && app.store.value.sosSound
            if (sound) app.sosAlarm.start()
            app.notifier.sos(
                device.id, id, "${device.name}: ACİL DURUM",
                "${dateTime(event.atMillis)}: yardım istedi. Konumu görmek için dokun.", sound,
            )
        }
    }

    private fun notifyEvent(device: DeviceDoc, event: DeviceEvent) {
        val (title, text) = when (event.type) {
            EventType.ADB_RELEASE ->
                "${device.name}: koruma ADB ile kaldırıldı" to "Bilgisayardan çıkış komutu çalıştırıldı. Kurallar artık uygulanmıyor."
            EventType.PROTECTION_LOST ->
                "${device.name}: koruma kaldırıldı" to "Telefon yönetim yetkisi kalktı, büyük olasılıkla acil ADB çıkışı kullanıldı."
            EventType.USAGE_ACCESS_OFF ->
                "${device.name}: kullanım erişimi kapatıldı" to "Süre ölçülemediği için erişim açılana kadar uygulamalar kilitli."
            EventType.LOCK_ACCESS_OFF ->
                "${device.name}: erişilebilirlik izni kapatıldı" to "Kurallar uygulanamıyor. İzin telefonda Dijital Sağlık uygulamasından yeniden açılabilir."
            EventType.CLOCK_CHANGED ->
                "${device.name}: telefonun saati elle ayarlandı" to "Süre ve saat kuralları şaşmasın diye, otomatik saat açılana kadar uygulamalar kapalı."
            EventType.OTHER_PROFILE ->
                "${device.name}: telefonda ikinci bir alan açıldı" to "Gizli Alan, iş profili veya kopya uygulama olabilir. Oradaki uygulamaların süresi sayılmaz."
            EventType.USER_SWITCHED ->
                "${device.name}: başka kullanıcıya geçildi" to "${dateTime(event.atMillis)}. Telefon misafir veya başka bir kullanıcıdayken kurallar işlemez."
            EventType.CODE_USED -> "${device.name}: açma kodu kullanıldı" to event.detail
            EventType.BATTERY_LOW ->
                "${device.name}: pili bitmek üzere" to "${dateTime(event.atMillis)}: ${event.detail}. Kapanırsa kuralları ve konumu göremezsin."
            EventType.SIM_CHANGED -> "${device.name}: SIM kart değişti" to "${dateTime(event.atMillis)}: ${event.detail}"
            EventType.SHUTDOWN -> "${device.name}: telefon kapatıldı" to "${dateTime(event.atMillis)}. Yeniden başlatılmış da olabilir."
            EventType.MANAGER_RELEASE, EventType.PLACE_ENTER, EventType.PLACE_EXIT, EventType.SOS, EventType.SOS_ENDED -> return
        }
        once("olay-${event.id}") { app.notifier.alert(device.id, event.id, title, text) }
    }

    private fun notifyMessages(device: DeviceDoc, messages: List<Message>) {
        messages.asReversed().filter { !it.fromManager }.forEach { message ->
            once("mesaj-${message.id}") { app.notifier.message(device.id, device.name, message.text) }
        }
    }

    private fun notifySilence(device: DeviceDoc) {
        if (!device.access.isOwner) return
        val lastSeen = device.lastSeenMillis ?: return
        if (!isSilent(device, app.store.value.silentAfterHours)) return
        once("sessiz-${device.id}-$lastSeen") {
            app.notifier.alert(
                device.id,
                "sessiz-${device.id}",
                "${device.name}: cihazdan haber alınamıyor",
                "Telefon kapalı veya internetsiz olabilir, uygulama kaldırılmış da olabilir.",
            )
        }
    }

    private fun once(id: String, notify: () -> Unit) = app.store.once(id, notify)

    companion object {
        private const val SILENCE_CHECK_MILLIS = 15 * 60_000L

        fun isSilent(device: DeviceDoc, afterHours: Int): Boolean {
            val lastSeen = device.lastSeenMillis ?: return false
            return device.protection == "active" && System.currentTimeMillis() - lastSeen > afterHours * 3_600_000L
        }
    }
}
