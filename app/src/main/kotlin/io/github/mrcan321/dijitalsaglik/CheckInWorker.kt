package io.github.mrcan321.dijitalsaglik

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Yaklaşık 15 dakikada bir: servis kapanmışsa yeniden başlatır, denetlenen telefonun "buradayım"
 * bilgisini tazeler, anlık bildirim kapalıysa yönetici için istekleri kontrol eder ve haftalık özeti gönderir.
 */
class CheckInWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        GuardService.startIfNeeded(app)
        try {
            if (app.store.value.isSupervised && !app.protection.isLost) {
                app.cloud.reportStatus("active", app.usage.hasAccess)
                app.supervisor.wake()
                app.store.once("eski-kayitlar-${LocalDate.now()}") {
                    app.scope.launch { runCatching { app.cloud.deleteOldRecords() }.onFailure { Log.w(TAG, "Eski kayıtlar silinemedi", it) } }
                }
            }
            app.cloud.flush()
            if (app.store.value.isManager && app.cloud.available) app.managerWatcher.checkOnce()
            if (app.cloud.available) app.digests.sendDue()
        } catch (e: Exception) {
            Log.w(TAG, "Arka plan kontrolü başarısız", e)
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "kontrol",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<CheckInWorker>(15, TimeUnit.MINUTES).build(),
            )
        }
    }
}
