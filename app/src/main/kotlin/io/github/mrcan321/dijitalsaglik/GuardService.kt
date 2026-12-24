package io.github.mrcan321.dijitalsaglik

import android.annotation.SuppressLint
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Sürekli çalışan servis. Rolüne göre kuralları uygular, istekleri dinler veya ikisini birden yapar. */
class GuardService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val supervisor get() = app.supervisor

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
            Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> supervisor.onUserPresent()
            Intent.ACTION_SCREEN_OFF -> supervisor.onScreenOff()
            Intent.ACTION_SHUTDOWN -> supervisor.safety.onShutdown()
            Intent.ACTION_USER_BACKGROUND -> supervisor.safety.onUserSwitched()
            ACTION_SIM_STATE_CHANGED -> supervisor.safety.onSimChanged()
            else -> supervisor.wake()
        }
    }
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = supervisor.onAppsChanged()
    }

    // Tür manifestte tanımlı; lint, derleme çeşidinin ayrı manifesti olduğu için göremiyor.
    @SuppressLint("ForegroundServiceType")
    override fun onCreate() {
        super.onCreate()
        startForeground(
            Notifier.STATUS_ID,
            app.notifier.status("Başlıyor"),
            // Bu tür Android 14'te geldi; öncesinde türsüz başlatılır.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        running = true
        app.notifier.onServiceState(running = true)
        if (app.store.value.canBeSupervised) startSupervising()
        startManaging()
        // Başlatma isteği beklerken gerek kalmamış olabilir; bkz. startIfNeeded.
        if (!isNeeded(app)) stopSelf()
    }

    private var supervising = false

    private fun startSupervising() {
        supervising = true
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_SHUTDOWN)
                addAction(Intent.ACTION_USER_BACKGROUND)
                addAction(ACTION_SIM_STATE_CHANGED)
            },
        )
        registerReceiver(
            packageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            },
        )
        // Güncellemeyle gelen yeni kısıtlamalar da uygulansın.
        if (app.store.value.isSupervised) app.protection.start()

        scope.launch { supervisor.run() }
        keepTrying("telefon belgesi") { app.cloud.ownDevice(app.cloud.signIn()).collect(supervisor::onDeviceDoc) }
        keepTrying("kurallar") { app.cloud.policy(app.cloud.signIn()).filterNotNull().collect(supervisor::onPolicy) }
        keepTrying("komutlar") { app.cloud.control(app.cloud.signIn()).collect(supervisor::onControl) }
        keepTrying("bonus süreler") { app.cloud.bonuses(app.cloud.signIn()).collect(supervisor::onBonuses) }
        keepTrying("mesajlar") {
            app.store.state.map { it.managerUid }.distinctUntilChanged().collectLatest { manager ->
                if (manager != null) app.cloud.messages(app.cloud.signIn(), manager).collect(supervisor::onMessages)
            }
        }
        keepTrying("diğer cihazlar") {
            app.cloud.signIn()
            app.store.state.map { it.siblings.keys }.distinctUntilChanged().collectLatest { ids ->
                coroutineScope { ids.forEach { id -> launch { app.cloud.usage(listOf(id), days = 1).collect { supervisor.onSiblingUsage(id, it) } } } }
            }
        }
        keepTrying("istekler") { app.cloud.requests(app.cloud.signIn()).collect(supervisor::onRequests) }
    }

    private fun startManaging() = keepTrying("yönetilen telefonlar") {
        app.store.state.map { it.isManager && it.instantNotifications }.distinctUntilChanged().collectLatest { active ->
            if (active) {
                if (!app.store.value.isSupervised) app.notifier.updateStatus("İstekler dinleniyor")
                app.managerWatcher.watch()
            }
        }
    }

    /** Giriş yapılamadıysa (örneğin ilk açılışta internet yoksa) bekleyip yeniden dener. */
    private fun keepTrying(name: String, action: suspend () -> Unit) {
        if (!app.cloud.available) return
        scope.launch {
            while (true) {
                try {
                    action()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Bağlantı kurulamadı: $name", e)
                }
                delay(RETRY_MILLIS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        scope.cancel()
        app.notifier.onServiceState(running = false)
        if (supervising) {
            unregisterReceiver(screenReceiver)
            unregisterReceiver(packageReceiver)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val RETRY_MILLIS = 30_000L

        /** Android bu adı genel API'ye koymamış. */
        private const val ACTION_SIM_STATE_CHANGED = "android.intent.action.SIM_STATE_CHANGED"

        /** startForeground çağrıldıktan sonra true. */
        @Volatile
        private var running = false

        private fun isNeeded(app: App): Boolean {
            val state = app.store.value
            // Yetki kalkmış ama bu henüz işlenmemişse de servis gerekir: yöneticiye haber verecek olan odur.
            val supervised = state.canBeSupervised && (app.protection.isReady || state.isSupervised)
            val managing = state.isManager && state.instantNotifications
            return supervised || managing
        }

        fun startIfNeeded(context: Context) {
            if (!isNeeded(context.app)) {
                // Başlatılmış ama henüz startForeground çağırmamış servisi durdurmak uygulamayı çökertir.
                // O durumda onCreate gerek kalmadığını görüp kendini durdurur.
                if (running) context.stopService(Intent(context, GuardService::class.java))
                return
            }
            try {
                context.startForegroundService(Intent(context, GuardService::class.java))
            } catch (e: Exception) {
                // Arka plandan başlatma reddedilebilir; CheckInWorker 15 dakika içinde yeniden dener.
                Log.w(TAG, "Servis başlatılamadı", e)
            }
        }
    }
}
