package io.github.mrcan321.dijitalsaglik

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.util.Log
import io.github.mrcan321.dijitalsaglik.cloud.EventType
import io.github.mrcan321.dijitalsaglik.device.Protection
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/**
 * ADB çıkış kapısı:
 *
 *     adb shell am broadcast -n io.github.mrcan321.dijitalsaglik/.ReleaseReceiver
 *
 * Önce yöneticiye haber verir, sonra bütün kısıtlamaları kaldırır. İnternet yoksa da çıkış çalışır.
 */
class ReleaseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        val pending = goAsync()
        app.scope.launch {
            try {
                val notified = release(app, EventType.ADB_RELEASE)
                pending.resultData = when {
                    app.protection.isDeviceOwner -> "HATA: Device Owner kaldirilamadi, acil cikisi kullanin"
                    notified -> "Koruma kaldirildi, yoneticiye bildirildi"
                    else -> "Koruma kaldirildi, yoneticiye bildirim internet gelince gidecek"
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * Uygulama bozulduğunda kilitleri açan en kısa yol:
 *
 *     adb shell am broadcast -n io.github.mrcan321.dijitalsaglik/.RescueReceiver
 *
 * Ayrı bir süreçte çalışır ve yalnızca [Protection] kullanır: kayıt dosyası, Firebase ve arayüz bozuk olsa da
 * çalışmalıdır. Buraya başka bağımlılık ekleme. Yöneticiye haberi, yetkinin kalktığını fark eden ana süreç verir.
 */
class RescueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val protection = Protection(context)
        protection.release()
        resultData = if (protection.isDeviceOwner) "HATA: Device Owner kaldirilamadi" else "Kilitler ve kisitlamalar kaldirildi"
    }
}

/**
 * Yönetici uygulama yüklemeyi kapattıysa `adb install` da reddedilir. `telefon.sh guncelle` önce bunu çağırır.
 * Kısıtlama, güncellenen uygulama yeniden başlayınca kendiliğinden geri gelir. [RescueReceiver] gibi ayrı süreçte
 * çalışır: bozuk bir sürümün üzerine sağlamı da yüklenebilmelidir.
 */
class AllowUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Protection(context).setInstallsBlocked(false)
        resultData = "Guncelleme yuklenebilir"
    }
}

/** @return yöneticiye giden bildirim sunucuya ulaştıysa true */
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
    val locked = app.protection.lock.tryLock(2, TimeUnit.SECONDS)
    try {
        app.supervisor.ringer.stop()
        app.store.update { it.afterRelease() }
        app.protection.release()
    } finally {
        if (locked) app.protection.lock.unlock()
    }
    app.protection.dropAllPermissions()
    app.supervisor.wake()
    GuardService.startIfNeeded(app)
    return notified
}
