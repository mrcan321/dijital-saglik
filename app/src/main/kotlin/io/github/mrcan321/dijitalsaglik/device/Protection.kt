package io.github.mrcan321.dijitalsaglik.device

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.UserManager
import android.util.Log
import io.github.mrcan321.dijitalsaglik.AdminReceiver
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.core.BrowserRules
import org.json.JSONArray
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

    /** Konum açıkken kişi telefonun konumunu kapatamaz. */
    fun setLocationForced(on: Boolean) {
        if (!isDeviceOwner) return
        LOCATION_PERMISSIONS.forEach { permission(it, on) }
        if (on) {
            step("konumu açma") { dpm.setLocationEnabled(admin, true) }
            step("konum kısıtlaması") { dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_LOCATION) }
        } else {
            step("konum kısıtlaması") { dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_LOCATION) }
        }
    }

    /** Artık gerekmeyen konum iznini bırakır. Android bunu uygulama bir sonraki kapanışında yapar. */
    fun dropLocationPermission() = drop(LOCATION_PERMISSIONS)

    /** Denetim bitti: hiçbir izne gerek kalmadı. */
    fun dropAllPermissions() = drop(
        LOCATION_PERMISSIONS + Manifest.permission.SEND_SMS + Manifest.permission.READ_PHONE_STATE +
            Manifest.permission.ACTIVITY_RECOGNITION + Manifest.permission.CAMERA,
    )

    private fun drop(permissions: List<String>) = step("izinleri bırakma") {
        val held = permissions.filter { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (held.isNotEmpty()) context.revokeSelfPermissionsOnKill(held)
    }

    /** Acil durum SMS'i ve SIM uyarısı için. */
    fun setPhonePermissions(sms: Boolean, sim: Boolean) {
        if (!isDeviceOwner) return
        permission(Manifest.permission.SEND_SMS, sms)
        permission(Manifest.permission.READ_PHONE_STATE, sim)
    }

    /** Yürüyerek süre kazanma için adım sayacı. */
    fun setStepPermission(on: Boolean) {
        if (isDeviceOwner) permission(Manifest.permission.ACTIVITY_RECOGNITION, on)
    }

    /**
     * Verilen izni kişi değiştiremez. Geri alırken DENIED kullanılmaz: Android, izni reddedilen uygulamayı
     * o anda kapatır ve ADB çıkışı yarıda kalırdı.
     */
    private fun permission(name: String, granted: Boolean) = step("izin $name") {
        val state = if (granted) DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED else DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
        if (!dpm.setPermissionGrantState(admin, context.packageName, name, state)) Log.w(TAG, "İzin değiştirilemedi: $name")
    }

    var cameraOff: Boolean
        get() = runCatching { dpm.getCameraDisabled(admin) }.getOrDefault(false)
        set(off) = step("kamera") { dpm.setCameraDisabled(admin, off) }

    /** Bildirim sessizliği ve renksiz ekran. */
    val modes = QuietModes(context)

    /** Uygulama yükleme ve güncelleme, ADB dahil, tümden kapanır. */
    fun setInstallsBlocked(blocked: Boolean) = restrict(UserManager.DISALLOW_INSTALL_APPS, blocked)

    fun setUninstallsBlocked(blocked: Boolean) = restrict(UserManager.DISALLOW_UNINSTALL_APPS, blocked)

    /** Gizlenmiş uygulamalar. Android bunları "yüklü değil" gibi gösterir. */
    fun hiddenPackages(): Set<String> {
        if (!isDeviceOwner) return emptySet()
        return context.packageManager.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES).map { it.packageName }
            .filterTo(HashSet()) { runCatching { dpm.isApplicationHidden(admin, it) }.getOrDefault(false) }
    }

    /** @return işlem başarılıysa true */
    fun setHidden(packageName: String, hidden: Boolean): Boolean = try {
        dpm.setApplicationHidden(admin, packageName, hidden)
    } catch (e: Exception) {
        Log.e(TAG, "Gizleme değiştirilemedi: $packageName", e)
        false
    }

    // --- İnternet ---

    /** [InternetCutService]'e kişinin onayını sormadan VPN kurma yetkisi verir. */
    fun setOwnVpn(on: Boolean) = step("kendi VPN'i") {
        val ours = dpm.getAlwaysOnVpnPackage(admin) == context.packageName
        // Son değer false: uygulama bozulursa telefon internetsiz kalmaz.
        if (on && !ours) dpm.setAlwaysOnVpnPackage(admin, context.packageName, false)
        if (!on && ours) dpm.setAlwaysOnVpnPackage(admin, null, false)
    }

    fun setVpnBlocked(blocked: Boolean) = restrict(UserManager.DISALLOW_CONFIG_VPN, blocked)

    /** Chrome bu kuralları açıkken de hemen uygular. */
    fun setBrowserRules(rules: BrowserRules) = step("Chrome kuralları") {
        val bundle = Bundle()
        if (rules.blocked.isNotEmpty()) bundle.putString("URLBlocklist", JSONArray(rules.blocked).toString())
        if (rules.allowed.isNotEmpty()) bundle.putString("URLAllowlist", JSONArray(rules.allowed).toString())
        if (rules.safeSearch) {
            bundle.putBoolean("ForceGoogleSafeSearch", true)
            bundle.putInt("ForceYouTubeRestrict", YOUTUBE_STRICT)
        }
        if (rules.systemDnsOnly) bundle.putString("DnsOverHttpsMode", "off")
        dpm.setApplicationRestrictions(admin, CHROME, bundle)
    }

    val hasFamilyDns: Boolean get() = runCatching { dpm.getGlobalPrivateDnsHost(admin) == FAMILY_DNS }.getOrDefault(false)

    fun blockDnsSettings() = restrict(UserManager.DISALLOW_CONFIG_PRIVATE_DNS, true)

    /** Sunucuya bağlanmayı dener, ana iş parçacığında çağrılmaz. Ulaşılamazsa hiçbir şey değişmez. */
    fun useFamilyDns() = step("aile DNS'i") {
        val result = dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, FAMILY_DNS)
        if (result != DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR) Log.w(TAG, "Aile DNS'i ayarlanamadı: $result")
    }

    fun clearFamilyDns() {
        if (hasFamilyDns) step("aile DNS'i") { dpm.setGlobalPrivateDnsModeOpportunistic(admin) }
        restrict(UserManager.DISALLOW_CONFIG_PRIVATE_DNS, false)
    }

    private fun restrict(name: String, on: Boolean) = step("kısıtlama $name") {
        if (on) dpm.addUserRestriction(admin, name) else dpm.clearUserRestriction(admin, name)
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
        cameraOff = false
        setLocationForced(false)
        setPhonePermissions(sms = false, sim = false)
        setStepPermission(false)
        setOwnVpn(false)
        setVpnBlocked(false)
        setBrowserRules(BrowserRules(emptyList(), emptyList(), safeSearch = false, systemDnsOnly = false))
        clearFamilyDns()
        setInstallsBlocked(false)
        setUninstallsBlocked(false)
        modes.clear()
        // Bu sırada başka bir hesap yeniden kilitlemiş olabilir. Yetki bırakıldıktan sonra kilitli kalan
        // uygulamayı ADB dahil hiçbir şey açamaz, o yüzden son anda bir kez daha bakılır.
        openAll()
        step("Device Owner") {
            @Suppress("DEPRECATION")
            dpm.clearDeviceOwnerApp(context.packageName)
        }
    }

    private fun openAll() = step("kilitleri açma") {
        // Gizli uygulama da kilitli kalan gibidir: yetki gidince geri getirecek kimse kalmaz.
        hiddenPackages().forEach { setHidden(it, false) }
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
        const val CHROME = "com.android.chrome"

        /** Yetişkin ve zararlı siteleri açmayan ücretsiz DNS. */
        private const val FAMILY_DNS = "family.cloudflare-dns.com"
        private const val YOUTUBE_STRICT = 2

        /** Android bu adı genel API'ye koymamış; tanımayan sürüm yok sayar. */
        private const val DISALLOW_ADD_CLONE_PROFILE = "no_add_clone_profile"

        private val LOCATION_PERMISSIONS = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        )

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
