package io.github.mrcan321.dijitalsaglik.core

import java.time.DayOfWeek
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuleEngineTest {
    private val noon = at(MON, "12:00")
    private val morning = at(MON, "08:00")

    private fun evaluate(
        policy: Policy,
        usage: List<UsageInterval> = emptyList(),
        now: Instant = noon,
        apps: List<AppEntry> = APPS,
        grants: List<Grant> = emptyList(),
        consumed: Map<String, Long> = emptyMap(),
        foreground: Set<String> = emptySet(),
        usageAccessOk: Boolean = true,
        clockTrusted: Boolean = true,
    ) = RuleEngine.evaluate(now, IST, policy, apps, usage, grants, consumed, foreground, usageAccessOk, clockTrusted = clockTrusted)

    private fun managerGrant(target: TimeTarget, minutes: Int, at: Instant = noon) =
        Grant("m", target, minutes, at.toEpochMilli(), GrantSource.MANAGER)

    private fun autoGrant(target: TimeTarget, at: Instant = noon) =
        Grant("a", target, AUTO_GRANT_MINUTES, at.toEpochMilli(), GrantSource.AUTO)

    private val insta = TimeTarget(TargetType.APP, INSTA)
    private val social = TimeTarget(TargetType.GROUP, SOCIAL.id)
    private val device = TimeTarget(TargetType.DEVICE)

    @Test
    fun `kural yoksa hicbir sey kapanmaz`() {
        assertEquals(emptySet(), evaluate(Policy(), listOf(used(INSTA, morning, 200))).blockedPackages)
    }

    @Test
    fun `uygulama siniri yalnizca o uygulamayi kapatir`() {
        val policy = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(30)))
        assertEquals(emptySet(), evaluate(policy, listOf(used(INSTA, morning, 29))).blockedPackages)
        val done = evaluate(policy, listOf(used(INSTA, morning, 30)))
        assertEquals(setOf(INSTA), done.blockedPackages)
        assertEquals(0, done.decisions.getValue(INSTA).remainingMillis)
        assertNull(done.decisions.getValue(WHATSAPP).remainingMillis)
    }

    @Test
    fun `her gunun siniri ayridir`() {
        val policy = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(30).with(DayOfWeek.SATURDAY, 120)))
        val saturday = at(SAT, "12:00")
        assertEquals(
            emptySet(),
            evaluate(policy, listOf(used(INSTA, at(SAT, "08:00"), 60)), now = saturday).blockedPackages,
        )
    }

    @Test
    fun `sifir dakika o gun tamamen kapali demektir`() {
        assertEquals(setOf(INSTA), evaluate(Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(0)))).blockedPackages)
    }

    @Test
    fun `sifirlama saatinden onceki kullanim yeni gune gecmez`() {
        val policy = Policy(resetMinute = 4 * 60, appLimits = mapOf(INSTA to WeekLimit.everyDay(30)))
        val usage = listOf(used(INSTA, at(TUE, "03:20"), 40))
        assertEquals(setOf(INSTA), evaluate(policy, usage, now = at(TUE, "03:59")).blockedPackages)
        assertEquals(emptySet(), evaluate(policy, usage, now = at(TUE, "04:00")).blockedPackages)
    }

    @Test
    fun `grup suresi uyelerin toplamidir`() {
        val policy = Policy(groups = listOf(SOCIAL))
        val usage = listOf(used(INSTA, morning, 40), used(TIKTOK, at(MON, "09:00"), 20))
        assertEquals(setOf(INSTA, TIKTOK), evaluate(policy, usage).blockedPackages)
    }

    @Test
    fun `toplam sure dolunca arama sms harita ve banka acik kalir`() {
        val policy = Policy(totalLimit = WeekLimit.everyDay(60))
        val result = evaluate(policy, listOf(used(INSTA, morning, 60)))
        assertEquals(setOf(INSTA, TIKTOK, WHATSAPP), result.blockedPackages)
        assertIs<BlockReason.TotalLimit>(result.wholePhoneReason)
    }

    @Test
    fun `harita ve telefon kullanimi toplamdan dusmez`() {
        val policy = Policy(totalLimit = WeekLimit.everyDay(60))
        val usage = listOf(used(MAPS, morning, 120), used(SMS, at(MON, "10:00"), 30), used(INSTA, at(MON, "11:00"), 10))
        val result = evaluate(policy, usage)
        assertEquals(minutes(10), result.totalUsedMillis)
        assertEquals(emptySet(), result.blockedPackages)
    }

    @Test
    fun `yonetici whatsappi acik birakabilir ve haritayi kapatabilir`() {
        val policy = Policy(
            totalLimit = WeekLimit.everyDay(60),
            alwaysOpen = setOf(WHATSAPP),
            notAlwaysOpen = setOf(MAPS),
        )
        assertEquals(setOf(INSTA, TIKTOK, MAPS), evaluate(policy, listOf(used(INSTA, morning, 60))).blockedPackages)
    }

    @Test
    fun `her zaman acik uygulamanin kendi siniri yine gecerlidir`() {
        val policy = Policy(alwaysOpen = setOf(WHATSAPP), appLimits = mapOf(WHATSAPP to WeekLimit.everyDay(30)))
        assertEquals(setOf(WHATSAPP), evaluate(policy, listOf(used(WHATSAPP, morning, 30))).blockedPackages)
    }

    @Test
    fun `arama ve sms hicbir kuralla kapanmaz`() {
        val policy = Policy(
            totalLimit = WeekLimit.everyDay(0),
            appLimits = mapOf(SMS to WeekLimit.everyDay(0)),
            windows = listOf(NIGHT),
            blockedApps = setOf(SMS, LAUNCHER),
        )
        val blocked = evaluate(policy, now = at(MON, "23:30")).blockedPackages
        assertFalse(SMS in blocked)
        assertFalse(LAUNCHER in blocked)
    }

    @Test
    fun `gun icinde kaldirilan uygulamanin suresi toplamda kalir`() {
        val policy = Policy(totalLimit = WeekLimit.everyDay(60))
        val apps = APPS + AppEntry(GAME, installed = false)
        val result = evaluate(policy, listOf(used(GAME, morning, 60)), apps = apps)
        assertEquals(minutes(60), result.totalUsedMillis)
        assertFalse(GAME in result.decisions)
        assertTrue(INSTA in result.blockedPackages)
    }

    @Test
    fun `gece kilidi acik kalacaklar disinda her seyi kapatir`() {
        val result = evaluate(Policy(windows = listOf(NIGHT)), now = at(TUE, "01:00"))
        assertEquals(setOf(INSTA, TIKTOK, WHATSAPP), result.blockedPackages)
        assertIs<BlockReason.Window>(result.wholePhoneReason)
    }

    @Test
    fun `grup icin saat kilidi yalnizca grubu kapatir`() {
        val lesson = TimeWindow(
            "ders", "Ders", (1..5).toSet(), 9 * 60, 15 * 60, wholePhone = false, groupIds = setOf(SOCIAL.id),
        )
        val policy = Policy(groups = listOf(SOCIAL.copy(limit = WeekLimit.NONE)), windows = listOf(lesson))
        assertEquals(setOf(INSTA, TIKTOK), evaluate(policy).blockedPackages)
        assertEquals(emptySet(), evaluate(policy, now = at(SAT, "12:00")).blockedPackages)
        // Grubu silinmiş kilit bütün telefonu kapatmaya dönüşmemeli.
        assertEquals(emptySet(), evaluate(policy.copy(groups = emptyList())).blockedPackages)
    }

    @Test
    fun `yeni uygulama onaylanana kadar kapali`() {
        val apps = APPS + AppEntry(GAME, preinstalled = false)
        assertEquals(setOf(GAME), evaluate(Policy(), apps = apps).blockedPackages)
        assertEquals(emptySet(), evaluate(Policy(approvedApps = setOf(GAME)), apps = apps).blockedPackages)
    }

    @Test
    fun `yeni uygulama kendini sms uygulamasi yaparak onaydan kacamaz`() {
        val apps = APPS + AppEntry(GAME, AppKind.PHONE, preinstalled = false)
        assertEquals(setOf(GAME), evaluate(Policy(), apps = apps).blockedPackages)
    }

    @Test
    fun `kullanim erisimi kapatilirsa yalnizca acik kalacaklar calisir`() {
        val result = evaluate(Policy(), usageAccessOk = false)
        assertEquals(setOf(INSTA, TIKTOK, WHATSAPP), result.blockedPackages)
    }

    @Test
    fun `saat elle ayarlanirsa ek sure de acmaz, saati duzeltmek icin ayarlar acilir`() {
        val settings = "ayarlar"
        val apps = APPS + AppEntry(settings, settings = true)
        val policy = Policy(settingsLocked = true)
        assertEquals(setOf(settings), evaluate(policy, apps = apps).blockedPackages)
        val result = evaluate(policy, apps = apps, grants = listOf(managerGrant(insta, 15)), clockTrusted = false)
        assertEquals(setOf(INSTA, TIKTOK, WHATSAPP), result.blockedPackages)
    }

    // --- Ek süre ---

    @Test
    fun `uygulamaya verilen sure uygulama grup ve toplam sinirini asar`() {
        val policy = Policy(
            totalLimit = WeekLimit.everyDay(60),
            appLimits = mapOf(INSTA to WeekLimit.everyDay(30)),
            groups = listOf(SOCIAL),
        )
        val result = evaluate(policy, listOf(used(INSTA, morning, 60)), grants = listOf(managerGrant(insta, 15)))
        assertEquals(setOf(TIKTOK, WHATSAPP), result.blockedPackages)
        assertEquals(minutes(15), result.decisions.getValue(INSTA).remainingMillis)
    }

    @Test
    fun `telefona verilen sure uygulamanin kendi sinirini asmaz`() {
        val policy = Policy(totalLimit = WeekLimit.everyDay(60), appLimits = mapOf(INSTA to WeekLimit.everyDay(30)))
        val result = evaluate(policy, listOf(used(INSTA, morning, 60)), grants = listOf(managerGrant(device, 15)))
        assertEquals(setOf(INSTA), result.blockedPackages)
    }

    @Test
    fun `gruba verilen sure baska grubun sinirini asmaz`() {
        val video = AppGroup("video", "Video", setOf(TIKTOK), WeekLimit.everyDay(10))
        val policy = Policy(groups = listOf(SOCIAL, video))
        val result = evaluate(policy, listOf(used(TIKTOK, morning, 60)), grants = listOf(managerGrant(social, 15)))
        assertEquals(setOf(TIKTOK), result.blockedPackages)
    }

    @Test
    fun `erken onaylanan sure sinir dolmadan harcanmaz`() {
        val policy = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(30)))
        val grants = listOf(managerGrant(insta, 15))
        val before = evaluate(policy, listOf(used(INSTA, morning, 20)), grants = grants)
        val usage = listOf(used(INSTA, morning, 20), used(INSTA, noon, 10))
        val later = noon.plusSeconds(600)
        val consumed = RuleEngine.chargeGrants(before, usage, noon.toEpochMilli(), later.toEpochMilli(), emptyMap())
        assertEquals(emptyMap(), consumed)
        val after = evaluate(policy, usage, now = later, grants = grants, consumed = consumed)
        assertEquals(minutes(15), after.decisions.getValue(INSTA).remainingMillis)
    }

    @Test
    fun `verilen sure kullanildikca azalir ve bitince kapanir`() {
        val policy = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(30)))
        val grants = listOf(managerGrant(insta, 15))
        val first = evaluate(policy, listOf(used(INSTA, morning, 30)), grants = grants)
        val usage = listOf(used(INSTA, morning, 30), used(INSTA, noon, 10))
        val t1 = noon.plusSeconds(20 * 60)
        var consumed = RuleEngine.chargeGrants(first, usage, noon.toEpochMilli(), t1.toEpochMilli(), emptyMap())
        assertEquals(mapOf("m" to minutes(10)), consumed)
        val second = evaluate(policy, usage, now = t1, grants = grants, consumed = consumed)
        assertEquals(minutes(5), second.decisions.getValue(INSTA).remainingMillis)

        val usage2 = usage + used(INSTA, t1, 5)
        val t2 = t1.plusSeconds(300)
        consumed = RuleEngine.chargeGrants(second, usage2, t1.toEpochMilli(), t2.toEpochMilli(), consumed)
        assertEquals(setOf(INSTA), evaluate(policy, usage2, now = t2, grants = grants, consumed = consumed).blockedPackages)
    }

    @Test
    fun `gece kilidini yalnizca yoneticinin verdigi sure asar`() {
        val policy = Policy(windows = listOf(NIGHT))
        val late = at(MON, "23:30")
        assertTrue(INSTA in evaluate(policy, now = late, grants = listOf(autoGrant(insta, late))).blockedPackages)
        assertFalse(INSTA in evaluate(policy, now = late, grants = listOf(managerGrant(insta, 15, late))).blockedPackages)
    }

    @Test
    fun `gece verilen sure saat olarak isler`() {
        val policy = Policy(windows = listOf(NIGHT))
        val grant = managerGrant(insta, 15, at(MON, "23:30"))
        val result = evaluate(policy, now = at(MON, "23:40"), grants = listOf(grant))
        assertEquals(minutes(5), result.decisions.getValue(INSTA).remainingMillis)
        assertTrue(INSTA in evaluate(policy, now = at(MON, "23:45"), grants = listOf(grant)).blockedPackages)
    }

    @Test
    fun `ek sure onaysiz uygulamayi acmaz`() {
        val apps = APPS + AppEntry(GAME, preinstalled = false)
        val grants = listOf(managerGrant(TimeTarget(TargetType.APP, GAME), 15), managerGrant(device, 15))
        assertTrue(GAME in evaluate(Policy(), apps = apps, grants = grants).blockedPackages)
    }

    @Test
    fun `toplam sure ek sureyle acilinca uygulama siniri yine izlenir`() {
        val policy = Policy(totalLimit = WeekLimit.everyDay(60), appLimits = mapOf(INSTA to WeekLimit.everyDay(65)))
        val result = evaluate(policy, listOf(used(INSTA, morning, 60)), grants = listOf(managerGrant(device, 30)))
        assertEquals(minutes(5), result.decisions.getValue(INSTA).remainingMillis)
    }

    // --- Yeniden hesaplama zamanı ---

    @Test
    fun `yeniden hesaplama en yakin degisime gore planlanir`() {
        val policy = Policy(
            appLimits = mapOf(INSTA to WeekLimit.everyDay(30), TIKTOK to WeekLimit.everyDay(1)),
            windows = listOf(NIGHT),
        )
        val usage = listOf(used(INSTA, morning, 20))
        assertEquals(minutes(10), evaluate(policy, usage, foreground = setOf(INSTA)).recheckInMillis)
        assertEquals(minutes(30), evaluate(policy, usage, now = at(MON, "22:30")).recheckInMillis)
        assertEquals(minutes(12 * 60), evaluate(Policy()).recheckInMillis)
    }
}
