package io.github.mrcan321.dijitalsaglik

import android.app.Application
import android.content.Context
import android.util.Log
import io.github.mrcan321.dijitalsaglik.cloud.Cloud
import io.github.mrcan321.dijitalsaglik.cloud.ManagerWatcher
import io.github.mrcan321.dijitalsaglik.device.AppCatalog
import io.github.mrcan321.dijitalsaglik.device.Supervisor
import io.github.mrcan321.dijitalsaglik.device.UsageReader
import io.github.mrcan321.dijitalsaglik.device.createProtection
import io.github.mrcan321.dijitalsaglik.ui.TileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

const val TAG = "DijitalSaglik"

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store by lazy { LocalStore(this) }
    val protection by lazy { createProtection(this) }
    val cloud by lazy { Cloud(this) }
    val catalog by lazy { AppCatalog(this) }
    val usage by lazy { UsageReader(this) }
    val notifier by lazy { Notifier(this) }
    val supervisor by lazy { Supervisor(this) }
    val managerWatcher by lazy { ManagerWatcher(this) }
    val digests by lazy { Digests(this) }
    val sosAlarm by lazy { SosAlarm(this) }
    val tiles by lazy { TileStore(this) }

    override fun onCreate() {
        super.onCreate()
        // Kurtarma süreci (RescueReceiver) uygulamanın hiçbir parçasını başlatmamalı.
        if (getProcessName() != packageName) return
        // Burada oluşan bir hata ADB çıkışını da çalışmaz hale getirirdi; o yüzden hiçbir şey dışarı sızmaz.
        try {
            notifier.createChannels()
            CheckInWorker.schedule(this)
            GuardService.startIfNeeded(this)
        } catch (e: Exception) {
            Log.e(TAG, "Başlangıç hatası", e)
        }
    }
}

val Context.app: App get() = applicationContext as App
