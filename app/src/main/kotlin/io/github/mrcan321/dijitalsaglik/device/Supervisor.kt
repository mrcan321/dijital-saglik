package io.github.mrcan321.dijitalsaglik.device

import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.GuardService
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.cloud.Ack
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.cloud.EventType
import io.github.mrcan321.dijitalsaglik.cloud.Message
import io.github.mrcan321.dijitalsaglik.core.AUTO_GRANT_MINUTES
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.Bonus
import io.github.mrcan321.dijitalsaglik.core.DayUsage
import io.github.mrcan321.dijitalsaglik.core.EarnRule
import io.github.mrcan321.dijitalsaglik.core.Earned
import io.github.mrcan321.dijitalsaglik.core.Evaluation
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_MINUTE
import io.github.mrcan321.dijitalsaglik.core.OfflineCode
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Presence
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.RuleEngine
import io.github.mrcan321.dijitalsaglik.core.StepCount
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.core.TimeWarning
import io.github.mrcan321.dijitalsaglik.core.Traffic
import io.github.mrcan321.dijitalsaglik.core.UsageDay
import io.github.mrcan321.dijitalsaglik.core.UsageInterval
import io.github.mrcan321.dijitalsaglik.core.UsageReport
import io.github.mrcan321.dijitalsaglik.core.autoGrantCandidate
import io.github.mrcan321.dijitalsaglik.core.blockFor
import io.github.mrcan321.dijitalsaglik.core.bonusGrantsFor
import io.github.mrcan321.dijitalsaglik.core.commandIds
import io.github.mrcan321.dijitalsaglik.core.dueWarnings
import io.github.mrcan321.dijitalsaglik.core.earnedGrants
import io.github.mrcan321.dijitalsaglik.core.extraOpeningsFor
import io.github.mrcan321.dijitalsaglik.core.formatHoliday
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.formatRemaining
import io.github.mrcan321.dijitalsaglik.core.grantsFor
import io.github.mrcan321.dijitalsaglik.core.isActive
import io.github.mrcan321.dijitalsaglik.core.isInForce
import io.github.mrcan321.dijitalsaglik.core.millisByPackage
import io.github.mrcan321.dijitalsaglik.core.needsApprovalRequest
import io.github.mrcan321.dijitalsaglik.core.next
import io.github.mrcan321.dijitalsaglik.core.openings
import io.github.mrcan321.dijitalsaglik.core.restoreLostUsage
import io.github.mrcan321.dijitalsaglik.core.secondsByHour
import io.github.mrcan321.dijitalsaglik.core.staleExtras
import io.github.mrcan321.dijitalsaglik.core.stepRewards
import io.github.mrcan321.dijitalsaglik.release
import io.github.mrcan321.dijitalsaglik.ui.TURKISH
import io.github.mrcan321.dijitalsaglik.ui.clock
import io.github.mrcan321.dijitalsaglik.ui.clockUp
import io.github.mrcan321.dijitalsaglik.ui.dateTime
import io.github.mrcan321.dijitalsaglik.ui.untilText
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Denetlenen telefonun döngüsü: süreyi ölç, kuralları hesapla, uygulamaları kilitle veya aç.
 *
 * [run] tek bir coroutine'dedir ve bütün hesap orada yapılır. Dışarıdan gelen değişiklikler
 * [LocalState]'e yazılıp [wake] ile haber verilir.
 */
class Supervisor(private val app: App) {
    val ringer = Ringer(app)
    val whereabouts = Whereabouts(app)
    val safety = Safety(app)
    val pedometer = Pedometer(app)
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)
    private val _evaluation = MutableStateFlow<Evaluation?>(null)
    val evaluation: StateFlow<Evaluation?> = _evaluation.asStateFlow()

    private val _apps = MutableStateFlow<List<InstalledApp>>(emptyList())
    val apps: StateFlow<List<InstalledApp>> = _apps.asStateFlow()

    @Volatile
    private var appsChanged = true

    /**
     * Kilit hesabı ile çıkış aynı anda çalışmasın diye. Yoksa çıkış uygulamaları açtıktan hemen sonra
     * yarım kalmış bir hesap onları yeniden kilitleyebilir ve açacak yetki kalmazdı.
     */
    val rulesLock = ReentrantLock()

    private var lastTick = 0L

    @Volatile
    private var lastUpload = 0L
    private var sentReport: UsageReport? = null

    @Volatile
    private var lastStatus = 0L
    private var usageAccess = true
    private var lockAccess = true
    private var rememberedUsage: List<UsageInterval>? = null
    private var writtenUsage: List<UsageInterval>? = null
    private var lastUsageWrite = 0L
    private var appsJustChanged = false
    private var publishedApps: List<InstalledApp>? = null
    private var publishedSecret: String? = null
    private var sentAck: Ack? = null
    private var shownWarnings: Map<String, Int> = emptyMap()
    private var shownLockId: String? = null

    @Volatile
    private var userPresent = false

    @Volatile
    private var repaintDue = false

    /** Telefon açılırken renkleri geri açan sistem parçaları işini bitirince bir kez daha uygulanır. */
    private var bootRepaintDue = SystemClock.elapsedRealtime() < BOOT_SETTLE_MILLIS

    fun wake() {
        wakeUp.trySend(Unit)
    }

    /** Ekran açıldı: kilit sürüyorsa kilit ekranı yeniden gösterilir. */
    fun onUserPresent() {
        userPresent = true
        wake()
    }

    /** Ekran kapandı: renksiz ekran, kimse görmeden yeniden uygulanır. */
    fun onScreenOff() {
        if (_evaluation.value?.grayscale != true) return
        repaintDue = true
        wake()
    }

    fun onAppsChanged() {
        appsChanged = true
        wake()
    }

    suspend fun run() {
        while (true) {
            if (isRepaintDue() && rulesLock.withLock { app.protection.modes.beginRepaint() }) delay(QuietModes.REPAINT_MILLIS)
            val wait = try {
                rulesLock.withLock { tick() }
            } catch (e: Exception) {
                Log.e(TAG, "Kurallar hesaplanamadı, yeniden denenecek", e)
                TICK_SCREEN_ON_MILLIS
            }
            withTimeoutOrNull(wait) { wakeUp.receive() }
        }
    }

    private fun isRepaintDue(): Boolean {
        val booted = bootRepaintDue && SystemClock.elapsedRealtime() >= BOOT_SETTLE_MILLIS
        if (booted) bootRepaintDue = false
        val due = repaintDue || booted
        repaintDue = false
        return due
    }

    /** Sunucudaki telefon belgesi değişti: eşleşme tamamlandı veya yönetici denetimi bitirdi. */
    suspend fun onDeviceDoc(doc: DeviceDoc?) {
        val local = app.store.value
        // Yönetici, uzun süre ulaşamadığı telefonun kayıtlarını silmiş olabilir.
        if (local.isSupervised && (doc == null || doc.releaseRequested)) {
            release(app, EventType.MANAGER_RELEASE)
            app.notifier.info("denetim", "Denetim bitti", "${local.managerName ?: "Yöneticin"} bu telefondaki kuralları kaldırdı.")
        }
        if (doc == null && local.managerUid != null) {
            app.store.update { it.copy(managerUid = null, managerName = null) }
            runCatching { app.cloud.deletePrivateData(null) }
        }
        if (doc == null || doc.releaseRequested && local.isSupervised) return
        val justPaired = doc.protection == "setup"
        val forgotten = local.managerUid == null && !local.released
        if (doc.managerUid != null && app.protection.isReady && (justPaired || forgotten)) {
            startProtection(doc.managerUid, doc.managerName)
        }
        if (app.store.value.isSupervised) onFamily(doc)
    }

    /** Vekiller ve aynı kişinin diğer cihazları. */
    private fun onFamily(doc: DeviceDoc) {
        app.store.update { state ->
            state.copy(
                deputies = doc.deputies,
                siblings = doc.siblings,
                siblingReports = state.siblingReports.filterKeys { it in doc.siblings },
            )
        }
        val now = System.currentTimeMillis()
        doc.deputies.filter { it.isActive(now) }.forEach { deputy ->
            app.store.once("vekil-${deputy.uid}-${deputy.untilMillis}") {
                app.notifier.info(
                    "vekil-${deputy.uid}",
                    "${deputy.name} geçici olarak yönetiyor",
                    "Bitiş: ${dateTime(deputy.untilMillis)}. Yetkileri: ${deputy.powers.joinToString(", ") { it.title.lowercase(TURKISH) }}.",
                )
            }
        }
        wake()
    }

    fun onSiblingUsage(id: String, reports: List<UsageReport>) {
        app.store.update { if (id in it.siblings) it.copy(siblingReports = it.siblingReports + (id to reports.take(2))) else it }
        wake()
    }

    /**
     * ADB çıkışından sonra eski yöneticiyle devam edilir. Yeni eşleşmede komutları yönetici temizler; burada
     * araya kimse girmediği için, telefona hiç ulaşmamış olanlar dahil eski komutlar açılmış sayılır.
     */
    suspend fun resumeProtection() {
        val state = app.store.value
        val manager = state.managerUid ?: return
        val control = runCatching { app.cloud.ownControl() }.getOrDefault(state.control)
        app.store.update { it.copy(control = control, openedIds = it.openedIds + control.commandIds()) }
        startProtection(manager, state.managerName)
    }

    fun startProtection(managerUid: String, managerName: String?) {
        app.protection.start()
        val installed = app.catalog.load(emptySet()).mapTo(HashSet()) { it.packageName }
        app.store.update {
            it.copy(
                managerUid = managerUid,
                managerName = managerName,
                released = false,
                baseline = installed,
                // Eski yönetici eski anahtarı biliyor.
                codeSecret = OfflineCode.newSecret(),
                codeBonuses = emptyList(),
                usedCodes = emptySet(),
                earned = emptyList(),
                steps = StepCount(),
                wrongCodes = 0,
                presence = Presence(),
                lastFix = null,
                sos = null,
                sims = null,
                deputies = emptyList(),
                siblings = emptyMap(),
                siblingReports = emptyMap(),
            )
        }
        // Önceki yönetici döneminin rotası yenisine kalmasın; kurallar da göstermez.
        app.store.writeRoute(null)
        app.store.value.pairingCode?.let(app.cloud::deletePairingCode)
        app.store.update { it.copy(pairingCode = null) }
        app.scope.launch { runCatching { app.cloud.deletePrivateData(managerUid) } }
        appsChanged = true
        lastUpload = 0
        sentReport = null
        reportStatus()
        wake()
    }

    fun onPolicy(policy: Policy) {
        app.store.update { it.copy(policy = policy) }
        wake()
    }

    fun onControl(control: RemoteControl) {
        val before = app.store.value.activeControl
        app.store.update { it.copy(control = control) }
        val state = app.store.value
        if (!state.isSupervised) return
        announce(before, state.activeControl, state.managerName ?: "Yöneticin")
        ringer.handle(control.ring)
        whereabouts.locate(control.locate)
        wake()
    }

    /** Kişi konumu da anlatan metni kabul etti. */
    fun acceptLocation() {
        app.store.update { it.copy(consent = LocalState.CONSENT_LOCATION) }
        app.cloud.reportConsent(LocalState.CONSENT_LOCATION)
        wake()
    }

    private fun announce(before: RemoteControl, after: RemoteControl, manager: String) {
        val now = System.currentTimeMillis()
        val lock = after.lock?.takeIf { it.isInForce(now) }
        if (lock?.id != before.lock?.id) app.notifier.cancel(LOCK_NOTICE)
        if (lock != null && lock.id != before.lock?.id && !lock.isActive(now)) {
            app.notifier.countdown(LOCK_NOTICE, "${lock.by.ifEmpty { manager }} telefonunu kilitliyor", lockNotice(lock), lock.startsAtMillis)
        }
        if (lock == null && before.lock?.isActive(now) == true) {
            app.notifier.info(LOCK_NOTICE, "Kilit açıldı", "Telefonunu yeniden kullanabilirsin.")
        }
        val cut = after.internetCut?.takeIf { it.isActive(now) }
        val cutBefore = before.internetCut?.takeIf { it.isActive(now) }
        if (cut != null && cut.id != cutBefore?.id) {
            app.notifier.info(CUT_NOTICE, "İnternet kapatıldı", "${cut.by.ifEmpty { manager }} interneti durdurdu. Arama ve SMS çalışır. ${untilText(cut.untilMillis)}")
        }
        if (cut == null && cutBefore != null) app.notifier.info(CUT_NOTICE, "İnternet açıldı", "İnterneti yeniden kullanabilirsin.")
        val known = before.blocks.mapTo(HashSet()) { it.id }
        after.blocks.filter { it.id !in known && it.isActive(now) }.forEach {
            app.notifier.info(it.id, "${it.label} kapatıldı", "${it.by.ifEmpty { manager }} kapattı. ${untilText(it.untilMillis)}")
        }
        val current = after.blocks.mapTo(HashSet()) { it.id }
        before.blocks.filter { it.id !in current && it.isActive(now) }.forEach {
            app.notifier.info(it.id, "${it.label} açıldı", "Uygulamayı yeniden kullanabilirsin.")
        }
    }

    private fun lockNotice(lock: InstantLock): String =
        listOf("İşini toparla. ${untilText(lock.untilMillis)}", lock.note).filter { it.isNotEmpty() }.joinToString("\n")

    fun onBonuses(bonuses: List<Bonus>) {
        app.store.update { it.copy(bonuses = bonuses) }
        val state = app.store.value
        if (!state.isSupervised) return
        bonuses.filter { System.currentTimeMillis() - it.givenAtMillis < BONUS_NEWS_MILLIS }.forEach { bonus ->
            app.store.once("bonus-${bonus.id}") {
                app.notifier.info(
                    "bonus-${bonus.id}",
                    "${bonus.by.ifEmpty { state.managerName ?: "Yöneticin" }} ${formatMinutes(bonus.minutes)} verdi",
                    listOf(bonus.label, bonus.note).filter { it.isNotEmpty() }.joinToString(": "),
                )
            }
        }
        wake()
    }

    fun onMessages(messages: List<Message>) {
        val sender = app.store.value.managerName ?: "Yöneticin"
        messages.asReversed().filter { it.fromManager }.forEach { message ->
            app.store.once("mesaj-${message.id}") { app.notifier.message(null, sender, message.text) }
        }
    }

    sealed interface CodeResult {
        /** Açılanlar: anlık kilit, bir süreliğine ayarlar veya ikisi. */
        data class Opened(val lock: Boolean, val settings: Boolean) : CodeResult
        data class TimeGiven(val minutes: Int) : CodeResult
        data object NothingToOpen : CodeResult
        data object Wrong : CodeResult
        data class Blocked(val untilMillis: Long) : CodeResult
    }

    /** Yöneticinin telefonda söylediği kodu uygular. İnternet gerekmez. */
    @Synchronized
    fun enterCode(typed: String): CodeResult {
        val state = app.store.value
        val now = System.currentTimeMillis()
        if (now < state.codesBlockedUntil) return CodeResult.Blocked(state.codesBlockedUntil)
        val match = state.codeSecret?.let { OfflineCode.verify(it, typed, now, state.usedCodes) }
        if (match == null) {
            val wrong = state.wrongCodes + 1
            val blocked = wrong >= MAX_WRONG_CODES
            app.store.update {
                it.copy(wrongCodes = if (blocked) 0 else wrong, codesBlockedUntil = if (blocked) now + CODE_PAUSE_MILLIS else 0)
            }
            return if (blocked) CodeResult.Blocked(now + CODE_PAUSE_MILLIS) else CodeResult.Wrong
        }
        val lock = state.activeControl.lock?.takeIf { it.isInForce(now) }
        val settings = state.policy.settingsLocked
        if (match.action == 0 && lock == null && !settings) return CodeResult.NothingToOpen
        app.store.update {
            val used = it.copy(usedCodes = (it.usedCodes + match.useKey).toList().takeLast(20).toSet(), wrongCodes = 0)
            if (match.action == 0) {
                used.copy(
                    openedIds = it.openedIds.intersect(it.control.commandIds()) + setOfNotNull(lock?.id),
                    settingsOpenUntil = if (settings) now + SETTINGS_OPEN_MINUTES * MILLIS_PER_MINUTE else it.settingsOpenUntil,
                )
            } else {
                val bonus = Bonus("kod-$now", TimeTarget(TargetType.DEVICE), match.action, now, "Telefonun tamamı")
                used.copy(codeBonuses = (listOf(bonus) + it.codeBonuses).take(20))
            }
        }
        val detail = when {
            match.action != 0 -> "Kodla ${formatMinutes(match.action)} açıldı."
            lock != null -> "Kilit kodla açıldı."
            else -> "Ayarlar kodla $SETTINGS_OPEN_MINUTES dakika açıldı."
        }
        app.scope.launch { runCatching { app.cloud.reportEvent(EventType.CODE_USED, detail = detail) } }
        app.notifier.cancel(LOCK_NOTICE)
        wake()
        return if (match.action == 0) CodeResult.Opened(lock != null, settings) else CodeResult.TimeGiven(match.action)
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

    /** Görevi fotoğrafıyla yöneticiye gönderir. */
    fun submitTask(rule: EarnRule, note: String, jpeg: ByteArray) {
        val manager = app.store.value.managerUid ?: return
        val at = System.currentTimeMillis()
        val request = SupervisionRequest(
            id = "gorev-$at",
            kind = RequestKind.TASK,
            createdAtMillis = at,
            reason = note,
            label = rule.name,
            target = rule.target,
            requestedMinutes = rule.minutes,
            ruleId = rule.id,
        )
        app.store.update { it.copy(requests = listOf(request) + it.requests) }
        app.cloud.sendTask(manager, request, jpeg)
    }

    /** Kişi, yönetici bakmadan görevi ve fotoğrafını geri çeker. */
    fun withdrawTask(request: SupervisionRequest) {
        app.store.update { it.copy(requests = it.requests.replace(request.copy(status = RequestStatus.EXPIRED))) }
        app.cloud.withdrawTask(request.id)
    }

    /**
     * Soru turu geçildi.
     * @return bugünkü tavana sığan dakika
     */
    @Synchronized
    fun earn(rule: EarnRule): Int {
        val state = app.store.value
        val day = UsageDay.at(Instant.now(), state.policy.resetMinute, ZoneId.systemDefault())
        val before = state.earnedOn(day)
        if (state.earnRules(day).blockFor(rule, day, before, state.requests) != null) return 0
        val at = System.currentTimeMillis()
        app.store.update { it.copy(earned = it.earned + Earned("tur-$at", rule.id, rule.name, rule.target, rule.minutes, at)) }
        lastUpload = 0
        wake()
        return app.store.value.earnedOn(day).sumOf { it.minutes } - before.sumOf { it.minutes }
    }

    /** Adımları sayar, hak edilen ödülleri yazar, dünden kalanları siler. */
    private fun countEarnings(state: LocalState, day: UsageDay, nowMillis: Long) {
        pedometer.update(state)
        val counter = pedometer.counter
        val steps = if (counter == null) state.steps else state.steps.next(day.key, counter)
        val rewards = state.earnRules(day).stepRewards(steps, day, state.earned, nowMillis)
        app.store.update { current ->
            current.copy(steps = steps, earned = (current.earned + rewards).filter { it.atMillis >= day.start.toEpochMilli() })
        }
        rewards.groupBy { it.ruleId }.values.forEach { own ->
            app.notifier.info("adim-${own.first().ruleId}", "${formatMinutes(own.sumOf { it.minutes })} kazandın", "${own.first().label}: bugün ${steps.steps} adım attın.")
        }
    }

    /** @return bir sonraki hesaba kadar beklenecek süre */
    private fun tick(): Long {
        val state = app.store.value
        if (!state.isSupervised) {
            _evaluation.value = null
            app.protection.forget()
            whereabouts.update(state)
            pedometer.update(state)
            app.notifier.updateStatus(if (state.released) "Koruma kaldırıldı" else "Eşleşme bekleniyor")
            return IDLE_MILLIS
        }
        if (app.protection.isLost) {
            onProtectionLost()
            return IDLE_MILLIS
        }

        val now = Instant.now()
        val nowMillis = now.toEpochMilli()
        val zone = ZoneId.systemDefault()
        val day = UsageDay.at(now, state.policy.resetMinute, zone)
        val apps = refreshApps(state)
        whereabouts.update(state)
        safety.update(state)
        if (!checkClock()) return holdUntilClockIsRight(state, apps, now, zone)

        countEarnings(state, day, nowMillis)
        val earned = app.store.value.earnedOn(day)

        checkUsageAccess()
        checkLockAccess()
        checkProfiles()
        val tracker = app.usage.sync(day.start.toEpochMilli(), nowMillis, app.catalog.homePackages)
        val usage = remember(tracker.intervals(day.start.toEpochMilli(), nowMillis), day.start.toEpochMilli(), nowMillis)

        val consumed = _evaluation.value
            ?.let { RuleEngine.chargeGrants(it, usage, lastTick, nowMillis, state.consumedByGrant) }
            ?: state.consumedByGrant
        lastTick = nowMillis

        val entries = entriesFor(apps, usage.mapTo(HashSet()) { it.packageName })
        val bonuses = (state.bonuses + state.codeBonuses).bonusGrantsFor(day) + earned.earnedGrants()
        val policy = if (nowMillis < state.settingsOpenUntil) state.policy.copy(settingsLocked = false) else state.policy
        fun evaluate(requests: List<SupervisionRequest>) = RuleEngine.evaluate(
            now, zone, policy, entries, usage, requests.grantsFor(day) + bonuses, consumed, tracker.foreground, usageAccess,
            state.activeControl, requests.extraOpeningsFor(day), app.store.value.placeIds,
            elsewhere = DayUsage.elsewhere(state.siblingReports.values.flatten(), day),
        )

        var requests = state.requests
        var evaluation = evaluate(requests)

        requests.staleExtras(day).forEach { stale ->
            requests = requests.replace(stale.copy(status = RequestStatus.EXPIRED))
            app.cloud.markExpired(stale.id)
        }
        var autoGrantDay = state.lastAutoGrantDay
        autoGrantCandidate(now, evaluation, requests, autoGrantDay)?.let { granted ->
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

        val liveGrants = (requests.grantsFor(day) + bonuses).mapTo(HashSet()) { it.id }
        app.store.update { current ->
            // Bu sırada sunucudan yeni istek listesi gelmiş olabilir; onun üzerine yazma.
            val merged = if (current.requests == state.requests) requests else current.requests
            current.copy(
                requests = merged,
                consumedByGrant = consumed.filterKeys { it in liveGrants },
                lastAutoGrantDay = autoGrantDay,
            )
        }

        val toCover = app.protection.enforce(evaluation, entries, appsJustChanged, nowMillis)
        _evaluation.value = evaluation
        val screenOn = app.getSystemService(PowerManager::class.java).isInteractive
        val uncovered = tracker.foreground.firstOrNull { it in toCover }
        if (evaluation.lockActive) {
            if (!showPhoneLock(evaluation.lock!!, screenOn)) uncovered?.let(::showLockScreen)
        } else {
            shownLockId = null
            uncovered?.let(::showLockScreen)
            if (screenOn) warn(now, zone, evaluation, tracker.foreground, apps)
        }
        userPresent = false
        askApprovalForNewApps(state, apps)
        // Diğer cihaz bu cihazda geçen süreyi buradan öğrenir; kullanılırken sık gönderilir.
        val uploadEvery = if (screenOn && state.siblings.isNotEmpty()) Traffic.SHARED_MILLIS else Traffic.ACTIVE_MILLIS
        if (Traffic.isDue(nowMillis - lastUpload, uploadEvery)) upload(evaluation, usage, earned, tracker.unlocksSince(day.start.toEpochMilli()), zone, nowMillis)
        answerCommands()
        app.notifier.updateStatus(statusText(evaluation))

        val longest = if (app.store.value.sos != null) TICK_SOS_MILLIS else if (screenOn) TICK_SCREEN_ON_MILLIS else TICK_SCREEN_OFF_MILLIS
        return evaluation.recheckInMillis.coerceIn(MIN_TICK_MILLIS, longest)
    }

    /**
     * Saate güvenilmiyorken yalnızca uygulamalar kapanır. Yanlış saatle gün değişmesin, kayıtlar bozulmasın diye
     * hiçbir şey saklanmaz ve gönderilmez; saat düzelince hesap kaldığı yerden sürer.
     */
    private fun holdUntilClockIsRight(state: LocalState, apps: List<InstalledApp>, now: Instant, zone: ZoneId): Long {
        val nowMillis = now.toEpochMilli()
        val tracker = app.usage.sync(UsageDay.at(now, state.policy.resetMinute, zone).start.toEpochMilli(), nowMillis, app.catalog.homePackages)
        val entries = entriesFor(apps, emptySet())
        val evaluation = RuleEngine.evaluate(
            now, zone, state.policy, entries, emptyList(), foreground = tracker.foreground, usageAccessOk = app.usage.hasAccess,
            control = state.activeControl, placeIds = state.placeIds, clockTrusted = false,
        )
        val toCover = app.protection.enforce(evaluation, entries, appsJustChanged, nowMillis)
        _evaluation.value = evaluation
        tracker.foreground.firstOrNull { it in toCover }?.let(::showLockScreen)
        answerCommands()
        app.notifier.updateStatus("Telefonun saati elle ayarlanmış, uygulamalar kapalı")
        return TICK_CLOCK_MILLIS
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
            _apps.value = app.catalog.load(state.baseline, app.protection.hiddenPackages())
            val categories = _apps.value.mapNotNull { found -> found.category?.let { found.packageName to it } }
            app.store.update { it.copy(categories = it.categories + categories) }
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
        val categories = app.store.value.categories
        return apps.map { it.toEntry() } + (usedPackages - known).filterNot(app.catalog::isInstalled)
            .map { AppEntry(it, AppKind.NORMAL, installed = false, category = categories[it]) }
    }

    /**
     * Kilit başlayınca ve kilitliyken ekran her açıldığında gösterilir. Telefon görüşmesi bölünmez.
     * @return şimdi gösterildi mi
     */
    private fun showPhoneLock(lock: InstantLock, screenOn: Boolean): Boolean {
        if (!screenOn || (lock.id == shownLockId && !userPresent)) return false
        val mode = app.getSystemService(AudioManager::class.java).mode
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE) return false
        shownLockId = lock.id
        app.notifier.cancel(LOCK_NOTICE)
        showLockScreen("")
        return true
    }

    private fun warn(
        now: Instant,
        zone: ZoneId,
        evaluation: Evaluation,
        foreground: Set<String>,
        apps: List<InstalledApp>,
    ) {
        val result = dueWarnings(now, zone, evaluation, foreground, shownWarnings)
        shownWarnings = result.shown
        result.warnings.forEach { warning ->
            when (warning) {
                is TimeWarning.AppEnding -> {
                    val label = apps.firstOrNull { it.packageName == warning.packageName }?.label ?: "Bu uygulama"
                    app.notifier.warning(
                        warning.key, "$label: ${formatRemaining(warning.remainingMillis)} kaldı", "Süre dolunca kapanacak.", warning.isLast,
                    )
                }
                is TimeWarning.LastOpening -> {
                    val label = apps.firstOrNull { it.packageName == warning.packageName }?.label ?: "Bu uygulama"
                    app.notifier.warning(
                        warning.key, "$label: bugünkü son açışın", "Çıkınca kapanacak. Yarım dakika içinde dönebilirsin.", last = false,
                    )
                }
                is TimeWarning.HoursEnding -> {
                    val label = apps.firstOrNull { it.packageName == warning.packageName }?.label ?: "Bu uygulama"
                    app.notifier.warning(
                        warning.key, "$label saat ${clock(warning.endsAt)} olunca kapanacak", "Bu uygulama yalnızca belirli saatlerde açılıyor.", warning.isLast,
                    )
                }
                is TimeWarning.BreakStarting -> app.notifier.warning(
                    warning.key,
                    "Molaya ${formatRemaining(warning.remainingMillis)} kaldı",
                    "Telefon ${formatMinutes(warning.breakMinutes)} dinlenecek. Arama, SMS, harita ve banka açık kalır.",
                    warning.isLast,
                )
                is TimeWarning.WindowStarting -> app.notifier.warning(
                    warning.key,
                    "${warning.window.name} kilidi ${formatRemaining(warning.startsAt.toEpochMilli() - now.toEpochMilli())} sonra başlıyor",
                    "Saat ${clock(warning.startsAt)} olunca uygulamalar kapanacak.",
                    warning.isLast,
                )
            }
        }
    }

    /** Yöneticiye komutların ulaştığını bildirir ve açma kodunun anahtarını paylaşır. */
    private fun answerCommands() {
        if (app.cloud.uid == null) return
        if (app.store.value.codeSecret == null) app.store.update { it.copy(codeSecret = OfflineCode.newSecret()) }
        val state = app.store.value
        if (state.codeSecret != publishedSecret) {
            publishedSecret = state.codeSecret
            app.cloud.publishSecret(state.codeSecret!!)
        }
        val ack = Ack(
            state.control.lock?.id, state.lastRingId, ringer.stoppedId,
            state.openedIds.intersect(state.control.commandIds()), state.sos?.id, state.sos?.startedAtMillis,
            internetCut = state.control.internetCut?.id?.takeIf { app.protection.internetCut }, filterWorks = app.protection.filterWorks,
            modesWork = if (state.policy.usesModes) app.protection.modes.hasAccess else null,
            lockWorks = app.protection.lockWorks, locationWorks = if (state.sharesLocation) app.protection.locationWorks else null,
            clockWorks = if (app.protection.readClock() == null) null else state.clock.isTrusted,
            otherProfile = app.protection.hasOtherProfile,
        )
        if (ack != sentAck) {
            sentAck = ack
            app.cloud.reportAck(ack)
        }
    }

    fun showLockScreen(packageName: String) {
        try {
            app.protection.showLockScreen(packageName)
        } catch (e: Exception) {
            Log.w(TAG, "Kilit ekranı gösterilemedi", e)
        }
    }

    private fun askApprovalForNewApps(state: LocalState, apps: List<InstalledApp>) {
        val at = System.currentTimeMillis()
        apps.filter { state.policy.needsApprovalRequest(it.toEntry(), state.requests, at) }
            .forEach { new ->
                val tried = new.packageName in state.policy.trialApps
                submit(
                    SupervisionRequest(
                        id = "app-${new.packageName}-$at",
                        kind = RequestKind.APP_APPROVAL,
                        createdAtMillis = at,
                        reason = if (tried) "Deneme süresi bitti." else "",
                        label = new.label,
                        packageName = new.packageName,
                    ),
                )
                app.notifier.info(
                    new.packageName,
                    if (tried) "${new.label} denemesi bitti" else "${new.label} onay bekliyor",
                    "Yöneticin onaylayana kadar kilitli kalacak.",
                )
            }
    }

    private fun checkUsageAccess() {
        val now = app.usage.hasAccess
        if (now == usageAccess) return
        usageAccess = now
        reportStatus()
        if (!now) {
            app.scope.launch { runCatching { app.cloud.reportEvent(EventType.USAGE_ACCESS_OFF) } }
            app.notifier.info("erisim", "Kullanım erişimi kapalı", "Süre ölçülemiyor. Uygulamaların açılması için erişimi yeniden aç.")
        } else {
            app.notifier.cancel("erisim")
        }
    }

    /** @return saate güvenilebilir mi */
    private fun checkClock(): Boolean {
        val reading = app.protection.readClock() ?: return true
        val before = app.store.value.clock
        val clock = before.next(reading)
        if (clock == before) return clock.isTrusted
        app.store.update { it.copy(clock = clock) }
        if (before.isTrusted && !clock.isTrusted) {
            app.scope.launch { runCatching { app.cloud.reportEvent(EventType.CLOCK_CHANGED) } }
            app.notifier.info("saat", "Otomatik saat kapalı", "Uygulamaların açılması için telefonun saatini otomatiğe al. Yöneticin bunu görüyor.")
        } else if (clock.isTrusted && !before.isTrusted) {
            app.notifier.cancel("saat")
            // Yanlış saatte okunanlar unutulur; bugünün kullanımı sistemden yeniden alınır.
            lastTick = reading.wallMillis
            lastUpload = 0
        }
        return clock.isTrusted
    }

    private fun checkProfiles() {
        val now = app.protection.hasOtherProfile ?: return
        if (now == app.store.value.otherProfile) return
        app.store.update { it.copy(otherProfile = now) }
        if (!now) return
        app.scope.launch { runCatching { app.cloud.reportEvent(EventType.OTHER_PROFILE) } }
        app.notifier.info("alan", "Telefonda ikinci bir alan var", "Gizli Alan, iş profili veya kopya uygulama. Yöneticin bunu görüyor.")
    }

    private fun checkLockAccess() {
        val now = app.protection.lockWorks ?: return
        if (now == lockAccess) return
        lockAccess = now
        if (!now) {
            app.scope.launch { runCatching { app.cloud.reportEvent(EventType.LOCK_ACCESS_OFF) } }
            app.notifier.info("kilit-izni", "Erişilebilirlik izni kapalı", "Kurallar uygulanamıyor. Yöneticin bunu görüyor. İzni yeniden açmak için dokun.")
        } else {
            app.notifier.cancel("kilit-izni")
        }
    }

    private fun upload(evaluation: Evaluation, usage: List<UsageInterval>, earned: List<Earned>, unlocks: Int, zone: ZoneId, nowMillis: Long) {
        if (app.cloud.uid == null) return
        lastUpload = nowMillis
        val core = _apps.value.filter { it.kind == AppKind.CORE }.mapTo(HashSet()) { it.packageName }
        val known = evaluation.decisions.keys
        val dayStart = evaluation.day.start.toEpochMilli()
        val shown = usage.filter { it.packageName !in core && (it.packageName in known || !app.catalog.isInstalled(it.packageName)) }
        val report = UsageReport(
            day = evaluation.day.key,
            // Yalnızca bu cihazda geçen süre; toplamı okuyan yapar.
            totalMillis = evaluation.here.totalMillis,
            groups = evaluation.here.byGroup,
            totalLimitMillis = evaluation.totalLimitMillis,
            byPackage = shown.millisByPackage(),
            openings = shown.openings().mapValues { (_, at) -> at.count { it > dayStart } }.filterValues { it > 0 },
            unlocks = unlocks,
            hourSeconds = shown.filter { it.packageName !in evaluation.alwaysOpenPackages }.secondsByHour(zone),
            hourSecondsByPackage = shown.groupBy { it.packageName }.mapValues { (_, own) -> own.secondsByHour(zone) },
            earned = earned,
        )
        val changed = report != sentReport
        if (changed) {
            app.cloud.publishUsage(report)
            sentReport = report
        }
        if (Traffic.isStatusDue(changed, nowMillis - lastStatus)) reportStatus()
    }

    /** Arka plan görevi çağırır: hesap durmuş olsa da telefon "buradayım" der. */
    fun checkIn() {
        if (Traffic.isStatusDue(changed = false, System.currentTimeMillis() - lastStatus)) reportStatus()
        wake()
    }

    private fun reportStatus() {
        if (app.cloud.uid == null) return
        lastStatus = System.currentTimeMillis()
        app.cloud.reportStatus("active", app.usage.hasAccess)
    }

    /** Acil çıkış komutu uygulamaya haber vermeden yetkiyi kaldırır; burada fark edilir. */
    private fun onProtectionLost() {
        Log.w(TAG, "Koruma yetkisi kalkmış")
        app.store.update { it.afterRelease() }
        app.protection.forget()
        // Yetki, sessizlik henüz açılırken kalkmış olabilir. Bu kuralları silmek için yetki gerekmez.
        app.protection.modes.clear()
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
        val name = request.decidedBy.ifEmpty { app.store.value.managerName ?: "Yöneticin" }
        val text = when (request.status) {
            RequestStatus.PENDING, RequestStatus.EXPIRED -> return
            RequestStatus.DENIED -> "$name isteğini reddetti"
            RequestStatus.APPROVED -> when (request.kind) {
                RequestKind.EXTRA_TIME -> "$name ${formatMinutes(request.grantedMinutes ?: 0)} verdi"
                RequestKind.EXTRA_OPENINGS -> "$name ${request.grantedOpenings ?: 0} açma daha verdi"
                RequestKind.RULE_PROPOSAL -> "$name önerini kabul etti, kurallar değişti"
                RequestKind.APP_APPROVAL -> "$name uygulamayı onayladı"
                RequestKind.TASK -> "$name onayladı, ${formatMinutes(request.grantedMinutes ?: 0)} kazandın"
            }
        }
        app.notifier.info(request.id, request.label.ifEmpty { "Kural önerisi" }, text)
    }

    private fun statusText(evaluation: Evaluation): String {
        val window = evaluation.activeWindows.firstOrNull { it.window.wholePhone }
        val place = evaluation.activePlaces.firstOrNull { it.lockPhone }
        val limit = evaluation.totalLimitMillis
        return when {
            evaluation.lockActive -> "${evaluation.lock!!.by.ifEmpty { app.store.value.managerName ?: "Yöneticin" }} telefonu kilitledi"
            place != null -> "${place.name}: telefon kilitli"
            window != null -> "${window.window.name} kilidi sürüyor"
            evaluation.breakUntil != null -> "Mola, saat ${clockUp(evaluation.breakUntil!!)} olunca biter"
            evaluation.holiday != null -> "Tatil: ${formatHoliday(evaluation.holiday)}"
            limit == null -> "Kurallar işliyor"
            limit <= evaluation.totalUsedMillis -> evaluation.grantMillisLeft[TimeTarget(TargetType.DEVICE)]
                ?.let { "Süre doldu, ek süreden kalan: ${formatRemaining(it)}" } ?: "Bugünkü ekran süresi doldu"
            else -> "Bugün kalan: ${formatRemaining(limit - evaluation.totalUsedMillis)}"
        }
    }

    private fun List<SupervisionRequest>.replace(new: SupervisionRequest) = map { if (it.id == new.id) new else it }

    companion object {
        /** Kilitli ayarlar açma koduyla bu kadar açılır. */
        const val SETTINGS_OPEN_MINUTES = 10
        private const val MIN_TICK_MILLIS = 500L
        private const val BOOT_SETTLE_MILLIS = 120_000L
        private const val TICK_SCREEN_ON_MILLIS = 10_000L
        private const val TICK_SOS_MILLIS = 5_000L
        private const val TICK_CLOCK_MILLIS = 5_000L
        private const val TICK_SCREEN_OFF_MILLIS = 60_000L
        private const val IDLE_MILLIS = 60_000L
        private const val REPORT_TIMEOUT_MILLIS = 30_000L
        private const val USAGE_WRITE_EVERY_MILLIS = 60_000L
        private const val LOCK_NOTICE = "anlik-kilit"
        private const val CUT_NOTICE = "internet"
        private const val BONUS_NEWS_MILLIS = 12 * 3_600_000L
        private const val MAX_WRONG_CODES = 5
        private const val CODE_PAUSE_MILLIS = 5 * 60_000L
    }
}
