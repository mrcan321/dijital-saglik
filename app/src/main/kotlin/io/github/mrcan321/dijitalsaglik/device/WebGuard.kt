package io.github.mrcan321.dijitalsaglik.device

import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.BrowserRules
import io.github.mrcan321.dijitalsaglik.core.Evaluation
import io.github.mrcan321.dijitalsaglik.core.WebPolicy
import io.github.mrcan321.dijitalsaglik.core.browserRules
import io.github.mrcan321.dijitalsaglik.core.losesInternet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** İnternet kurallarını telefona uygular. */
class WebGuard(private val app: App) {
    private var rules: BrowserRules? = null
    private var vpnHeld: Boolean? = null
    private var cut: Boolean? = null

    @Volatile
    private var filterWanted: Boolean? = null
    private var filterJob: Job? = null
    private var lastFilterTry = 0L

    /** Yetişkin filtresi gerçekten uygulanıyor mu? `null`: istenmiyor. */
    @Volatile
    var filterWorks: Boolean? = null
        private set

    val internetCut: Boolean get() = InternetCutService.isCutting

    fun update(web: WebPolicy, evaluation: Evaluation, entries: List<AppEntry>, appsChanged: Boolean, now: Long) {
        val newRules = web.browserRules(evaluation.sitesClosedFor)
        if (newRules != rules || appsChanged) app.protection.setBrowserRules(newRules)
        rules = newRules

        val offline = evaluation.internetCut?.let { entries.filter(web::losesInternet).mapTo(HashSet()) { it.packageName } }
        val cutting = offline != null
        if (cutting != cut) app.protection.setOwnVpn(cutting)
        cut = cutting
        // Kesinti sürerken kişi kendi VPN'ini açıp tünelimizi kapatamasın.
        val hold = web.vpnBlocked || cutting
        if (hold != vpnHeld) app.protection.setVpnBlocked(hold)
        vpnHeld = hold
        InternetCutService.update(app, offline)

        updateFilter(web.adultFilter, now)
    }

    private fun updateFilter(on: Boolean, now: Long) {
        val changed = on != filterWanted
        filterWanted = on
        if (!on) {
            if (changed) app.protection.clearFamilyDns()
            filterWorks = null
            return
        }
        if (changed) app.protection.blockDnsSettings()
        val works = app.protection.hasFamilyDns
        filterWorks = works
        if (works || filterJob?.isActive == true || (!changed && now - lastFilterTry in 0 until RETRY_MILLIS)) return
        lastFilterTry = now
        // Android önce sunucuya bağlanmayı dener, bu birkaç saniye sürebilir.
        filterJob = app.scope.launch(Dispatchers.IO) {
            app.protection.useFamilyDns()
            if (filterWanted != true) app.protection.clearFamilyDns()
            app.supervisor.wake()
        }
    }

    /** Denetim bitti; telefondaki ayarları [Protection.release] kaldırır. */
    fun stop() {
        rules = null
        vpnHeld = null
        cut = null
        filterWanted = null
        filterWorks = null
        InternetCutService.update(app, null)
    }

    private companion object {
        const val RETRY_MILLIS = 60_000L
    }
}
