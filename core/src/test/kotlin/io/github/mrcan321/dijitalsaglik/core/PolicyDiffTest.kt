package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.KSerializer

/**
 * Denetlenen kişi değişiklikleri [describePolicyChanges] cümlelerinden öğrenir. Sessizce değişen kural kalmasın diye
 * her alan tek tek denenir; yeni alan eklenince testler onu da ister.
 */
class PolicyDiffTest {
    private val games = AppGroup("oyun", "Oyunlar", setOf(GAME), WeekLimit.everyDay(30))
    private val school = Place("okul", "Okul", Area.circle(GeoPoint(41.0, 29.0), 100), setOf("OKUL"))
    private val words = EarnRule("k", EarnKind.WORDS, "Kelime", 10, items = listOf(QuizItem("cat", "kedi")))
    private val steps = EarnRule("a", EarnKind.STEPS, "Yürüyüş", 10)
    private val tidy = EarnRule("o", EarnKind.TASK, "Oda", 10)
    private val base = Policy(
        groups = listOf(SOCIAL, games),
        windows = listOf(NIGHT),
        places = listOf(school),
        earn = EarnPolicy(rules = listOf(words, steps, tidy)),
    )

    /** [changes] her alan için o alanı değişmiş bir hâl verir. */
    private fun <T> assertEveryFieldSpoken(serializer: KSerializer<T>, changes: Map<String, T>, ignored: Set<String> = emptySet(), into: (T) -> Policy) {
        val fields = (0 until serializer.descriptor.elementsCount).map(serializer.descriptor::getElementName).toSet()
        assertEquals(fields - ignored, changes.keys, "Denenmeyen veya kalkmış alan var")
        val silent = changes.filterValues { describePolicyChanges(base, into(it)) { pkg -> pkg }.isEmpty() }.keys
        assertEquals(emptySet(), silent, "Değişince kimseye söylenmeyen alanlar")
    }

    @Test
    fun `her kural degisikligi soylenir`() = assertEveryFieldSpoken(
        Policy.serializer(),
        mapOf(
            "resetMinute" to base.copy(resetMinute = 240),
            "totalLimit" to base.copy(totalLimit = WeekLimit.everyDay(60)),
            "appLimits" to base.copy(appLimits = mapOf(INSTA to WeekLimit.everyDay(5))),
            "openingLimits" to base.copy(openingLimits = mapOf(INSTA to WeekLimit.everyDay(5))),
            "groups" to base.copy(groups = listOf(SOCIAL)),
            "windows" to base.copy(windows = emptyList()),
            "alwaysOpen" to base.copy(alwaysOpen = setOf(INSTA)),
            "notAlwaysOpen" to base.copy(notAlwaysOpen = setOf(MAPS)),
            "approvedApps" to base.copy(approvedApps = setOf(GAME)),
            "blockedApps" to base.copy(blockedApps = setOf(GAME)),
            "noAnswerWaitMinutes" to base.copy(noAnswerWaitMinutes = 30),
            "lockOpen" to base.copy(lockOpen = setOf(MAPS)),
            "lockNotOpen" to base.copy(lockNotOpen = setOf(SMS)),
            "warnMinutes" to base.copy(warnMinutes = listOf(10)),
            "locationOn" to base.copy(locationOn = true),
            "places" to base.copy(places = emptyList()),
            "sosButton" to base.copy(sosButton = true),
            "sosNumber" to base.copy(sosNumber = "112"),
            "phoneAlerts" to base.copy(phoneAlerts = false),
            "web" to base.copy(web = WebPolicy(adultFilter = true)),
            "earn" to base.copy(earn = EarnPolicy()),
            "breaks" to base.copy(breaks = BreakRule()),
            "appHours" to base.copy(appHours = mapOf(INSTA to listOf(Hours(0, 60)))),
            "trialApps" to base.copy(trialApps = mapOf(GAME to 1L)),
            "hideBlocked" to base.copy(hideBlocked = true),
            "installsBlocked" to base.copy(installsBlocked = true),
            "uninstallsBlocked" to base.copy(uninstallsBlocked = true),
            "settingsLocked" to base.copy(settingsLocked = true),
            "messaging" to base.copy(messaging = true),
            "cameraOff" to base.copy(cameraOff = true),
            "grayHours" to base.copy(grayHours = Hours(0, 60)),
            "holiday" to base.copy(holiday = Holiday("2027-01-25", "2027-01-26")),
        ),
    ) { it }

    @Test
    fun `her internet kurali degisikligi soylenir`() = assertEveryFieldSpoken(
        WebPolicy.serializer(),
        mapOf(
            "adultFilter" to WebPolicy(adultFilter = true),
            "safeSearch" to WebPolicy(safeSearch = true),
            "siteMode" to WebPolicy(siteMode = SiteMode.ONLY_LISTED),
            "blockedSites" to WebPolicy(blockedSites = setOf("a.com")),
            "allowedSites" to WebPolicy(allowedSites = setOf("a.com")),
            "openBrowsers" to WebPolicy(openBrowsers = setOf("org.mozilla.firefox")),
            "closeSiteOf" to WebPolicy(closeSiteOf = setOf(INSTA)),
            "vpnBlocked" to WebPolicy(vpnBlocked = true),
            "keepOnline" to WebPolicy(keepOnline = setOf(MAPS)),
        ),
    ) { base.copy(web = it) }

    @Test
    fun `her grup degisikligi soylenir`() = assertEveryFieldSpoken(
        AppGroup.serializer(),
        mapOf(
            "name" to games.copy(name = "Oyun"),
            "packages" to games.copy(packages = setOf(GAME, INSTA)),
            "limit" to games.copy(limit = WeekLimit.everyDay(45)),
            "auto" to games.copy(auto = AppCategory.GAME),
            "excluded" to games.copy(excluded = setOf(GAME)),
        ),
        ignored = setOf("id"),
    ) { base.copy(groups = listOf(SOCIAL, it)) }

    @Test
    fun `her saat kilidi degisikligi soylenir`() = assertEveryFieldSpoken(
        TimeWindow.serializer(),
        mapOf(
            "name" to NIGHT.copy(name = "Uyku"),
            "days" to NIGHT.copy(days = setOf(1)),
            "startMinute" to NIGHT.copy(startMinute = 60),
            "endMinute" to NIGHT.copy(endMinute = 60),
            "wholePhone" to NIGHT.copy(wholePhone = false),
            // Tüm telefon kilitlenirken grup seçimi bir şey değiştirmez.
            "groupIds" to NIGHT.copy(wholePhone = false, groupIds = setOf("oyun")),
            "enabled" to NIGHT.copy(enabled = false),
            "quiet" to NIGHT.copy(quiet = true),
            "cameraOff" to NIGHT.copy(cameraOff = true),
        ),
        ignored = setOf("id"),
    ) { base.copy(windows = listOf(it)) }

    @Test
    fun `her yer degisikligi soylenir`() = assertEveryFieldSpoken(
        Place.serializer(),
        mapOf(
            "name" to school.copy(name = "Lise"),
            "area" to school.copy(area = Area.circle(GeoPoint(41.0, 29.0), 200)),
            "wifiNames" to school.copy(wifiNames = emptySet()),
            "notify" to school.copy(notify = false),
            "closedApps" to school.copy(closedApps = setOf(INSTA)),
            "closedGroups" to school.copy(closedGroups = setOf("oyun")),
            "lockPhone" to school.copy(lockPhone = true),
            "cameraOff" to school.copy(cameraOff = true),
            "extraMinutes" to school.copy(extraMinutes = 30),
            "limitsOff" to school.copy(limitsOff = true),
        ),
        ignored = setOf("id"),
    ) { base.copy(places = listOf(it)) }

    @Test
    fun `her kazanma kurali degisikligi soylenir`() {
        fun replaced(rule: EarnRule) = base.copy(earn = base.earn.copy(rules = base.earn.rules.map { if (it.id == rule.id) rule else it }))
        assertEveryFieldSpoken(
            EarnRule.serializer(),
            mapOf(
                "kind" to words.copy(kind = EarnKind.OWN_QUESTIONS),
                "name" to words.copy(name = "İngilizce"),
                "minutes" to words.copy(minutes = 5),
                "target" to words.copy(target = TimeTarget(TargetType.GROUP, "oyun")),
                "level" to words.copy(level = 3),
                "stepsPerReward" to steps.copy(stepsPerReward = 5000),
                "items" to words.copy(items = listOf(QuizItem("dog", "köpek"))),
                "days" to tidy.copy(days = setOf(6, 7)),
            ),
            ignored = setOf("id"),
            into = ::replaced,
        )
        assertTrue(describePolicyChanges(base, base.copy(earn = base.earn.copy(dailyCapMinutes = 5))) { it }.isNotEmpty())
    }

    @Test
    fun `var olan kaydin icindeki degisiklik de soylenir`() {
        fun lines(old: Policy, new: Policy) = describePolicyChanges(old, new) { it }

        val auto = Policy(groups = listOf(games.copy(auto = AppCategory.GAME)))
        assertEquals(
            listOf("Grup Oyunlar kendiliğinden dolar: ${AppCategory.GAME.title} → ${AppCategory.SOCIAL.title}"),
            lines(auto, Policy(groups = listOf(games.copy(auto = AppCategory.SOCIAL)))),
        )
        // Denemesi biten uygulama yeniden denemeye alınmış.
        assertEquals(
            listOf("Deneme onayı: $GAME yeni süreyle denenir"),
            lines(Policy(trialApps = mapOf(GAME to 1_000L)), Policy(trialApps = mapOf(GAME to 9_000_000L))),
        )
        val off = NIGHT.copy(enabled = false)
        assertEquals(
            listOf("Saat kilidi Gece: kapalı (her gün 23.00-07.00, tüm telefon) → kapalı (her gün 22.00-07.00, tüm telefon)"),
            lines(Policy(windows = listOf(off)), Policy(windows = listOf(off.copy(startMinute = 22 * 60)))),
        )
    }

    @Test
    fun `kazanma kurali turune gore anlatilir`() {
        fun text(rule: EarnRule) = describeEarnRule(rule, base) { "Instagram" }
        assertEquals("fotoğrafla, Cmt Paz, 10 dk, Oyunlar", text(tidy.copy(days = setOf(7, 6), target = TimeTarget(TargetType.GROUP, "oyun"))))
        assertEquals("fotoğrafla, her gün, 10 dk, silinmiş grup", text(tidy.copy(target = TimeTarget(TargetType.GROUP, "yok"))))
        assertEquals("kolay + 1 özel kelime, 10 dk, telefonun tamamı", text(words))
        assertEquals("1 özel kelime, 10 dk, telefonun tamamı", text(words.copy(level = 0)))
        assertEquals("1 soru, 10 dk, Instagram", text(words.copy(kind = EarnKind.OWN_QUESTIONS, target = TimeTarget(TargetType.APP, INSTA))))
    }

    @Test
    fun `telefonun butununu ilgilendiren kurallar ozetlenir`() {
        assertEquals(emptyList(), Policy().describePhoneRules())
        val policy = Policy(
            holiday = Holiday("2027-01-25", "2027-02-05", limitsOff = false, extraMinutes = 60),
            breaks = BreakRule(45, 5),
            grayHours = Hours(22 * 60, 23 * 60),
            cameraOff = true,
            uninstallsBlocked = true,
        )
        assertEquals(
            listOf(
                "Tatil" to "25 Ocak - 5 Şubat, süreler 1 sa uzar",
                "Zorunlu mola" to "45 dk kullanınca 5 dk",
                "Renksiz ekran" to "her gün 22.00-23.00",
                "Kapalı olanlar" to "kamera, uygulama silme",
            ),
            policy.describePhoneRules(),
        )
    }
}
