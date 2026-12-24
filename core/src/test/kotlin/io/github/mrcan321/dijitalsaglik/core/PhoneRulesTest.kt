package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Uygulama saatleri, tatil, deneme onayı, kendiliğinden dolan gruplar ve telefon ayarları. */
class PhoneRulesTest {
    private val noon = at(MON, "12:00")
    private fun evaluate(
        policy: Policy,
        now: Instant = noon,
        usage: List<UsageInterval> = emptyList(),
        apps: List<AppEntry> = APPS,
        grants: List<Grant> = emptyList(),
        front: Set<String> = emptySet(),
    ) = RuleEngine.evaluate(now, IST, policy, apps, usage, grants, foreground = front)

    private fun grant(type: TargetType, id: String, source: GrantSource = GrantSource.MANAGER, minutes: Int = 30) =
        Grant("g", TimeTarget(type, id), minutes, noon.toEpochMilli(), source)

    // --- Uygulamaya özel saat ---

    private val evening = Policy(appHours = mapOf(INSTA to listOf(Hours(17 * 60, 19 * 60))))

    @Test
    fun `uygulama yalnizca kendi saatlerinde acilir`() {
        assertEquals(setOf(INSTA), evaluate(evening).blockedPackages)
        assertEquals(emptySet(), evaluate(evening, at(MON, "17:00")).blockedPackages)
        assertEquals(setOf(INSTA), evaluate(evening, at(MON, "19:00")).blockedPackages)
    }

    @Test
    fun `ne zaman acilacagi soylenir`() {
        assertEquals(listOf<BlockReason>(BlockReason.OutsideHours(at(MON, "17:00"))), evaluate(evening).decisions[INSTA]!!.reasons)
        assertEquals(listOf<BlockReason>(BlockReason.OutsideHours(at(TUE, "17:00"))), evaluate(evening, at(MON, "20:00")).decisions[INSTA]!!.reasons)
        val never = Policy(appHours = mapOf(INSTA to listOf(Hours(17 * 60, 19 * 60, emptySet()))))
        assertEquals(listOf<BlockReason>(BlockReason.OutsideHours(null)), evaluate(never).decisions[INSTA]!!.reasons)
    }

    @Test
    fun `birden cok aralikta herhangi biri yeter`() {
        val policy = Policy(appHours = mapOf(INSTA to listOf(Hours(17 * 60, 19 * 60, (1..5).toSet()), Hours(10 * 60, 13 * 60, setOf(6, 7)))))
        assertFalse(INSTA in evaluate(policy, at(SAT, "12:00")).blockedPackages)
        assertTrue(INSTA in evaluate(policy, at(SAT, "18:00")).blockedPackages)
        assertTrue(INSTA in evaluate(policy).blockedPackages)
    }

    @Test
    fun `saat disinda yalnizca o uygulamaya verilen sure acar`() {
        fun blocked(grant: Grant, now: Instant = noon) = INSTA in evaluate(evening, now, grants = listOf(grant)).blockedPackages
        assertFalse(blocked(grant(TargetType.APP, INSTA)))
        assertTrue(blocked(grant(TargetType.APP, INSTA), noon.plusSeconds(31 * 60)))
        assertTrue(blocked(grant(TargetType.DEVICE, "")))
        assertTrue(blocked(grant(TargetType.APP, INSTA, GrantSource.AUTO)))
        assertTrue(blocked(grant(TargetType.APP, INSTA, GrantSource.EARNED)))
    }

    @Test
    fun `saati gelmemis uygulama icin cevapsiz istek 5 dakikayi harcamaz`() {
        val request = SupervisionRequest(
            "i", RequestKind.EXTRA_TIME, createdAtMillis = at(MON, "11:00").toEpochMilli(), target = TimeTarget(TargetType.APP, INSTA), requestedMinutes = 10,
        )
        assertNull(autoGrantCandidate(noon, evaluate(evening), listOf(request), null))
    }

    @Test
    fun `saatinin sonuna gelen uygulama uyarilir`() {
        val now = at(MON, "18:56")
        val result = evaluate(evening, now, front = setOf(INSTA))
        assertEquals(minutes(4), result.recheckInMillis)
        assertEquals(
            listOf<TimeWarning>(TimeWarning.HoursEnding(INSTA, at(MON, "19:00"), isLast = false)),
            dueWarnings(now, IST, result, setOf(INSTA), emptyMap()).warnings,
        )
    }

    @Test
    fun `arama uygulamasina saat konsa da kapanmaz`() {
        assertEquals(emptySet(), evaluate(Policy(appHours = mapOf(SMS to listOf(Hours(1, 2))))).blockedPackages)
    }

    // --- Tatil ---

    private val strict = Policy(totalLimit = WeekLimit.everyDay(60), windows = listOf(NIGHT), holiday = Holiday(TUE, FRI))
    private fun hour(date: String) = listOf(used(INSTA, at(date, "10:00"), 60))

    @Test
    fun `tatil gunlerinde sinirlar islemez, sonra geri gelir`() {
        assertTrue(INSTA in evaluate(strict, usage = hour(MON)).blockedPackages)
        assertFalse(INSTA in evaluate(strict, at(TUE, "12:00"), hour(TUE)).blockedPackages)
        assertFalse(INSTA in evaluate(strict, at(FRI, "12:00"), hour(FRI)).blockedPackages)
        assertTrue(INSTA in evaluate(strict, at(SAT, "12:00"), hour(SAT)).blockedPackages)
    }

    @Test
    fun `saat kilidi basladigi gune gore islemez`() {
        // Pazartesi gecesi başlayan kilit salı 00.00'dan sonra da sürer, cumanınki hiç başlamaz.
        assertTrue(INSTA in evaluate(strict, at(MON, "23:30")).blockedPackages)
        assertTrue(INSTA in evaluate(strict, at(TUE, "01:00")).blockedPackages)
        assertFalse(INSTA in evaluate(strict, at(FRI, "23:30")).blockedPackages)
        assertFalse(INSTA in evaluate(strict, at(SAT, "01:00")).blockedPackages)
        assertTrue(INSTA in evaluate(strict, at(SAT, "23:30")).blockedPackages)
    }

    @Test
    fun `tatil gecesi icin kilit uyarisi verilmez`() {
        fun warnings(date: String) =
            dueWarnings(at(date, "22:57"), IST, evaluate(strict, at(date, "22:57"), front = setOf(INSTA)), setOf(INSTA), emptyMap()).warnings
        assertEquals(1, warnings(MON).size)
        assertEquals(emptyList(), warnings(FRI))
    }

    @Test
    fun `gevsek tatilde sureler uzar ama saat kilidi kalir`() {
        val policy = strict.copy(holiday = Holiday(MON, MON, limitsOff = false, extraMinutes = 30))
        val result = evaluate(policy, usage = hour(MON))
        assertEquals(minutes(90), result.totalLimitMillis)
        assertFalse(INSTA in result.blockedPackages)
        assertTrue(INSTA in evaluate(policy, at(MON, "23:30")).blockedPackages)
    }

    @Test
    fun `tatilde anlik kilit ve kapali uygulama gecerlidir`() {
        val policy = Policy(holiday = Holiday(MON, MON), blockedApps = setOf(TIKTOK))
        assertEquals(setOf(TIKTOK), evaluate(policy).blockedPackages)
        val lock = InstantLock("k", noon.toEpochMilli(), noon.toEpochMilli())
        assertTrue(INSTA in RuleEngine.evaluate(noon, IST, policy, APPS, emptyList(), control = RemoteControl(lock = lock)).blockedPackages)
    }

    @Test
    fun `tatilin sonu basindan once olamaz`() {
        assertFailsWith<IllegalArgumentException> { Holiday(TUE, MON) }
    }

    // --- Deneme onayı ---

    private val new = AppEntry(GAME, preinstalled = false)
    private val trial = Policy(trialApps = mapOf(GAME to at(FRI, "12:00").toEpochMilli()))

    @Test
    fun `denenen uygulama sure bitince yeniden kilitlenir`() {
        assertEquals(emptySet(), evaluate(trial, apps = listOf(new)).blockedPackages)
        assertEquals(setOf(GAME), evaluate(trial, at(FRI, "12:00"), apps = listOf(new)).blockedPackages)
        assertEquals(emptySet(), evaluate(trial.copy(approvedApps = setOf(GAME)), at(FRI, "12:00"), apps = listOf(new)).blockedPackages)
    }

    @Test
    fun `deneme bitince yonetici bir kez daha sorulur`() {
        val first = SupervisionRequest("1", RequestKind.APP_APPROVAL, RequestStatus.APPROVED, noon.toEpochMilli(), packageName = GAME)
        val end = at(FRI, "12:00").toEpochMilli()
        assertFalse(trial.needsApprovalRequest(new, listOf(first), end - 1))
        assertTrue(trial.needsApprovalRequest(new, listOf(first), end))
        assertFalse(trial.needsApprovalRequest(new, listOf(first, first.copy(id = "2", createdAtMillis = end)), end + 1))
    }

    @Test
    fun `reddedilen uygulama yeniden sorulmaz`() {
        val denied = SupervisionRequest("1", RequestKind.APP_APPROVAL, RequestStatus.DENIED, noon.toEpochMilli(), packageName = GAME)
        assertTrue(Policy().needsApprovalRequest(new, emptyList(), noon.toEpochMilli()))
        assertFalse(Policy().needsApprovalRequest(new, listOf(denied), noon.toEpochMilli() + 1))
    }

    @Test
    fun `onay ve deneme birbirinin yerine gecer`() {
        val end = at(FRI, "12:00").toEpochMilli()
        val tried = Policy().approve(GAME).tryUntil(GAME, end)
        assertEquals(emptySet<String>() to mapOf(GAME to end), tried.approvedApps to tried.trialApps)
        val approved = tried.approve(GAME)
        assertEquals(setOf(GAME) to emptyMap<String, Long>(), approved.approvedApps to approved.trialApps)
        assertEquals(Policy(), tried.disapprove(GAME))
        assertEquals(Policy(), approved.disapprove(GAME))
    }

    // --- Kendiliğinden dolan gruplar ---

    private val games = AppGroup("oyun", "Oyunlar", limit = WeekLimit.everyDay(30), auto = AppCategory.GAME)
    private val game = AppEntry(GAME, category = AppCategory.GAME)

    @Test
    fun `yeni oyun oyun grubunun suresine girer`() {
        val policy = Policy(groups = listOf(games))
        val usage = listOf(used(GAME, at(MON, "10:00"), 30))
        assertEquals(setOf(GAME), evaluate(policy, usage = usage, apps = APPS + game).blockedPackages)
        assertEquals(emptySet(), evaluate(policy, usage = usage, apps = APPS + game.copy(category = null)).blockedPackages)
    }

    @Test
    fun `yoneticinin cikardigi uygulama gruba girmez`() {
        val policy = Policy(groups = listOf(games.copy(excluded = setOf(GAME))))
        assertEquals(emptySet(), policy.withAutoGroups(APPS + game).group("oyun")!!.packages)
    }

    @Test
    fun `gun icinde kaldirilan oyunun suresi grupta kalir`() {
        val policy = Policy(groups = listOf(games))
        val usage = listOf(used(GAME, at(MON, "10:00"), 30))
        val other = AppEntry("com.ornek.oyun2", category = AppCategory.GAME)
        assertEquals(setOf(other.packageName), evaluate(policy, usage = usage, apps = listOf(game.copy(installed = false), other)).blockedPackages)
    }

    @Test
    fun `arama ve harita turune bakilmadan disarida kalir`() {
        val policy = Policy(groups = listOf(games)).withAutoGroups(APPS.map { it.copy(category = AppCategory.GAME) })
        assertEquals(setOf(INSTA, TIKTOK, WHATSAPP), policy.group("oyun")!!.packages)
    }

    // --- Telefon ayarları ---

    @Test
    fun `kapatilan uygulama istenirse gizlenir`() {
        val policy = Policy(blockedApps = setOf(INSTA, SMS), appLimits = mapOf(TIKTOK to WeekLimit.everyDay(0)))
        assertEquals(emptySet(), evaluate(policy).hiddenPackages)
        assertEquals(setOf(INSTA), evaluate(policy.copy(hideBlocked = true)).hiddenPackages)
    }

    @Test
    fun `kamera surekli veya saat kilidinde kapanir`() {
        assertTrue(evaluate(Policy(cameraOff = true)).cameraOff)
        val exam = TimeWindow("sinav", "Sınav", EVERY_DAY, 11 * 60, 13 * 60, wholePhone = false, cameraOff = true)
        val result = evaluate(Policy(windows = listOf(exam)))
        assertTrue(result.cameraOff)
        assertEquals(emptySet(), result.blockedPackages)
        assertFalse(evaluate(Policy(windows = listOf(exam)), at(MON, "14:00")).cameraOff)
    }

    @Test
    fun `bildirimler yalnizca istenen kilitte susar`() {
        assertTrue(evaluate(Policy(windows = listOf(NIGHT.copy(quiet = true))), at(MON, "23:30")).quiet)
        assertFalse(evaluate(Policy(windows = listOf(NIGHT)), at(MON, "23:30")).quiet)
    }

    @Test
    fun `ekran secilen saatlerde renksizlesir`() {
        val policy = Policy(grayHours = Hours(21 * 60, 23 * 60))
        assertFalse(evaluate(policy, at(MON, "20:59")).grayscale)
        assertTrue(evaluate(policy, at(MON, "21:00")).grayscale)
        assertTrue(evaluate(policy, at(MON, "20:59")).recheckInMillis <= minutes(1))
        assertFalse(evaluate(policy.copy(holiday = Holiday(MON, MON)), at(MON, "21:00")).grayscale)
    }

    @Test
    fun `sessizlik izni yalnizca gereken kurallarda aranir`() {
        assertFalse(Policy(windows = listOf(NIGHT, NIGHT.copy(id = "kapali", enabled = false, quiet = true))).usesModes)
        assertTrue(Policy(windows = listOf(NIGHT.copy(quiet = true))).usesModes)
        assertTrue(Policy(grayHours = Hours(1, 2)).usesModes)
    }

    @Test
    fun `telefonun butununu ilgilendiren kurallar ozetlenir`() {
        assertEquals(emptyList(), Policy(appHours = evening.appHours).describePhoneRules())
        assertEquals(
            listOf(
                "Zorunlu mola" to "45 dk kullanınca 5 dk",
                "Renksiz ekran" to "her gün 21.00-23.00",
                "Kapalı olanlar" to "kamera, ayarlar ve uygulama silme",
            ),
            Policy(breaks = BreakRule(), grayHours = Hours(21 * 60, 23 * 60), cameraOff = true, settingsLocked = true).describePhoneRules(),
        )
    }

    @Test
    fun `gruptan cikarilan uygulama degisiklik olarak gorunur`() {
        val before = Policy(groups = listOf(games))
        val after = Policy(groups = listOf(games.copy(excluded = setOf(GAME))))
        assertEquals(listOf("Grup Oyunlar: Oyun çıkar"), describePolicyChanges(before, after) { "Oyun" })
        assertEquals(listOf("Grup Oyunlar: Oyun eklenir"), describePolicyChanges(after, before) { "Oyun" })
    }

    // --- Şablonlar ---

    @Test
    fun `sablon yoneticinin kendi kurallarina dokunmaz`() {
        val own = Policy(groups = listOf(SOCIAL), windows = listOf(NIGHT), approvedApps = setOf(GAME), alwaysOpen = setOf(WHATSAPP))
        Template.entries.forEach { template ->
            val result = own.with(template)
            assertTrue(SOCIAL in result.groups && NIGHT in result.windows, template.name)
            assertEquals(own.approvedApps to own.alwaysOpen, result.approvedApps to result.alwaysOpen)
        }
    }

    @Test
    fun `baska sablona gecince oncekinin kilitleri ve sinirlari kalmaz`() {
        val result = Policy().with(Template.EXAM).with(Template.TEEN)
        assertEquals(listOf("Gece"), result.windows.map { it.name })
        assertEquals(WeekLimit.NONE, result.groups.single { it.auto == AppCategory.VIDEO }.limit)
        assertEquals(result.groups.size, result.groups.map { it.auto }.toSet().size)
        assertEquals(result, result.with(Template.TEEN))
    }

    @Test
    fun `kendiliginden dolan grup varsa ikincisi acilmaz`() {
        val result = Policy(groups = listOf(games)).with(Template.EXAM)
        assertEquals(WeekLimit.everyDay(0), result.group("oyun")!!.limit)
        assertEquals(1, result.groups.count { it.auto == AppCategory.GAME })
    }

    @Test
    fun `yeni kurallar kaydedilip okunur`() {
        val policy = Policy().with(Template.CHILD).copy(
            appHours = evening.appHours, holiday = Holiday(MON, TUE), trialApps = trial.trialApps, grayHours = Hours(1, 2), hideBlocked = true,
        )
        assertEquals(policy, Policy.fromJson(policy.toJson()))
    }

    @Test
    fun `degisiklikler okunur cumlelerle anlatilir`() {
        val changes = describePolicyChanges(
            Policy(),
            Policy(
                breaks = BreakRule(), appHours = evening.appHours, holiday = Holiday("2027-01-25", "2027-02-05"), hideBlocked = true,
                installsBlocked = true, cameraOff = true, grayHours = Hours(21 * 60, 23 * 60), windows = listOf(NIGHT.copy(quiet = true)),
            ),
        ) { "Instagram" }
        assertEquals(
            listOf(
                "Zorunlu mola: yok → 45 dk kullanınca 5 dk",
                "Tatil: yok → 25 Ocak - 5 Şubat, süre ve saat kuralları durur",
                "Instagram saatleri: her zaman → her gün 17.00-19.00",
                "Yeni saat kilidi: Gece, her gün 23.00-07.00, tüm telefon, bildirimler susar",
                "Kapatılanların simgesi: görünür → gizli",
                "Uygulama yükleme: serbest → kapalı",
                "Kamera: açık → kapalı",
                "Renksiz ekran: yok → her gün 21.00-23.00",
            ),
            changes,
        )
    }

    // --- Ayarların kilitlenmesi ---

    private val phone = APPS + AppEntry("com.android.settings", AppKind.CORE, settings = true)

    @Test
    fun `ayarlar yalnizca yonetici kilitlerse kapanir`() {
        assertEquals(emptySet(), evaluate(Policy(totalLimit = WeekLimit.everyDay(0), alwaysOpen = setOf(INSTA, TIKTOK, WHATSAPP)), apps = phone).blockedPackages)
        val locked = evaluate(Policy(settingsLocked = true), apps = phone)
        assertEquals(setOf("com.android.settings"), locked.blockedPackages)
        assertEquals(listOf<BlockReason>(BlockReason.SettingsLocked), locked.decisions["com.android.settings"]!!.reasons)
    }

    @Test
    fun `ek sure ayarlarin kilidini acmaz`() {
        val policy = Policy(settingsLocked = true)
        assertEquals(setOf("com.android.settings"), evaluate(policy, apps = phone, grants = listOf(grant(TargetType.DEVICE, ""))).blockedPackages)
    }

    @Test
    fun `kullanim erisimi kapaliysa ayarlar acik kalir`() {
        val lost = RuleEngine.evaluate(noon, IST, Policy(settingsLocked = true), phone, emptyList(), emptyList(), usageAccessOk = false)
        assertFalse("com.android.settings" in lost.blockedPackages)
        assertTrue(INSTA in lost.blockedPackages)
    }

    @Test
    fun `Play surumunde yalnizca uygulanabilen kurallar kalir`() {
        val school = Place("okul", "Okul", Area.circle(GeoPoint(39.9, 32.8), 200))
        val shared = Policy(
            settingsLocked = true, messaging = true, blockedApps = setOf(INSTA), windows = listOf(NIGHT), sosButton = true, places = listOf(school),
        )
        val full = shared.copy(
            cameraOff = true, installsBlocked = true, uninstallsBlocked = true, hideBlocked = true, sosNumber = "+905550000000",
            web = WebPolicy(adultFilter = true), windows = listOf(NIGHT.copy(cameraOff = true)),
            earn = EarnPolicy(rules = listOf(EarnRule("a", EarnKind.STEPS, "Yürüyüş", 10))),
            // Alanı olmayan yer yalnızca Wi-Fi'dan tanınıyordu.
            places = listOf(school.copy(cameraOff = true, wifiNames = setOf("Okul-WiFi")), Place("kurs", "Kurs", wifiNames = setOf("Kurs"))),
        )
        assertEquals(shared, full.forPlay())
    }
}
