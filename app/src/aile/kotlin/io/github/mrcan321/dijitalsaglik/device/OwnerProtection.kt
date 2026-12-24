package io.github.mrcan321.dijitalsaglik.device

import android.util.Log
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.ClockReading
import io.github.mrcan321.dijitalsaglik.core.Evaluation
import io.github.mrcan321.dijitalsaglik.ui.LockActivity

fun createProtection(app: App): Protection = OwnerProtection(app)

/** Kuralları Device Owner yetkisiyle uygular. */
class OwnerProtection(private val app: App) : Protection {
    private val owner = DeviceOwner(app)
    private val web = WebGuard(app, owner)
    private val suspended = HashSet<String>()
    private val hidden = HashSet<String>()

    @Volatile
    private var syncAllLocks = true

    /** Son uygulanan telefon ayarları; değişmedikçe sisteme yeniden yazılmaz. */
    private var settings: PhoneSettings? = null

    private data class PhoneSettings(val cameraOff: Boolean, val installsBlocked: Boolean, val uninstallsBlocked: Boolean)

    override val isReady: Boolean get() = owner.isActive
    override val isLost: Boolean get() = !owner.isActive
    override val lockWorks: Boolean? get() = null
    override val locationWorks: Boolean? get() = null
    override fun readClock(): ClockReading? = null
    override val hasOtherProfile: Boolean? get() = null
    override val modes: QuietModes get() = owner.modes
    override val internetCut: Boolean get() = web.internetCut
    override val filterWorks: Boolean? get() = web.filterWorks

    override fun start() {
        syncAllLocks = true
        owner.apply()
    }

    override fun enforce(evaluation: Evaluation, entries: List<AppEntry>, appsChanged: Boolean, nowMillis: Long): Set<String> {
        if (appsChanged) syncAllLocks = true
        val justClosed = applyLocks(evaluation)
        applySettings(evaluation)
        modes.keep(evaluation.quiet, evaluation.grayscale, nowMillis)
        web.update(evaluation, entries, appsChanged, nowMillis)
        return justClosed
    }

    override fun showLockScreen(packageName: String) = app.startActivity(LockActivity.intent(app, packageName))

    override fun forget() {
        suspended.clear()
        syncAllLocks = true
        settings = null
        web.stop()
    }

    override fun release() = owner.release()
    override fun hiddenPackages(): Set<String> = owner.hiddenPackages()
    override fun setLocationForced(on: Boolean) = owner.setLocationForced(on)
    override fun dropLocationPermission() = owner.dropLocationPermission()
    override fun dropAllPermissions() = owner.dropAllPermissions()
    override fun setPhonePermissions(sms: Boolean, sim: Boolean) = owner.setPhonePermissions(sms, sim)
    override fun setStepPermission(on: Boolean) = owner.setStepPermission(on)

    /** @return bu adımda kilitlenen uygulamalar */
    private fun applyLocks(evaluation: Evaluation): Set<String> {
        if (syncAllLocks) {
            syncAllLocks = false
            suspended.clear()
            suspended += evaluation.decisions.keys.filter(owner::isSuspended)
            hidden.clear()
            hidden += owner.hiddenPackages()
        }
        val wanted = evaluation.blockedPackages
        // Android gizli uygulamanın kilidini değiştirmez: önce göster, sonra kilitle veya aç, en son gizle.
        (hidden - evaluation.hiddenPackages).forEach { if (owner.setHidden(it, false)) hidden -= it }
        val toOpen = suspended - wanted
        val toClose = wanted - suspended - hidden
        val stillClosed = owner.setSuspended(toOpen, false)
        val refused = owner.setSuspended(toClose, true)
        if (refused.isNotEmpty()) Log.w(TAG, "Sistem kilitlemeyi reddetti: $refused")
        suspended.removeAll(toOpen - stillClosed)
        suspended += toClose - refused
        (evaluation.hiddenPackages - hidden).forEach { if (owner.setHidden(it, true)) hidden += it }
        return toClose - refused
    }

    private fun applySettings(evaluation: Evaluation) {
        val policy = evaluation.policy
        val wanted = PhoneSettings(evaluation.cameraOff, policy.installsBlocked, policy.uninstallsBlocked)
        if (wanted == settings) return
        settings = wanted
        if (owner.cameraOff != wanted.cameraOff) owner.cameraOff = wanted.cameraOff
        owner.setInstallsBlocked(wanted.installsBlocked)
        owner.setUninstallsBlocked(wanted.uninstallsBlocked)
    }
}
