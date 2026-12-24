package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import java.time.ZoneId

enum class AppKind {
    /** Telefonun çalışması için gerekenler: ana ekran, ayarlar, saat (alarm), klavye, bu uygulama. */
    CORE,

    /** Arama ve SMS. */
    PHONE,

    /** Varsayılan olarak açık kalır, yönetici çıkarabilir. */
    MAPS,

    /** Varsayılan olarak açık kalır, yönetici çıkarabilir. */
    BANK,
    NORMAL,
}

data class AppEntry(
    val packageName: String,
    val kind: AppKind = AppKind.NORMAL,
    /** Kurulumdan önce telefonda olan veya sistemle gelen uygulama; ayrıca onay istemez. */
    val preinstalled: Boolean = true,
    /** Gün içinde kaldırılmış uygulama. Kilitlenmez ama kullanılmış süresi toplamdan düşmez. */
    val installed: Boolean = true,
    /** Chrome dışında bir tarayıcı. Site listesini uygulatamadığımız için liste açıkken kapanır. */
    val otherBrowser: Boolean = false,
    val category: AppCategory? = null,
    /** Ayarlar ve uygulama kaldırma ekranı. Play sürümünde korumanın izinleri buradan kapatılabilir. */
    val settings: Boolean = false,
)

/** Telefonun çalışması ve arama için gerekenler: hiçbir süre veya saat kuralı kapatmaz. */
val AppEntry.isEssential: Boolean get() = kind == AppKind.CORE || kind == AppKind.PHONE

fun Policy.isAlwaysOpen(app: AppEntry): Boolean = when (app.kind) {
    AppKind.CORE, AppKind.PHONE -> true
    AppKind.MAPS, AppKind.BANK -> app.packageName !in notAlwaysOpen || app.packageName in alwaysOpen
    AppKind.NORMAL -> app.packageName in alwaysOpen
}

fun Policy.isApproved(app: AppEntry, nowMillis: Long): Boolean =
    app.preinstalled || app.packageName in approvedApps || nowMillis < (trialApps[app.packageName] ?: Long.MIN_VALUE)

fun Policy.approve(pkg: String): Policy = copy(approvedApps = approvedApps + pkg, trialApps = trialApps - pkg)

/** [untilMillis] anına kadar açık kalır, sonra yöneticiye yeniden sorulur. */
fun Policy.tryUntil(pkg: String, untilMillis: Long): Policy = copy(approvedApps = approvedApps - pkg, trialApps = trialApps + (pkg to untilMillis))

fun Policy.disapprove(pkg: String): Policy = copy(approvedApps = approvedApps - pkg, trialApps = trialApps - pkg)

sealed interface BlockReason {
    /** Yeni yüklendi, yönetici henüz onaylamadı. */
    data object NotApproved : BlockReason

    data object BlockedByManager : BlockReason

    /** Site listesi açık ve bu tarayıcı listeyi uygulamıyor. */
    data object OtherBrowser : BlockReason

    /** Kullanım erişimi kapatılmış: süre ölçülemediği için yalnızca açık kalması gerekenler çalışır. */
    data object UsageAccessLost : BlockReason

    /** Telefonun saati elle ayarlanmış; bkz. [ClockWatch]. */
    data object ClockNotTrusted : BlockReason

    /** Yönetici ayarları kilitledi; bkz. [Policy.settingsLocked]. */
    data object SettingsLocked : BlockReason
    data class AppLimit(val limitMinutes: Int) : BlockReason
    data class GroupLimit(val groupId: String, val name: String, val limitMinutes: Int) : BlockReason
    data class TotalLimit(val limitMinutes: Int) : BlockReason

    /** Bugünkü açma hakkı bitti. */
    data class OpeningLimit(val allowed: Int) : BlockReason
    data class Window(val windowId: String, val name: String, val until: Instant) : BlockReason

    /** Uygulama yalnızca belirli saatlerde açılıyor. [until] bir sonraki açılış, hiç günü yoksa `null`. */
    data class OutsideHours(val until: Instant?) : BlockReason

    /** Aralıksız kullanımdan sonra zorunlu mola. */
    data class Break(val until: Instant) : BlockReason

    /** Yönetici telefonu kilitledi. [until] yoksa yönetici açana kadar sürer. */
    data class Locked(val until: Instant?) : BlockReason

    /** Yönetici bu uygulamayı veya grubunu o an için kapattı. */
    data class ClosedNow(val until: Instant?) : BlockReason

    /** Telefon, bu uygulamanın kapandığı bir yerde. */
    data class AtPlace(val placeId: String, val name: String) : BlockReason
}

data class Decision(
    /** Ek süre olmasaydı uygulamayı kapatacak sebepler. */
    val reasons: List<BlockReason> = emptyList(),
    /** Uygulamayı bu sebeplere rağmen açık tutan ek süreler. */
    val coveredBy: List<String> = emptyList(),
    /** Kapanmasına kalan kullanım süresi; sınır yoksa `null`. */
    val remainingMillis: Long? = null,
) {
    val blocked: Boolean get() = reasons.isNotEmpty() && coveredBy.isEmpty()
}

data class ActiveWindow(val window: TimeWindow, val until: Instant)

data class Evaluation(
    /** Hesapta kullanılan kurallar. Kendiliğinden dolan gruplar dolmuş haldedir. */
    val policy: Policy,
    val day: UsageDay,
    val decisions: Map<String, Decision>,
    /** Aynı kişinin diğer cihazlarındaki kullanım bunlara dahildir; [here] yalnızca bu telefonunkidir. */
    val usedByPackage: Map<String, Long>,
    val usedByGroup: Map<String, Long>,
    val here: DayUsage,
    /** Bugün süresi olan gruplar; bulunulan yerin eklediği süre dahildir. */
    val groupLimitMillis: Map<String, Long>,
    /** Açma sınırı olan uygulamaların bugünkü sayıları. */
    val openings: Map<String, OpeningCount>,
    /** Toplam süreye sayılan kullanım, diğer cihazlar dahil. Her zaman açık uygulamalar (arama, harita, banka) sayılmaz. */
    val totalUsedMillis: Long,
    val totalLimitMillis: Long?,
    val activeWindows: List<ActiveWindow>,
    /** Telefonun şu an bulunduğu yerler. */
    val activePlaces: List<Place>,
    /** Bulunulan yerde veya tatilde süre, açma sayısı, mola ve saat kilitleri işlemiyor. */
    val limitsOff: Boolean,
    /** Bugün geçerli olan tatil. */
    val holiday: Holiday?,
    /** Mola sürüyorsa biteceği an. */
    val breakUntil: Instant?,
    /** Molaya kalan kullanım; mola kuralı yoksa veya mola sürüyorsa `null`. */
    val untilBreakMillis: Long?,
    /** Ekran renksiz olmalı. */
    val grayscale: Boolean,
    /** Şu an geçerli olan veya geri sayımı süren anlık kilit. */
    val lock: InstantLock?,
    val lockActive: Boolean,
    val activeBlocks: List<InstantBlock>,
    val internetCut: InternetCut?,
    /** Kendisi kapalı olduğu için sitesi de kapanan uygulamalar. Süresi dolunca kaldırılmış olanlar da sayılır. */
    val sitesClosedFor: Set<String>,
    val alwaysOpenPackages: Set<String>,
    /** Verilmiş veya kazanılmış ama henüz kullanılmamış süre. */
    val grantMillisLeft: Map<TimeTarget, Long>,
    /** Kararların en geç bu kadar sonra yeniden hesaplanması gerekir. */
    val recheckInMillis: Long,
) {
    val blockedPackages: Set<String> get() = decisions.filterValues { it.blocked }.keys

    /** Bütün telefonu kapsayan bir sebep: kilit ekranı bunu gösterir. */
    val wholePhoneReason: BlockReason?
        get() = lock?.takeIf { lockActive }?.reason
            ?: activePlaces.firstOrNull { it.lockPhone }?.reason
            ?: activeWindows.firstOrNull { it.window.wholePhone }?.let { BlockReason.Window(it.window.id, it.window.name, it.until) }
            ?: totalLimitMillis?.takeIf { totalUsedMillis >= it }
                ?.let { BlockReason.TotalLimit((it / MILLIS_PER_MINUTE).toInt()) }
            ?: breakUntil?.let(BlockReason::Break)

    val cameraOff: Boolean get() = policy.cameraOff || activePlaces.any { it.cameraOff } || activeWindows.any { it.window.cameraOff }

    /** Açık kalan uygulamaların bildirimleri susmalı. */
    val quiet: Boolean get() = activeWindows.any { it.window.quiet }

    /** Ana ekrandan kaybolması gerekenler. */
    val hiddenPackages: Set<String>
        get() = if (policy.hideBlocked) decisions.filterValues { BlockReason.BlockedByManager in it.reasons }.keys else emptySet()
}

internal val InstantLock.reason get() = BlockReason.Locked(untilMillis?.let(Instant::ofEpochMilli))
internal val Place.reason get() = BlockReason.AtPlace(id, name)
internal val InstantBlock.reason get() = BlockReason.ClosedNow(untilMillis?.let(Instant::ofEpochMilli))

/**
 * "Şu an hangi uygulama kapalı olmalı?" sorusunun tek cevabı. Android'e bağlı değildir ve durum tutmaz.
 *
 * Ek süre, verildiği düzeyi ve ondan geniş olanları aşar: uygulamaya verilen süre o uygulamanın, grubunun
 * ve telefonun sınırını; gruba verilen süre grubun ve telefonun sınırını; telefona verilen süre yalnızca
 * toplam sınırı aşar. Saat ve yer kilidini yalnızca yöneticinin verdiği süre aşar, kendiliğinden açılan 5 dakika aşmaz.
 * Uygulamanın kendi saatlerini yalnızca o uygulamaya verilen süre aşar. Anlık kilidi ve anlık kapatmayı
 * ([RemoteControl]) hiçbir süre aşmaz, yöneticinin açması gerekir; mola da ancak bitince kalkar.
 */
object RuleEngine {
    fun evaluate(
        now: Instant,
        zone: ZoneId,
        rules: Policy,
        apps: List<AppEntry>,
        usage: List<UsageInterval>,
        grants: List<Grant> = emptyList(),
        consumedByGrant: Map<String, Long> = emptyMap(),
        foreground: Set<String> = emptySet(),
        usageAccessOk: Boolean = true,
        control: RemoteControl = RemoteControl(),
        extraOpenings: List<ExtraOpenings> = emptyList(),
        /** Telefonun bulunduğu yerlerin kimlikleri ([Presence]). */
        placeIds: Set<String> = emptySet(),
        /** Aynı kişinin diğer cihazlarında bugün geçen süre; sınırlara sayılır. */
        elsewhere: DayUsage = DayUsage.NONE,
        clockTrusted: Boolean = true,
    ): Evaluation {
        val policy = rules.withAutoGroups(apps)
        val day = UsageDay.at(now, policy.resetMinute, zone)
        val holiday = policy.holiday?.takeIf { day.date in it }
        val activePlaces = policy.places.filter { it.id in placeIds }
        val placeLimitsOff = activePlaces.any { it.limitsOff }
        val limitsOff = placeLimitsOff || holiday?.limitsOff == true
        val extraMinutes = maxOf(activePlaces.maxOfOrNull { it.extraMinutes } ?: 0, holiday?.extraMinutes ?: 0)
        fun WeekLimit.today(day: UsageDay): Int? = if (limitsOff) null else forDay(day.dayOfWeek)?.plus(extraMinutes)

        val today = usage.mapNotNull { it.clip(day.start.toEpochMilli(), now.toEpochMilli()) }
        val usedHere = today.millisByPackage()
        val groupsHere = policy.groups.associate { group ->
            group.id to today.filter { it.packageName in group.packages }.unionMillis()
        }
        val usedByPackage = usedHere + elsewhere.byPackage.mapValues { (pkg, millis) -> millis + (usedHere[pkg] ?: 0) }
        val usedByGroup = groupsHere.mapValues { (id, millis) -> millis + (elsewhere.byGroup[id] ?: 0) }
        val countable = apps.filterNot(policy::isAlwaysOpen).mapTo(HashSet()) { it.packageName }
        val counted = today.filter { it.packageName in countable }
        val totalHere = counted.unionMillis()
        val totalUsed = totalHere + elsewhere.totalMillis
        val totalLimit = policy.totalLimit.today(day)
        val activeWindows = if (placeLimitsOff) emptyList() else policy.windows.mapNotNull { window ->
            window.current(now, zone)?.takeUnless { policy.windowsOffOn(it.date) }?.let { ActiveWindow(window, it.end) }
        }
        val breakRule = policy.breaks?.takeUnless { limitsOff }
        val breakState = breakRule?.stateAt(counted, now.toEpochMilli())
        val breakUntil = breakState?.untilMillis?.let(Instant::ofEpochMilli)
        val untilBreak = breakState?.takeIf { it.untilMillis == null }?.let { breakRule.afterMinutes * MILLIS_PER_MINUTE - it.usedMillis }

        val nowMillis = now.toEpochMilli()
        val lock = control.lock?.takeIf { it.isInForce(nowMillis) }
        val lockActive = lock?.isActive(nowMillis) == true
        val activeBlocks = control.blocks.filter { it.isActive(nowMillis) }
        val internetCut = control.internetCut?.takeIf { it.isActive(nowMillis) }

        val openings = apps.filterNot { it.isEssential }.mapNotNull { app ->
            val limit = policy.openingLimits[app.packageName]?.takeUnless { limitsOff }?.forDay(day.dayOfWeek) ?: return@mapNotNull null
            app.packageName to countOpenings(app.packageName, limit, today, day.start.toEpochMilli(), nowMillis, extraOpenings)
        }.toMap()

        fun decisionFor(app: AppEntry): Decision {
            val limits = limitsFor(app, policy, { it.today(day) }, usedByPackage, usedByGroup, totalUsed)
            val reasons = commandReasons(app, policy, lock?.takeIf { lockActive }, activeBlocks) +
                placeReasons(app, policy, activePlaces) +
                blockingReasons(app, policy, now, usageAccessOk, clockTrusted, limits, activeWindows, openings[app.packageName]) +
                listOfNotNull(
                    policy.appHours[app.packageName]?.takeUnless { limitsOff || app.isEssential }?.closedAt(now, zone),
                    breakUntil?.takeUnless { app.isEssential || policy.isAlwaysOpen(app) }?.let(BlockReason::Break),
                )
            return decide(app, policy, now, limits, reasons, grants, consumedByGrant)
        }
        val decisions = apps.filter { it.installed }.associate { it.packageName to decisionFor(it) }
        val entries = apps.associateBy { it.packageName }
        val sitesClosed = policy.web.closeSiteOf.filterTo(HashSet()) { pkg ->
            (decisions[pkg] ?: decisionFor(AppEntry(pkg, entries[pkg]?.kind ?: AppKind.NORMAL, preinstalled = true, installed = false))).blocked
        }

        val schedules: List<Schedule> = policy.windows + policy.appHours.values.flatten() + listOfNotNull(policy.grayHours)
        val boundaries = schedules.flatMap { listOfNotNull(it.activeUntil(now, zone), it.nextStart(now, zone)) } + day.end +
            (listOfNotNull(lock?.startsAtMillis, lock?.untilMillis, internetCut?.untilMillis, breakState?.untilMillis) +
                activeBlocks.mapNotNull { it.untilMillis } + policy.trialApps.values)
                .filter { it > nowMillis }.map(Instant::ofEpochMilli)
        val untilBoundary = boundaries.minOf { it.toEpochMilli() - now.toEpochMilli() }
        val untilLimit = (foreground.mapNotNull { decisions[it]?.takeIf { d -> !d.blocked }?.remainingMillis } +
            listOfNotNull(untilBreak?.takeIf { foreground.any { it in countable } })).minOrNull()

        // Son hakkıyla açılan uygulamadan çıkıldıysa, geri dönme süresi bitince kapanır.
        val untilLastOpeningEnds = openings
            .filter { (pkg, count) -> pkg !in foreground && count.used >= count.allowed && !count.exhausted }
            .minOfOrNull { (_, count) -> count.currentUntilMillis!! + 1 - nowMillis } ?: Long.MAX_VALUE

        return Evaluation(
            policy = policy,
            day = day,
            decisions = decisions,
            usedByPackage = usedByPackage,
            usedByGroup = usedByGroup,
            here = DayUsage(totalHere, usedHere, groupsHere),
            groupLimitMillis = policy.groups.mapNotNull { g -> g.limit.today(day)?.let { g.id to it * MILLIS_PER_MINUTE } }.toMap(),
            openings = openings,
            totalUsedMillis = totalUsed,
            totalLimitMillis = totalLimit?.let { it * MILLIS_PER_MINUTE },
            activeWindows = activeWindows,
            activePlaces = activePlaces,
            limitsOff = limitsOff,
            holiday = holiday,
            breakUntil = breakUntil,
            untilBreakMillis = untilBreak,
            grayscale = !limitsOff && policy.grayHours?.activeUntil(now, zone) != null,
            lock = lock,
            lockActive = lockActive,
            activeBlocks = activeBlocks,
            internetCut = internetCut,
            sitesClosedFor = sitesClosed,
            alwaysOpenPackages = apps.filter(policy::isAlwaysOpen).mapTo(HashSet()) { it.packageName },
            grantMillisLeft = grants.groupBy { it.target }
                .mapValues { (_, own) -> own.sumOf { (it.millis - (consumedByGrant[it.id] ?: 0)).coerceAtLeast(0) } }.filterValues { it > 0 },
            recheckInMillis = minOf(untilBoundary, untilLimit ?: Long.MAX_VALUE, untilLastOpeningEnds).coerceAtLeast(0),
        )
    }

    /**
     * [from] ile [to] arasındaki kullanımı, o sırada uygulamayı açık tutan ek sürelerden düşer.
     * [previous] bu aralığın başında geçerli olan değerlendirmedir.
     */
    fun chargeGrants(
        previous: Evaluation,
        usage: List<UsageInterval>,
        from: Long,
        to: Long,
        consumedByGrant: Map<String, Long>,
    ): Map<String, Long> {
        val packagesByGrant = HashMap<String, MutableSet<String>>()
        previous.decisions.forEach { (pkg, decision) ->
            decision.coveredBy.forEach { packagesByGrant.getOrPut(it) { HashSet() } += pkg }
        }
        if (packagesByGrant.isEmpty()) return consumedByGrant
        val recent = usage.mapNotNull { it.clip(from, to) }
        val result = consumedByGrant.toMutableMap()
        packagesByGrant.forEach { (grantId, packages) ->
            val used = recent.filter { it.packageName in packages }.unionMillis()
            if (used > 0) result[grantId] = (result[grantId] ?: 0) + used
        }
        return result
    }

    /** Uygulama şu an kendi saatlerinin dışındaysa sebebi. */
    private fun List<Hours>.closedAt(now: Instant, zone: ZoneId): BlockReason? =
        if (isEmpty() || any { it.current(now, zone) != null }) null else BlockReason.OutsideHours(mapNotNull { it.nextStart(now, zone) }.minOrNull())

    private class Limit(val reason: BlockReason, val remainingMillis: Long)

    private fun limitsFor(
        app: AppEntry,
        policy: Policy,
        today: (WeekLimit) -> Int?,
        usedByPackage: Map<String, Long>,
        usedByGroup: Map<String, Long>,
        totalUsed: Long,
    ): List<Limit> {
        if (app.isEssential) return emptyList()
        val pkg = app.packageName
        return buildList {
            policy.appLimits[pkg]?.let(today)?.let { minutes ->
                add(Limit(BlockReason.AppLimit(minutes), minutes * MILLIS_PER_MINUTE - (usedByPackage[pkg] ?: 0)))
            }
            policy.groups.filter { pkg in it.packages }.forEach { group ->
                today(group.limit)?.let { minutes ->
                    add(
                        Limit(
                            BlockReason.GroupLimit(group.id, group.name, minutes),
                            minutes * MILLIS_PER_MINUTE - (usedByGroup[group.id] ?: 0),
                        ),
                    )
                }
            }
            if (!policy.isAlwaysOpen(app)) {
                today(policy.totalLimit)?.let { minutes ->
                    add(Limit(BlockReason.TotalLimit(minutes), minutes * MILLIS_PER_MINUTE - totalUsed))
                }
            }
        }
    }

    private fun commandReasons(
        app: AppEntry,
        policy: Policy,
        lock: InstantLock?,
        blocks: List<InstantBlock>,
    ): List<BlockReason> = buildList {
        if (lock != null && !policy.isOpenInLock(app)) add(lock.reason)
        if (!app.isEssential) {
            blocks.filter { it.target.includes(app, policy) }.forEach { add(it.reason) }
        }
    }

    private fun placeReasons(app: AppEntry, policy: Policy, places: List<Place>): List<BlockReason> = places.filter { place ->
        val closesApp = !app.isEssential &&
            (app.packageName in place.closedApps || place.closedGroups.any { app.packageName in policy.group(it)?.packages.orEmpty() })
        closesApp || (place.lockPhone && !policy.isOpenInLock(app))
    }.map { it.reason }

    private fun blockingReasons(
        app: AppEntry,
        policy: Policy,
        now: Instant,
        usageAccessOk: Boolean,
        clockTrusted: Boolean,
        limits: List<Limit>,
        activeWindows: List<ActiveWindow>,
        openings: OpeningCount?,
    ): List<BlockReason> = buildList {
        // Onay denetimi önce gelir: sonradan yüklenen bir uygulama kendini SMS veya ana ekran uygulaması
        // olarak seçtirip onaydan kaçamasın.
        if (!policy.isApproved(app, now.toEpochMilli())) add(BlockReason.NotApproved)
        // Kullanım erişimi kapandıysa veya saat bozulduysa düzeltilebilsin diye ayarlar da açılır.
        if (app.settings && policy.settingsLocked && usageAccessOk && clockTrusted) add(BlockReason.SettingsLocked)
        if (app.isEssential) return@buildList

        val alwaysOpen = policy.isAlwaysOpen(app)
        if (app.packageName in policy.blockedApps) add(BlockReason.BlockedByManager)
        if (app.otherBrowser && policy.web.siteMode != SiteMode.OFF && app.packageName !in policy.web.openBrowsers) add(BlockReason.OtherBrowser)
        // Ayarlar açık kalmazsa saat düzeltilemez.
        if (!clockTrusted && !alwaysOpen && !app.settings) add(BlockReason.ClockNotTrusted)
        if (!usageAccessOk && !alwaysOpen) add(BlockReason.UsageAccessLost)
        limits.filter { it.remainingMillis <= 0 }.forEach { add(it.reason) }
        if (openings?.exhausted == true) add(BlockReason.OpeningLimit(openings.allowed))
        activeWindows.filter { (window, _) ->
            if (window.wholePhone) {
                !alwaysOpen
            } else {
                window.groupIds.any { id -> policy.group(id)?.packages?.contains(app.packageName) == true }
            }
        }.forEach { (window, until) -> add(BlockReason.Window(window.id, window.name, until)) }
    }

    private fun decide(
        app: AppEntry,
        policy: Policy,
        now: Instant,
        limits: List<Limit>,
        reasons: List<BlockReason>,
        grants: List<Grant>,
        consumed: Map<String, Long>,
    ): Decision {
        if (reasons.isEmpty()) return Decision(remainingMillis = limits.minOfOrNull { it.remainingMillis })

        val uncovered = reasons.toMutableList()
        val used = ArrayList<Grant>()
        val candidates = grants
            .filter { it.target.includes(app, policy) && it.millis > (consumed[it.id] ?: 0) }
            .sortedWith(compareBy({ it.target.type }, { it.source == GrantSource.MANAGER }, { it.grantedAtMillis }))
        for (grant in candidates) {
            if (uncovered.removeAll { grant.covers(it, now) }) used += grant
            if (uncovered.isEmpty()) break
        }
        if (uncovered.isNotEmpty()) return Decision(reasons, remainingMillis = 0)

        val inWindow = reasons.any { it is BlockReason.Window || it is BlockReason.AtPlace || it is BlockReason.OutsideHours }
        val untilGrantEnds = used.minOf { grant ->
            val budget = grant.millis - (consumed[grant.id] ?: 0)
            if (inWindow) minOf(budget, grant.clockEndMillis - now.toEpochMilli()) else budget
        }
        val untilOtherLimit = limits.filter { it.remainingMillis > 0 && used.none { g -> g.covers(it.reason, now) } }
            .minOfOrNull { it.remainingMillis }
        return Decision(reasons, used.map { it.id }, minOf(untilGrantEnds, untilOtherLimit ?: Long.MAX_VALUE))
    }

    /** Saat kilidi içinde verilen süre saat olarak işler; sabaha saklanamaz. */
    private val Grant.clockEndMillis: Long get() = grantedAtMillis + millis

    private fun TimeTarget.includes(app: AppEntry, policy: Policy): Boolean = when (type) {
        TargetType.APP -> id == app.packageName
        TargetType.GROUP -> policy.group(id)?.packages?.contains(app.packageName) == true
        TargetType.DEVICE -> true
    }

    private fun Grant.covers(reason: BlockReason, now: Instant): Boolean = when (reason) {
        BlockReason.NotApproved, BlockReason.BlockedByManager, BlockReason.OtherBrowser, BlockReason.UsageAccessLost, BlockReason.ClockNotTrusted,
        BlockReason.SettingsLocked,
        is BlockReason.Locked, is BlockReason.ClosedNow, is BlockReason.Break,
        -> false
        is BlockReason.OutsideHours ->
            target.type == TargetType.APP && source == GrantSource.MANAGER && now.toEpochMilli() < clockEndMillis
        is BlockReason.AppLimit, is BlockReason.OpeningLimit -> target.type == TargetType.APP
        is BlockReason.GroupLimit ->
            target.type == TargetType.APP || (target.type == TargetType.GROUP && target.id == reason.groupId)
        is BlockReason.TotalLimit -> true
        is BlockReason.Window, is BlockReason.AtPlace -> source == GrantSource.MANAGER && now.toEpochMilli() < clockEndMillis
    }
}
