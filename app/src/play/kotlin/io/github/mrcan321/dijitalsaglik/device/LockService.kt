package io.github.mrcan321.dijitalsaglik.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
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
        cover(packageName)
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
        instance = null
        app.supervisor.wake()
        super.onDestroy()
    }

    companion object {
        /** Sistem bağlıyken dolu. Servis kendisi boşaltır. */
        @SuppressLint("StaticFieldLeak")
        @Volatile
        var instance: LockService? = null
            private set

        /** Kişi izni açmak için ayarlara gönderildi; izin açılınca uygulama kendiliğinden geri gelir. */
        var settingUp = false

        fun isEnabled(context: Context): Boolean = context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName == context.packageName }
    }
}
