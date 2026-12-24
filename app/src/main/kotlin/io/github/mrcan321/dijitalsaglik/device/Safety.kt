package io.github.mrcan321.dijitalsaglik.device

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.app
import io.github.mrcan321.dijitalsaglik.cloud.EventType
import io.github.mrcan321.dijitalsaglik.core.Sos
import io.github.mrcan321.dijitalsaglik.core.needsSms
import io.github.mrcan321.dijitalsaglik.core.sosSms
import io.github.mrcan321.dijitalsaglik.ui.clock
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/** Acil durum çağrısı ile pil, SIM ve kapanma uyarıları. */
class Safety(private val app: App) {
    private var permissions: Pair<Boolean, Boolean>? = null
    private var lastSimCheck = 0L
    private var lastSmsTry = 0L

    /** Her hesapta çağrılır. */
    fun update(state: LocalState) = attempt("güvenlik") {
        val now = System.currentTimeMillis()
        val wanted = (state.policy.sosButton && state.policy.sosNumber.isNotBlank()) to state.policy.phoneAlerts
        if (wanted != permissions) {
            app.protection.setPhonePermissions(sms = wanted.first, sim = wanted.second)
            permissions = wanted
        }
        followSos(state, now)
        if (state.policy.phoneAlerts) {
            checkBattery(state)
            if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED && now - lastSimCheck >= SIM_CHECK_MILLIS) {
                lastSimCheck = now
                checkSim(state)
            }
        }
    }

    fun onSimChanged() {
        lastSimCheck = 0
        app.supervisor.wake()
    }

    fun onShutdown() {
        val state = app.store.value
        if (!state.isSupervised || !state.policy.phoneAlerts) return
        // İnternete yetişemezse kayıt telefonda kalır ve açılınca gider.
        app.scope.launch { runCatching { app.cloud.reportEvent(EventType.SHUTDOWN) } }
    }

    /** Kurallar yalnızca uygulamanın kurulu olduğu kullanıcıda işler. */
    fun onUserSwitched() {
        if (!app.store.value.isSupervised) return
        app.scope.launch { runCatching { app.cloud.reportEvent(EventType.USER_SWITCHED) } }
    }

    // --- Acil durum ---

    fun startSos() {
        val state = app.store.value
        val now = System.currentTimeMillis()
        if (!state.isSupervised || !state.policy.sosButton || state.sos.let { it != null && now < it.liveUntilMillis }) return
        val sos = Sos(UUID.randomUUID().toString(), now)
        app.store.update { it.copy(sos = sos) }
        lastSmsTry = 0
        app.scope.launch {
            runCatching { app.cloud.reportEvent(EventType.SOS, detail = sos.id) }.onSuccess { sent ->
                if (sent) app.store.update { it.copy(sosReached = sos.id) }
                app.supervisor.wake()
            }
        }
        app.supervisor.wake()
    }

    /** Kişi "Güvendeyim" dedi. */
    fun endSos() {
        val sos = app.store.value.sos ?: return
        app.store.update { it.copy(sos = null) }
        app.scope.launch { runCatching { app.cloud.reportEvent(EventType.SOS_ENDED, detail = sos.id) } }
        app.supervisor.wake()
    }

    private fun followSos(state: LocalState, now: Long) {
        val sos = state.sos ?: return
        if (now >= sos.liveUntilMillis) {
            app.store.update { if (it.sos?.id == sos.id) it.copy(sos = null) else it }
            return
        }
        val number = state.policy.sosNumber.takeIf { it.isNotBlank() && !BuildConfig.PLAY } ?: return
        val pending = sos.needsSms(now, reachedServer = state.sosReached == sos.id, seen = state.control.sosSeen == sos.id)
        if (!pending || state.sosSmsSent == sos.id || now - lastSmsTry < SMS_RETRY_MILLIS) return
        lastSmsTry = now
        val text = sosSms(state.deviceName ?: "Telefon", state.lastFix, clock(Instant.ofEpochMilli(state.lastFix?.atMillis ?: now)))
        val result = PendingIntent.getBroadcast(
            app, 0, Intent(app, SmsResultReceiver::class.java).putExtra(SmsResultReceiver.SOS_ID, sos.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        app.getSystemService(SmsManager::class.java).sendTextMessage(number, null, text, result, null)
    }

    // --- Pil ve SIM ---

    private fun checkBattery(state: LocalState) {
        val battery = app.getSystemService(BatteryManager::class.java)
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (percent !in 0..100) return
        val (next, warn) = state.battery.next(percent, battery.isCharging)
        app.store.update { it.copy(battery = next) }
        if (warn) app.scope.launch { runCatching { app.cloud.reportEvent(EventType.BATTERY_LOW, detail = "%$percent") } }
    }

    private fun checkSim(state: LocalState) {
        val sims = currentSims() ?: return
        app.store.update { it.copy(sims = sims) }
        if (state.sims == null || state.sims == sims) return
        val detail = if ((sims - state.sims).isNotEmpty()) "Yeni bir SIM kart takıldı." else "SIM kart çıkarıldı."
        app.scope.launch { runCatching { app.cloud.reportEvent(EventType.SIM_CHANGED, detail = detail) } }
    }

    /** Takılı SIM'lerin Android'deki sıra numaraları; aynı kart hep aynı numarayı alır. Kartlar henüz okunmadıysa `null`. */
    @SuppressLint("MissingPermission")
    private fun currentSims(): Set<String>? {
        val phone = app.getSystemService(TelephonyManager::class.java) ?: return null
        val unsettled = setOf(TelephonyManager.SIM_STATE_UNKNOWN, TelephonyManager.SIM_STATE_NOT_READY)
        if ((0 until phone.activeModemCount).any { phone.getSimState(it) in unsettled }) return null
        return app.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList
            .orEmpty().mapTo(HashSet()) { it.subscriptionId.toString() }
    }

    private inline fun attempt(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w(TAG, "Adım başarısız: $name", e)
        }
    }

    private companion object {
        const val SIM_CHECK_MILLIS = 60_000L
        const val SMS_RETRY_MILLIS = 60_000L
    }
}

/** Acil durum SMS'inin gidip gitmediği. Gitmediyse çağrı sürdükçe yeniden denenir. */
class SmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(SOS_ID) ?: return
        if (resultCode != Activity.RESULT_OK) {
            Log.w(TAG, "Acil durum SMS'i gitmedi: $resultCode")
            return
        }
        context.app.store.update { it.copy(sosSmsSent = id) }
        context.app.supervisor.wake()
    }

    companion object {
        const val SOS_ID = "sos"
    }
}
