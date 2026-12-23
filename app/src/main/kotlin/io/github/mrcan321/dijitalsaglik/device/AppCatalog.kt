package io.github.mrcan321.dijitalsaglik.device

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import io.github.mrcan321.dijitalsaglik.core.AppCategory
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.AppKind
import kotlinx.serialization.Serializable

/** Telefondaki bir uygulama. Yöneticiye de bu haliyle gönderilir. */
@Serializable
data class InstalledApp(
    val packageName: String,
    val label: String,
    val kind: AppKind,
    /** Koruma başladığında vardı veya sistemle geldi. */
    val preinstalled: Boolean,
    /** Chrome dışında bir tarayıcı. */
    val otherBrowser: Boolean = false,
    val category: AppCategory? = null,
) {
    fun toEntry() = AppEntry(packageName, kind, preinstalled, otherBrowser = otherBrowser, category = category)
}

class AppCatalog(private val context: Context) {
    private val pm = context.packageManager

    val homePackages: Set<String>
        get() {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val default = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            return systemHandlers(intent) + setOfNotNull(default)
        }

    /**
     * Simgesi olan bütün uygulamalar ve kullanıcının yükledikleri.
     * @param hidden bizim gizlediklerimiz; Android bunları listelemez ama telefondadırlar
     */
    fun load(baseline: Set<String>, hidden: Set<String> = emptySet()): List<InstalledApp> {
        val launchable = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            0,
        ).mapTo(HashSet()) { it.activityInfo.packageName }
        val core = corePackages()
        val phone = phonePackages()
        val browsers = browserPackages()
        val concealed = hidden.mapNotNull { runCatching { pm.getApplicationInfo(it, PackageManager.MATCH_UNINSTALLED_PACKAGES) }.getOrNull() }
        return (pm.getInstalledApplications(0).filter { it.packageName in launchable || !it.isSystem } + concealed)
            .distinctBy { it.packageName }
            .map { info ->
                val pkg = info.packageName
                InstalledApp(
                    packageName = pkg,
                    label = pm.getApplicationLabel(info).toString(),
                    kind = when (pkg) {
                        in core -> AppKind.CORE
                        in phone -> AppKind.PHONE
                        in KnownApps.MAPS -> AppKind.MAPS
                        in KnownApps.BANKS -> AppKind.BANK
                        else -> AppKind.NORMAL
                    },
                    preinstalled = info.isSystem || pkg in baseline || pkg == context.packageName,
                    otherBrowser = pkg in browsers && pkg != Protection.CHROME,
                    category = categoryOf(info),
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    fun isInstalled(packageName: String): Boolean =
        runCatching { pm.getApplicationInfo(packageName, 0) }.isSuccess

    private fun categoryOf(info: ApplicationInfo): AppCategory? {
        if (info.packageName in KnownApps.CATEGORIES) return KnownApps.CATEGORIES[info.packageName]
        return when (info.category) {
            ApplicationInfo.CATEGORY_GAME -> AppCategory.GAME
            ApplicationInfo.CATEGORY_SOCIAL -> AppCategory.SOCIAL
            ApplicationInfo.CATEGORY_VIDEO -> AppCategory.VIDEO
            ApplicationInfo.CATEGORY_AUDIO -> AppCategory.MUSIC
            ApplicationInfo.CATEGORY_NEWS -> AppCategory.NEWS
            else -> null
        }
    }

    private fun corePackages(): Set<String> {
        val settings = pm.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName
        // Saat uygulaması kilitlenirse sabah alarmı çalmaz.
        val clock = systemHandlers(Intent(AlarmClock.ACTION_SHOW_ALARMS))
        val keyboards = context.getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList.map { it.packageName }
        val accessibility = context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .mapNotNull { it.resolveInfo?.serviceInfo?.applicationInfo }
            .filter { it.isSystem }
            .map { it.packageName }
        return KnownApps.SYSTEM + context.packageName + homePackages + clock + keyboards + accessibility +
            listOfNotNull(settings)
    }

    private fun phonePackages(): Set<String> {
        val telecom = context.getSystemService(TelecomManager::class.java)
        return KnownApps.CONTACTS + setOfNotNull(
            telecom?.defaultDialerPackage,
            telecom?.systemDialerPackage,
            Telephony.Sms.getDefaultSmsPackage(context),
        )
    }

    /** Belirli bir siteye değil, her adrese bakan uygulamalar. */
    private fun browserPackages(): Set<String> {
        val anySite = Intent(Intent.ACTION_VIEW, Uri.fromParts("http", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
        return pm.queryIntentActivities(anySite, PackageManager.MATCH_ALL).mapTo(HashSet()) { it.activityInfo.packageName }
    }

    private fun systemHandlers(intent: Intent): Set<String> =
        pm.queryIntentActivities(intent, 0).map { it.activityInfo.applicationInfo }
            .filter { it.isSystem }.mapTo(HashSet()) { it.packageName }

    private val ApplicationInfo.isSystem: Boolean
        get() = flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
}
