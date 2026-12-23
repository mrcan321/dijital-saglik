package io.github.mrcan321.dijitalsaglik

import android.net.ConnectivityManager
import android.util.Log
import io.github.mrcan321.dijitalsaglik.cloud.EventType
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/**
 * Denetimi bitirir: yöneticiye haber verir, bütün kısıtlamaları ve yetkiyi kaldırır.
 * @return yöneticiye giden bildirim sunucuya ulaştıysa true
 */
suspend fun release(app: App, reason: EventType): Boolean {
    val notified = try {
        // ADB yayını 10 saniyede bitmezse Android süreci yarıda kapatabilir. İnternet yoksa beklemenin
        // anlamı yok: kayıt kuyrukta kalır, bağlantı gelince gider.
        val online = app.getSystemService(ConnectivityManager::class.java).activeNetwork != null
        withTimeoutOrNull(if (online) 4.seconds else 1.seconds) { app.cloud.reportEvent(reason, protection = "released") } ?: false
    } catch (e: Exception) {
        Log.e(TAG, "Çıkış bildirimi gönderilemedi", e)
        false
    }
    // Kilit alınamasa bile çıkış sürer: takılmış bir hesap yüzünden telefon kilitli kalmamalı.
    val locked = app.supervisor.rulesLock.tryLock(2, TimeUnit.SECONDS)
    try {
        app.supervisor.ringer.stop()
        app.store.update { it.afterRelease() }
        app.protection.release()
    } finally {
        if (locked) app.supervisor.rulesLock.unlock()
    }
    app.protection.dropAllPermissions()
    app.supervisor.wake()
    GuardService.startIfNeeded(app)
    return notified
}
