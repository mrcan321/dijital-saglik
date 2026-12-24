package io.github.mrcan321.dijitalsaglik.device

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.DayRoute
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.cloud.EventType
import io.github.mrcan321.dijitalsaglik.core.GeoPoint
import io.github.mrcan321.dijitalsaglik.core.LocationFix
import io.github.mrcan321.dijitalsaglik.core.LocationReport
import io.github.mrcan321.dijitalsaglik.core.Place
import io.github.mrcan321.dijitalsaglik.core.Presence
import io.github.mrcan321.dijitalsaglik.core.ROUTE_DAYS
import io.github.mrcan321.dijitalsaglik.core.RingCommand
import io.github.mrcan321.dijitalsaglik.core.Traffic
import io.github.mrcan321.dijitalsaglik.core.plusFix
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.Executors
import kotlin.math.ceil

/**
 * Telefonun nerede olduğunu izler: konum ve, aile sürümünde, çevredeki Wi-Fi ağları. Yer kurallarını, giriş ve çıkış
 * haberlerini ve yöneticinin haritasını besler.
 *
 * İzinleri [Protection] verir; konum kapalıyken hiçbir şey dinlenmez.
 */
@SuppressLint("MissingPermission")
class Whereabouts(private val app: App) {
    private enum class Mode(val intervalMillis: Long, val quality: Int) {
        OFF(0, LocationRequest.QUALITY_LOW_POWER),
        NORMAL(3 * 60_000L, LocationRequest.QUALITY_BALANCED_POWER_ACCURACY),

        /** Acil durum. */
        LIVE(10_000L, LocationRequest.QUALITY_HIGH_ACCURACY),
    }

    private val locations = app.getSystemService(LocationManager::class.java)

    /** Google, çocuğun telefonundan ağ adı gönderilmesine izin vermez; Play sürümü çevredeki ağlara hiç bakmaz. */
    private val wifi = if (BuildConfig.PLAY) null else app.getSystemService(WifiManager::class.java)
    private val power = app.getSystemService(PowerManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()
    private val listener = LocationListener { onLocation(it) }

    @Volatile
    private var mode: Mode? = null
    private var visibleWifi: List<String> = emptyList()
    private var lastScan = 0L
    private var lastPrecise = 0L
    private var lastPublish = 0L
    private var sentFix: LocationFix? = null
    private var lastRoutePublish = 0L

    /** Silme sürüyorsa veya az önce olmadıysa yenisi bu ana kadar bekler. */
    @Volatile
    private var nextErase = 0L

    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)) executor.execute(::onScan)
        }
    }

    private val provider: String
        get() = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull(locations::hasProvider) ?: LocationManager.PASSIVE_PROVIDER

    /** Her hesapta çağrılır: dinlemeyi duruma göre açar, kapatır veya sıklaştırır. */
    @Synchronized
    fun update(state: LocalState) {
        val now = System.currentTimeMillis()
        // Çağrıyı kişi kendisi başlatır ve konumunun izleneceğini orada okur; ayrıca onay aranmaz.
        val live = state.isSupervised && state.sos.let { it != null && now < it.liveUntilMillis }
        val wanted = when {
            app.protection.locationWorks == false -> Mode.OFF
            live -> Mode.LIVE
            state.sharesLocation -> Mode.NORMAL
            else -> Mode.OFF
        }
        if (wanted != mode) attempt("konum dinleme") { change(wanted) }
        if (wanted == Mode.OFF) {
            if (state.mustEraseLocation && now >= nextErase) erase()
            return
        }

        val places = state.policy.places
        val current = state.presence.forPlaces(places)
        if (current != state.presence) app.store.update { it.copy(presence = it.presence.forPlaces(it.policy.places)) }

        val needsWifi = places.any { it.wifiNames.isNotEmpty() }
        val every = if (!needsWifi) SCAN_FOR_LIST_MILLIS else if (power.isInteractive) SCAN_SCREEN_ON_MILLIS else SCAN_SCREEN_OFF_MILLIS
        if (now - lastScan >= every) scan(now)
        publish()
    }

    private fun change(wanted: Mode) {
        val before = mode
        mode = wanted
        if (before == null || (before == Mode.OFF) != (wanted == Mode.OFF)) app.protection.setLocationForced(wanted != Mode.OFF)
        locations.removeUpdates(listener)
        if (wanted == Mode.OFF) {
            if (before != null && wifi != null) app.unregisterReceiver(scanReceiver)
            app.protection.dropLocationPermission()
            return
        }
        if (wifi != null && (before == null || before == Mode.OFF)) {
            app.registerReceiver(scanReceiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION))
        }
        val request = LocationRequest.Builder(wanted.intervalMillis).setQuality(wanted.quality).build()
        locations.requestLocationUpdates(provider, request, executor, listener)
        askPrecise()
    }

    /** Konum paylaşımı bitti: telefondaki ve sunucudaki konumlar silinir. İnternet yoksa sonra yeniden denenir. */
    private fun erase() {
        nextErase = Long.MAX_VALUE
        sentFix = null
        app.store.writeRoute(null)
        app.store.update { it.copy(presence = Presence(), lastFix = null, locationStored = true) }
        app.scope.launch {
            try {
                app.cloud.deleteLocations(keepFrom = null)
                // Bu arada yeniden açıldıysa yazılan yeni konum da bir gün silinmeli.
                app.store.update { if (it.sharesLocation) it else it.copy(locationStored = false) }
                nextErase = 0
            } catch (e: Exception) {
                Log.w(TAG, "Konumlar silinemedi, yeniden denenecek", e)
                nextErase = System.currentTimeMillis() + ERASE_RETRY_MILLIS
            }
        }
    }

    /** "Şimdi nerede?" */
    fun locate(command: RingCommand?) {
        val state = app.store.value
        if (command == null || command.id == state.answeredLocateId || !state.sharesLocation) return
        app.store.update { it.copy(answeredLocateId = command.id) }
        scan(System.currentTimeMillis())
        askPrecise(answer = true)
    }

    private fun askPrecise(answer: Boolean = false): Unit = attempt("kesin konum") {
        lastPrecise = System.currentTimeMillis()
        val request = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setDurationMillis(PRECISE_WAIT_MILLIS).build()
        locations.getCurrentLocation(provider, request, null, executor) { location ->
            if (location != null) onLocation(location)
            if (answer) {
                lastRoutePublish = 0
                publish(force = true)
            }
        }
    }

    private fun onLocation(location: Location): Unit = attempt("konum") {
        // Sahte konum uygulamalarıyla yer kuralı aşılamasın. Kapatıldıktan sonra gelen cevap da saklanmaz.
        if (location.isMock || mode == Mode.OFF) return@attempt
        val now = System.currentTimeMillis()
        val fix = LocationFix(
            GeoPoint(location.latitude, location.longitude),
            if (location.hasAccuracy()) ceil(location.accuracy).toInt() else UNKNOWN_ACCURACY_METERS,
            now - (SystemClock.elapsedRealtime() - location.elapsedRealtimeNanos / 1_000_000),
        )
        val before = app.store.value.lastFix
        if (fix.atMillis <= (before?.atMillis ?: 0)) return@attempt
        app.store.update { it.copy(lastFix = fix) }
        val moved = changePresence { places -> withFix(places, fix) }
        remember(fix)
        // İlk konum, izin açılırken giden boş kaydın ardından bekletilmesin.
        publish(force = before == null || moved || mode == Mode.LIVE)
        val state = app.store.value
        if (state.presence.isUncertain(state.policy.places, fix) && now - lastPrecise > PRECISE_EVERY_MILLIS) askPrecise()
    }

    private fun scan(now: Long) = attempt("Wi-Fi taraması") {
        lastScan = now
        @Suppress("DEPRECATION")
        wifi?.startScan()
    }

    @Suppress("DEPRECATION")
    private fun nameOf(network: ScanResult): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) network.wifiSsid?.toString()?.removeSurrounding("\"") else network.SSID

    private fun onScan() = attempt("Wi-Fi sonuçları") {
        val oldest = SystemClock.elapsedRealtime() - SCAN_FRESH_MILLIS
        visibleWifi = wifi?.scanResults.orEmpty().filter { it.timestamp / 1000 >= oldest }.sortedByDescending { it.level }
            .mapNotNull { nameOf(it)?.takeIf(String::isNotBlank) }
            .distinct().take(MAX_WIFI_NAMES)
        val visible = visibleWifi.toSet()
        if (changePresence { places -> withScan(places, visible, System.currentTimeMillis()) }) publish(force = true)
    }

    /** @return telefon bir yere girdiyse veya bir yerden çıktıysa true */
    private fun changePresence(change: Presence.(List<Place>) -> Presence): Boolean {
        var before = emptySet<String>()
        var after = emptySet<String>()
        app.store.update { state ->
            if (!state.sharesLocation) return@update state
            val next = state.presence.forPlaces(state.policy.places).change(state.policy.places)
            before = state.presence.placeIds
            after = next.placeIds
            state.copy(presence = next)
        }
        if (before == after) return false
        app.store.value.policy.places.filter { it.notify }.forEach { place ->
            val type = when (place.id) {
                in after - before -> EventType.PLACE_ENTER
                in before - after -> EventType.PLACE_EXIT
                else -> return@forEach
            }
            app.scope.launch { runCatching { app.cloud.reportEvent(type, detail = place.name) } }
        }
        app.supervisor.wake()
        return true
    }

    private fun remember(fix: LocationFix) {
        if (!app.store.value.sharesLocation) return
        val today = LocalDate.now()
        val route = app.store.readRoute()
        if (route?.day != today.toString()) {
            // Gün değişti: dünün son hali gitsin, bir haftadan eskiler silinsin.
            if (route != null) publishRoute(route)
            app.scope.launch { runCatching { app.cloud.deleteLocations(keepFrom = today.minusDays(ROUTE_DAYS - 1L).toString()) } }
        }
        app.store.writeRoute(DayRoute(today.toString(), route?.takeIf { it.day == today.toString() }?.points.orEmpty().plusFix(fix)))
    }

    private fun publish(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val state = app.store.value
        if (!force && !Traffic.isLocationDue(state.lastFix, sentFix, now - lastPublish)) return
        val manager = state.managerUid ?: return
        lastPublish = now
        sentFix = state.lastFix
        if (!state.locationStored) app.store.update { it.copy(locationStored = true) }
        app.cloud.publishLocation(
            manager,
            LocationReport(
                fix = state.lastFix,
                placeIds = state.placeIds,
                batteryPercent = app.getSystemService(BatteryManager::class.java)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 },
                charging = app.getSystemService(BatteryManager::class.java).isCharging,
                wifiNames = visibleWifi,
                sos = state.sos,
                answered = state.answeredLocateId,
            ),
        )
        if (Traffic.isDue(now - lastRoutePublish, Traffic.ACTIVE_MILLIS)) {
            app.store.readRoute()?.let {
                lastRoutePublish = now
                publishRoute(it)
            }
        }
    }

    private fun publishRoute(route: DayRoute) {
        val manager = app.store.value.managerUid ?: return
        if (app.store.value.sharesLocation) app.cloud.publishRoute(manager, route)
    }

    /** Konum servisi hata verirse süre ve kilit hesabı bundan etkilenmemeli. */
    private inline fun attempt(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w(TAG, "Konum adımı başarısız: $name", e)
        }
    }

    private companion object {
        const val ERASE_RETRY_MILLIS = 60_000L
        const val PRECISE_WAIT_MILLIS = 30_000L
        const val PRECISE_EVERY_MILLIS = 5 * 60_000L

        // Android, ön plan servisine 2 dakikada en çok 4 tarama izni verir.
        const val SCAN_SCREEN_ON_MILLIS = 45_000L
        const val SCAN_SCREEN_OFF_MILLIS = 2 * 60_000L
        const val SCAN_FOR_LIST_MILLIS = 30 * 60_000L
        const val SCAN_FRESH_MILLIS = 60_000L
        const val MAX_WIFI_NAMES = 30
        const val UNKNOWN_ACCURACY_METERS = 200
    }
}
