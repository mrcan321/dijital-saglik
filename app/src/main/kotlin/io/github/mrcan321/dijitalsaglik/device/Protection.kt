package io.github.mrcan321.dijitalsaglik.device

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.UserManager
import android.util.Log
import io.github.mrcan321.dijitalsaglik.AdminReceiver
import io.github.mrcan321.dijitalsaglik.TAG
import java.util.concurrent.locks.ReentrantLock

/** Device Owner yetkisiyle yapılan her şey. Bu yetki yoksa hiçbiri çalışmaz. */
class Protection(private val context: Context) {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(context, AdminReceiver::class.java)

    /**
     * Kilit hesabı ile çıkış aynı anda çalışmasın diye. Yoksa çıkış uygulamaları açtıktan hemen sonra
     * yarım kalmış bir hesap onları yeniden kilitleyebilir ve açacak yetki kalmazdı.
     */
    val lock = ReentrantLock()

    val isDeviceOwner: Boolean get() = dpm.isDeviceOwnerApp(context.packageName)

    /**
     * Standart bir kullanıcının kısıtlamaları aşmasını engeller.
     *
     * DISALLOW_DEBUGGING_FEATURES bilerek YOK: ADB, ailenin çıkış kapısıdır ve her zaman açık kalmalıdır.
     */
    fun apply() {
        if (!isDeviceOwner) return
        RESTRICTIONS.forEach { step("kısıtlama $it") { dpm.addUserRestriction(admin, it) } }
        step("saat") {
            dpm.setAutoTimeEnabled(admin, true)
            dpm.setAutoTimeZoneEnabled(admin, true)
        }
        step("kaldırma engeli") { dpm.setUninstallBlocked(admin, context.packageName, true) }
        step("zorla durdurma engeli") { dpm.setUserControlDisabledPackages(admin, listOf(context.packageName)) }
        step("bildirim izni") {
            dpm.setPermissionGrantState(
                admin,
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
                DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
            )
        }
        // Kilitli bir uygulamaya dokunulduğunda Android'in gösterdiği pencerede çıkar.
        step("destek mesajı") {
            dpm.setShortSupportMessage(
                admin,
                "Bu uygulama şu an kapalı. Sebebini görmek veya ek süre istemek için Dijital Sağlık uygulamasını aç.",
            )
        }
    }

    /** Uygulamaları kilitler veya açar. Sistemin kilitlemeyi reddettiği paketleri döner. */
    fun setSuspended(packages: Collection<String>, suspended: Boolean): Set<String> {
        if (packages.isEmpty()) return emptySet()
        return try {
            dpm.setPackagesSuspended(admin, packages.toTypedArray(), suspended).toSet()
        } catch (e: Exception) {
            Log.e(TAG, "Kilit değiştirilemedi: $packages", e)
            packages.toSet()
        }
    }

    fun isSuspended(packageName: String): Boolean =
        runCatching { dpm.isPackageSuspended(admin, packageName) }.getOrDefault(false)

    /**
     * Bütün kısıtlamaları ve Device Owner yetkisini kaldırır. Adımlardan biri hata verse de
     * sonrakiler çalışır; en sondaki yetki bırakma adımı ne olursa olsun denenir.
     */
    fun release() {
        if (!isDeviceOwner) return
        openAll()
        RESTRICTIONS.forEach { step("kısıtlama $it") { dpm.clearUserRestriction(admin, it) } }
        step("kaldırma engeli") { dpm.setUninstallBlocked(admin, context.packageName, false) }
        step("zorla durdurma engeli") { dpm.setUserControlDisabledPackages(admin, emptyList()) }
        step("destek mesajı") { dpm.setShortSupportMessage(admin, null) }
        // Bu sırada başka bir hesap yeniden kilitlemiş olabilir. Yetki bırakıldıktan sonra kilitli kalan
        // uygulamayı ADB dahil hiçbir şey açamaz, o yüzden son anda bir kez daha bakılır.
        openAll()
        step("Device Owner") {
            @Suppress("DEPRECATION")
            dpm.clearDeviceOwnerApp(context.packageName)
        }
    }

    private fun openAll() = step("kilitleri açma") {
        val suspended = context.packageManager.getInstalledPackages(0).map { it.packageName }.filter(::isSuspended)
        setSuspended(suspended, false)
    }

    private inline fun step(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.e(TAG, "Adım başarısız: $name", e)
        }
    }

    companion object {
        /** Android bu adı genel API'ye koymamış; tanımayan sürüm yok sayar. */
        private const val DISALLOW_ADD_CLONE_PROFILE = "no_add_clone_profile"

        val RESTRICTIONS = listOf(
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_CONFIG_DATE_TIME,
            // Başka kullanıcı, gizli alan veya kopya uygulama profilinde kurallar geçerli olmazdı.
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_ADD_PRIVATE_PROFILE,
            DISALLOW_ADD_CLONE_PROFILE,
        )
    }
}
