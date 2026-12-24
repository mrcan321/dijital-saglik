package io.github.mrcan321.dijitalsaglik.device

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import io.github.mrcan321.dijitalsaglik.GuardService
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.app
import io.github.mrcan321.dijitalsaglik.ui.LockActivity
import io.github.mrcan321.dijitalsaglik.ui.MainActivity

/**
 * Kapalı bir uygulama açılınca yerine kilit ekranını koyar. Android bunu Device Owner olmayan bir uygulamaya
 * yalnızca erişilebilirlik izniyle yaptırır. Ekranın içeriğini okuma yetkisi bilerek istenmez.
 */
class LockService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val protection get() = app.protection as PlayProtection

    override fun onServiceConnected() {
        instance = this
        // Telefon yeniden açılınca sistem bu servisi kendisi başlatır; diğer servis de ona yaslanır.
        GuardService.startIfNeeded(this)
        app.supervisor.wake()
        if (settingUp) {
            settingUp = false
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val packageName = event.packageName?.toString() ?: return
        if (packageName !in protection.blocked) return
        // Baloncuk, küçük pencere ve klavye de olay üretir; onlar yüzünden başka uygulamanın üstü örtülmemeli.
        val activity = event.className?.let { ComponentName(packageName, it.toString()) } ?: return
        if (runCatching { packageManager.getActivityInfo(activity, 0) }.isFailure) return
        if (isInFront(packageName)) return cover(packageName)
        // Kullanım kaydı olaydan biraz geç yazılmış olabilir.
        handler.postDelayed({ if (packageName in protection.blocked && isInFront(packageName)) cover(packageName) }, RECHECK_MILLIS)
    }

    /**
     * Yavaş bir uygulamanın olayı, kişi açık kalan başka bir uygulamaya geçtikten sonra da gelebilir. O zaman kilit
     * ekranı örneğin telefon görüşmesinin üstünü örterdi. Kullanım kaydı yoksa önde sayılır.
     */
    private fun isInFront(packageName: String): Boolean {
        val now = System.currentTimeMillis()
        val events = getSystemService(UsageStatsManager::class.java).queryEvents(now - RECENT_MILLIS, now + CLOCK_SKEW_MILLIS) ?: return true
        val event = UsageEvents.Event()
        var inFront = true
        while (events.getNextEvent(event)) {
            if (event.packageName != packageName) continue
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) inFront = true
            if (event.eventType == UsageEvents.Event.ACTIVITY_PAUSED) inFront = false
        }
        return inFront
    }

    /** Ana ekrana dönmek yerine üstü örtülür: ana ekran, video uygulamalarını küçük pencereye geçirir. */
    fun cover(packageName: String) {
        try {
            startActivity(LockActivity.intent(this, packageName).addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION))
        } catch (e: Exception) {
            Log.w(TAG, "Kilit ekranı gösterilemedi, ana ekrana dönülüyor", e)
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        instance = null
        app.supervisor.wake()
        super.onDestroy()
    }

    companion object {
        private const val RECENT_MILLIS = 10_000L

        /** Android olayların zamanını telefonun saatinden 2 saniyeye kadar ileri yazabilir. */
        private const val CLOCK_SKEW_MILLIS = 2_001L
        private const val RECHECK_MILLIS = 500L

        /** Sistem bağlıyken dolu. Servis kendisi boşaltır. */
        @SuppressLint("StaticFieldLeak")
        @Volatile
        var instance: LockService? = null
            private set

        /** Kişi izni açmak için ayarlara gönderildi; izin açılınca uygulama kendiliğinden geri gelir. */
        var settingUp = false

        /** Kişinin verdiği izin ayardan okunur: çalışan hizmetlerin listesi, Android onları kısa süre durdurunca boşalır. */
        fun isEnabled(context: Context): Boolean =
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                .split(':')
                .any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
    }
}
