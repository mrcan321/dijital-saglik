package io.github.mrcan321.dijitalsaglik.device

import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.ClockReading
import io.github.mrcan321.dijitalsaglik.core.Evaluation
import java.util.TimeZone

fun createProtection(app: App): Protection = PlayProtection(app)

/**
 * Kuralları kişinin verdiği izinlerle uygular. İzinler geri alınabilir: o zaman kurallar silinmez, izin
 * açılana kadar bekler ve yönetici haberdar olur.
 */
class PlayProtection(private val app: App) : Protection {
    /** Açılırsa yerine kilit ekranı gelecek uygulamalar. */
    @Volatile
    var blocked: Set<String> = emptySet()
        private set

    override val modes by lazy { QuietModes(app) }

    override val isReady: Boolean get() = lockWorks
    override val isLost: Boolean get() = false
    override val lockWorks: Boolean get() = LockService.isEnabled(app)
    override val locationWorks: Boolean
        get() = LOCATION_PERMISSIONS.all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } &&
            app.getSystemService(LocationManager::class.java).isLocationEnabled

    /** SIM'siz cihazda saat dilimi kendiliğinden ayarlanamayabilir ve ayarı da görünmez; orada aranmaz. */
    override fun readClock(): ClockReading {
        fun isOn(setting: String) = Settings.Global.getInt(app.contentResolver, setting, 1) == 1
        val network = app.getSystemService(ConnectivityManager::class.java).run { getNetworkCapabilities(activeNetwork) }
        return ClockReading(
            automatic = isOn(Settings.Global.AUTO_TIME) &&
                (isOn(Settings.Global.AUTO_TIME_ZONE) || !app.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)),
            online = network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            wallMillis = System.currentTimeMillis(),
            elapsedMillis = SystemClock.elapsedRealtime(),
            boot = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0),
            zone = TimeZone.getDefault().id,
        )
    }

    /** Gizli Alan, iş profili veya kopya uygulama. Oradaki kullanım bu uygulamaya görünmez. */
    override val hasOtherProfile: Boolean get() = app.getSystemService(UserManager::class.java).userProfiles.size > 1

    override val internetCut: Boolean get() = false
    override val filterWorks: Boolean? get() = null

    override fun start() = Unit

    /** Ekranda kalan kapalı uygulama her hesapta yeniden örtülür; açılış olayı kaçmış olabilir. */
    override fun enforce(evaluation: Evaluation, entries: List<AppEntry>, appsChanged: Boolean, nowMillis: Long): Set<String> {
        blocked = evaluation.blockedPackages
        modes.keep(evaluation.quiet, evaluation.grayscale, nowMillis)
        return blocked
    }

    /** İzin kapalıysa Android arka plandan ekran açtırmaz. */
    override fun showLockScreen(packageName: String) {
        LockService.instance?.cover(packageName)
    }

    override fun forget() {
        blocked = emptySet()
    }

    override fun release() {
        blocked = emptySet()
        modes.clear()
        LockService.instance?.disableSelf()
    }

    override fun hiddenPackages(): Set<String> = emptySet()
    override fun setLocationForced(on: Boolean) = Unit
    override fun dropLocationPermission() = Unit
    override fun dropAllPermissions() = Unit
    override fun setPhonePermissions(sms: Boolean, sim: Boolean) = Unit
    override fun setStepPermission(on: Boolean) = Unit

    private companion object {
        val LOCATION_PERMISSIONS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }
}
