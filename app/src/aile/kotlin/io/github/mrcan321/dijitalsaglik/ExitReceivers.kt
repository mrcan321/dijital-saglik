package io.github.mrcan321.dijitalsaglik

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mrcan321.dijitalsaglik.cloud.EventType
import io.github.mrcan321.dijitalsaglik.device.DeviceOwner
import kotlinx.coroutines.launch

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
                    app.protection.isReady -> "HATA: Device Owner kaldirilamadi, acil cikisi kullanin"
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
 * Ayrı bir süreçte çalışır ve yalnızca [DeviceOwner] kullanır: kayıt dosyası, Firebase ve arayüz bozuk olsa da
 * çalışmalıdır. Buraya başka bağımlılık ekleme. Yöneticiye haberi, yetkinin kalktığını fark eden ana süreç verir.
 */
class RescueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val owner = DeviceOwner(context)
        owner.release()
        resultData = if (owner.isActive) "HATA: Device Owner kaldirilamadi" else "Kilitler ve kisitlamalar kaldirildi"
    }
}

/**
 * Yönetici uygulama yüklemeyi kapattıysa `adb install` da reddedilir. `telefon.sh guncelle` önce bunu çağırır.
 * Kısıtlama, güncellenen uygulama yeniden başlayınca kendiliğinden geri gelir. [RescueReceiver] gibi ayrı süreçte
 * çalışır: bozuk bir sürümün üzerine sağlamı da yüklenebilmelidir.
 */
class AllowUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DeviceOwner(context).setInstallsBlocked(false)
        resultData = "Guncelleme yuklenebilir"
    }
}
