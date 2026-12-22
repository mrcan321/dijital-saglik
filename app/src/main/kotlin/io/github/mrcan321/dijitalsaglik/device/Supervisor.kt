package io.github.mrcan321.dijitalsaglik.device

import android.os.PowerManager
import android.util.Log
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.GuardService
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.cloud.EventType
import io.github.mrcan321.dijitalsaglik.cloud.UsageReport
import io.github.mrcan321.dijitalsaglik.core.AUTO_GRANT_MINUTES
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.Evaluation
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.RuleEngine
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.UsageDay
import io.github.mrcan321.dijitalsaglik.core.UsageInterval
import io.github.mrcan321.dijitalsaglik.core.autoGrantCandidate
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.formatRemaining
import io.github.mrcan321.dijitalsaglik.core.grantsFor
import io.github.mrcan321.dijitalsaglik.core.isApproved
import io.github.mrcan321.dijitalsaglik.core.restoreLostUsage
import io.github.mrcan321.dijitalsaglik.core.staleExtraTime
import io.github.mrcan321.dijitalsaglik.release
import io.github.mrcan321.dijitalsaglik.ui.LockActivity
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import kotlin.concurrent.withLock

/**
 * Denetlenen telefonun döngüsü: süreyi ölç, kuralları hesapla, uygulamaları kilitle veya aç.
 *
 * [run] tek bir coroutine'dedir ve bütün hesap orada yapılır. Dışarıdan gelen değişiklikler
 * [LocalState]'e yazılıp [wake] ile haber verilir.
 */
class Supervisor(private val app: App) {
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)
    private val _evaluation = MutableStateFlow<Evaluation?>(null)
    val evaluation: StateFlow<Evaluation?> = _evaluation.asStateFlow()

    private val _apps = MutableStateFlow<List<InstalledApp>>(emptyList())
    val apps: StateFlow<List<InstalledApp>> = _apps.asStateFlow()

    @Volatile
    private var appsChanged = true

    @Volatile
    private var syncAllLocks = true

    private val suspended = HashSet<String>()
    private var lastTick = 0L
    private var lastUpload = 0L
    private var usageAccess = true
    private var rememberedUsage: List<UsageInterval>? = null
    private var writtenUsage: List<UsageInterval>? = null
    private var lastUsageWrite = 0L
    private var appsJustChanged = false
    private var publishedApps: List<InstalledApp>? = null

    fun wake() {
        wakeUp.trySend(Unit)
    }

    fun onAppsChanged() {
        appsChanged = true
        wake()
    }

    suspend fun run() {
        while (true) {
            val wait = try {
                app.protection.lock.withLock { tick() }
            } catch (e: Exception) {
                Log.e(TAG, "Kurallar hesaplanamadı, yeniden denenecek", e)
                TICK_SCREEN_ON_MILLIS
            }
            withTimeoutOrNull(wait) { wakeUp.receive() }
        }
    }

    /** Sunucudaki telefon belgesi değişti: eşleşme tamamlandı veya yönetici denetimi bitirdi. */
    suspend fun onDeviceDoc(doc: DeviceDoc?) {
        if (doc == null) return
        val local = app.store.value
        if (doc.releaseRequested && local.isSupervised) {
            release(app, EventType.MANAGER_RELEASE)
            app.notifier.info("denetim", "Denetim bitti", "${local.managerName ?: "Yöneticin"} bu telefondaki kuralları kaldırdı.")
            return
        }
        val justPaired = doc.protection == "setup"
        val forgotten = local.managerUid == null && !local.released
        if (doc.managerUid != null && app.protection.isDeviceOwner && (justPaired || forgotten)) {
            startProtection(doc.managerUid, doc.managerName)
        }
    }

    fun startProtection(managerUid: String, managerName: String?) {
        app.protection.apply()
        val installed = app.catalog.load(emptySet()).mapTo(HashSet()) { it.packageName }
        app.store.update {
            it.copy(managerUid = managerUid, managerName = managerName, released = false, baseline = installed)
        }
        appsChanged = true
        syncAllLocks = true
        lastUpload = 0
        app.cloud.reportStatus("active", app.usage.hasAccess)
        wake()
    }

    fun onPolicy(policy: Policy) {
        app.store.update { it.copy(policy = policy) }
        wake()
    }

    fun onRequests(requests: List<SupervisionRequest>) {
        val before = app.store.value.requests.associateBy { it.id }
        app.store.update { it.copy(requests = requests) }
        requests.forEach { request ->
            if (before[request.id]?.status == RequestStatus.PENDING) notifyDecision(request)
        }
        wake()
    }

    /** İsteği hemen telefona yazar; internet yoksa sunucuya sonra gider. */
    fun submit(request: SupervisionRequest) {
        app.store.update { state ->
            if (state.requests.any { it.id == request.id }) state else state.copy(requests = listOf(request) + state.requests)
        }
        app.cloud.sendRequest(request)
        wake()
    }

    /** @return bir sonraki hesaba kadar beklenecek süre */
    private fun tick(): Long {
        val state = app.store.value
        if (!state.isSupervised) {
            _evaluation.value = null
            suspended.clear()
            syncAllLocks = true
            app.notifier.updateStatus(if (state.released) "Koruma kaldırıldı" else "Eşleşme bekleniyor")
            return IDLE_MILLIS
        }
        if (!app.protection.isDeviceOwner) {
            onProtectionLost()
            return IDLE_MILLIS
        }

        val now = Instant.now()
        val nowMillis = now.toEpochMilli()
        val zone = ZoneId.systemDefault()
        val day = UsageDay.at(now, state.policy.resetMinute, zone)
        val apps = refreshApps(state)

        checkUsageAccess()
        val tracker = app.usage.sync(day.start.toEpochMilli(), nowMillis, app.catalog.homePackages)
        val usage = remember(tracker.intervals(day.start.toEpochMilli(), nowMillis), day.start.toEpochMilli(), nowMillis)

        val consumed = _evaluation.value
            ?.let { RuleEngine.chargeGrants(it, usage, lastTick, nowMillis, state.consumedByGrant) }
            ?: state.consumedByGrant
        lastTick = nowMillis

        val entries = entriesFor(apps, usage.mapTo(HashSet()) { it.packageName })
        fun evaluate(requests: List<SupervisionRequest>) = RuleEngine.evaluate(
            now, zone, state.policy, entries, usage, requests.grantsFor(day), consumed, tracker.foreground, usageAccess,
        )

        var requests = state.requests
        var evaluation = evaluate(requests)

        requests.staleExtraTime(day).forEach { stale ->
            requests = requests.replace(stale.copy(status = RequestStatus.EXPIRED))
            app.cloud.markExpired(stale.id)
        }
        var autoGrantDay = state.lastAutoGrantDay
        autoGrantCandidate(now, state.policy, evaluation, requests, autoGrantDay)?.let { granted ->
            requests = requests.replace(granted.copy(autoGrantedAtMillis = nowMillis))
            autoGrantDay = day.key
            app.cloud.markAutoGranted(granted.id, nowMillis)
            app.notifier.info(
                granted.id,
                "$AUTO_GRANT_MINUTES dakika açıldı",
                "Yöneticin henüz cevap vermedi. ${granted.label} için günde bir kez açılan süreyi kullanıyorsun.",
            )
            evaluation = evaluate(requests)
        }

        val liveGrants = requests.grantsFor(day).mapTo(HashSet()) { it.id }
        app.store.update { current ->
            // Bu sırada sunucudan yeni istek listesi gelmiş olabilir; onun üzerine yazma.
            val merged = if (current.requests == state.requests) requests else current.requests
            current.copy(
                requests = merged,
                consumedByGrant = consumed.filterKeys { it in liveGrants },
                lastAutoGrantDay = autoGrantDay,
            )
        }

        val justClosed = applyLocks(evaluation)
        _evaluation.value = evaluation
        tracker.foreground.firstOrNull { it in justClosed }?.let(::showLockScreen)
        askApprovalForNewApps(state, apps)
        upload(evaluation, nowMillis)
        app.notifier.updateStatus(statusText(evaluation))

        val screenOn = app.getSystemService(PowerManager::class.java).isInteractive
        val longest = if (screenOn) TICK_SCREEN_ON_MILLIS else TICK_SCREEN_OFF_MILLIS
        return evaluation.recheckInMillis.coerceIn(MIN_TICK_MILLIS, longest)
    }

    /** Kullanımı Android'den bağımsız olarak da saklar ve sistemin sildiği kısmı geri koyar. */
    private fun remember(recorded: List<UsageInterval>, dayStart: Long, now: Long): List<UsageInterval> {
        val before = rememberedUsage ?: app.store.readUsage()
        val usage = restoreLostUsage(before, recorded, dayStart)
        // Kayıp ancak uygulama kaldırılınca olur, o an hemen yazılır. Aradaki yazımlar ani kapanmaya karşıdır.
        val due = appsJustChanged || now - lastUsageWrite >= USAGE_WRITE_EVERY_MILLIS || now < lastUsageWrite
        if (due && usage != writtenUsage) {
            app.store.writeUsage(usage)
            writtenUsage = usage
            lastUsageWrite = now
        }
        rememberedUsage = usage
        return usage
    }

    private fun refreshApps(state: LocalState): List<InstalledApp> {
        appsJustChanged = appsChanged
        if (appsChanged) {
            appsChanged = false
            syncAllLocks = true
            _apps.value = app.catalog.load(state.baseline)
        }
        val apps = _apps.value
        if (apps != publishedApps && app.cloud.uid != null) {
            app.cloud.publishApps(apps)
            publishedApps = apps
        }
        return apps
    }

    /** Gün içinde kaldırılan uygulamalar da listeye girer; silip yeniden yükleyerek toplam süre geri kazanılamaz. */
    private fun entriesFor(apps: List<InstalledApp>, usedPackages: Set<String>): List<AppEntry> {
        val known = apps.mapTo(HashSet()) { it.packageName }
        return apps.map { AppEntry(it.packageName, it.kind, it.preinstalled) } +
            (usedPackages - known).filterNot(app.catalog::isInstalled).map { AppEntry(it, AppKind.NORMAL, installed = false) }
    }

    /** @return bu adımda kilitlenen uygulamalar */
    private fun applyLocks(evaluation: Evaluation): Set<String> {
        if (syncAllLocks) {
            syncAllLocks = false
            suspended.clear()
            suspended += evaluation.decisions.keys.filter(app.protection::isSuspended)
        }
        val wanted = evaluation.blockedPackages
        val toOpen = suspended - wanted
        val toClose = wanted - suspended
        val stillClosed = app.protection.setSuspended(toOpen, false)
        val refused = app.protection.setSuspended(toClose, true)
        if (refused.isNotEmpty()) Log.w(TAG, "Sistem kilitlemeyi reddetti: $refused")
        suspended.removeAll(toOpen - stillClosed)
        suspended += toClose - refused
        return toClose - refused
    }

    private fun showLockScreen(packageName: String) {
        try {
            app.startActivity(LockActivity.intent(app, packageName))
        } catch (e: Exception) {
            Log.w(TAG, "Kilit ekranı gösterilemedi", e)
        }
    }

    private fun askApprovalForNewApps(state: LocalState, apps: List<InstalledApp>) {
        val asked = state.requests.mapNotNullTo(HashSet()) { it.packageName }
        apps.filter { !state.policy.isApproved(AppEntry(it.packageName, it.kind, it.preinstalled)) && it.packageName !in asked }
            .forEach { new ->
                val at = System.currentTimeMillis()
                submit(
                    SupervisionRequest(
                        id = "app-${new.packageName}-$at",
                        kind = RequestKind.APP_APPROVAL,
                        createdAtMillis = at,
                        label = new.label,
                        packageName = new.packageName,
                    ),
                )
                app.notifier.info(new.packageName, "${new.label} onay bekliyor", "Yöneticin onaylayana kadar kilitli kalacak.")
            }
    }

    private fun checkUsageAccess() {
        val now = app.usage.hasAccess
        if (now == usageAccess) return
        usageAccess = now
        app.cloud.reportStatus("active", now)
        if (!now) {
            app.scope.launch { runCatching { app.cloud.reportEvent(EventType.USAGE_ACCESS_OFF) } }
            app.notifier.info("erisim", "Kullanım erişimi kapalı", "Süre ölçülemiyor. Uygulamaların açılması için erişimi yeniden aç.")
        } else {
            app.notifier.cancel("erisim")
        }
    }

    private fun upload(evaluation: Evaluation, nowMillis: Long) {
        if (nowMillis - lastUpload < UPLOAD_EVERY_MILLIS || app.cloud.uid == null) return
        lastUpload = nowMillis
        val core = _apps.value.filter { it.kind == AppKind.CORE }.mapTo(HashSet()) { it.packageName }
        val known = evaluation.decisions.keys
        app.cloud.publishUsage(
            UsageReport(
                day = evaluation.day.key,
                totalMillis = evaluation.totalUsedMillis,
                totalLimitMillis = evaluation.totalLimitMillis,
                byPackage = evaluation.usedByPackage.filterKeys {
                    it !in core && (it in known || !app.catalog.isInstalled(it))
                },
            ),
        )
        app.cloud.reportStatus("active", usageAccess)
    }

    /** Acil çıkış komutu uygulamaya haber vermeden yetkiyi kaldırır; burada fark edilir. */
    private fun onProtectionLost() {
        Log.w(TAG, "Device Owner yetkisi kalkmış")
        app.store.update { it.copy(released = true) }
        _evaluation.value = null
        app.notifier.updateStatus("Koruma kaldırıldı")
        app.scope.launch {
            runCatching {
                withTimeoutOrNull(REPORT_TIMEOUT_MILLIS) { app.cloud.reportEvent(EventType.PROTECTION_LOST, protection = "released") }
            }
            GuardService.startIfNeeded(app)
        }
    }

    private fun notifyDecision(request: SupervisionRequest) {
        val name = app.store.value.managerName ?: "Yöneticin"
        val text = when (request.status) {
            RequestStatus.PENDING, RequestStatus.EXPIRED -> return
            RequestStatus.DENIED -> "$name isteğini reddetti"
            RequestStatus.APPROVED -> when (request.kind) {
                RequestKind.EXTRA_TIME -> "$name ${formatMinutes(request.grantedMinutes ?: 0)} verdi"
                RequestKind.RULE_PROPOSAL -> "$name önerini kabul etti, kurallar değişti"
                RequestKind.APP_APPROVAL -> "$name uygulamayı onayladı"
            }
        }
        app.notifier.info(request.id, request.label.ifEmpty { "Kural önerisi" }, text)
    }

    private fun statusText(evaluation: Evaluation): String {
        val window = evaluation.activeWindows.firstOrNull { it.window.wholePhone }
        val limit = evaluation.totalLimitMillis
        return when {
            window != null -> "${window.window.name} kilidi sürüyor"
            limit == null -> "Kurallar işliyor"
            limit <= evaluation.totalUsedMillis -> "Bugünkü ekran süresi doldu"
            else -> "Bugün kalan: ${formatRemaining(limit - evaluation.totalUsedMillis)}"
        }
    }

    private fun List<SupervisionRequest>.replace(new: SupervisionRequest) = map { if (it.id == new.id) new else it }

    private companion object {
        const val MIN_TICK_MILLIS = 500L
        const val TICK_SCREEN_ON_MILLIS = 10_000L
        const val TICK_SCREEN_OFF_MILLIS = 60_000L
        const val IDLE_MILLIS = 60_000L
        const val REPORT_TIMEOUT_MILLIS = 30_000L
        const val UPLOAD_EVERY_MILLIS = 5 * 60_000L
        const val USAGE_WRITE_EVERY_MILLIS = 60_000L
    }
}
