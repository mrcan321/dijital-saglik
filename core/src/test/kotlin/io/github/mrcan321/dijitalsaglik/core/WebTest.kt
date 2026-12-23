package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebTest {
    private val noon = at(MON, "12:00")
    private val firefox = AppEntry("org.mozilla.firefox", otherBrowser = true)
    private val insta = "com.instagram.android"

    private fun evaluate(policy: Policy, control: RemoteControl = RemoteControl(), grants: List<Grant> = emptyList()) =
        RuleEngine.evaluate(noon, IST, policy, APPS + firefox, emptyList(), grants, control = control)

    @Test
    fun `yazilan adres sadelesir`() {
        mapOf(
            "https://www.Instagram.com/" to "instagram.com",
            "youtube.com/shorts/" to "youtube.com/shorts",
            " m.facebook.com " to "m.facebook.com",
            "http://ornek.com:8080/a?b=c#d" to "ornek.com/a",
            "çiçek.com" to "xn--iek-1lab.com",
        ).forEach { (typed, expected) -> assertEquals(expected, normalizeSite(typed), typed) }
        listOf("", "instagram", "iki kelime.com", "http://", "ornek.com/a b", "*", ".com").forEach { assertNull(normalizeSite(it), it) }
    }

    @Test
    fun `engel listesi yalnizca yazilanlari kapatir`() {
        val rules = WebPolicy(siteMode = SiteMode.BLOCK_LISTED, blockedSites = setOf("b.com", "a.com"), allowedSites = setOf("c.com")).browserRules(emptySet())
        assertEquals(listOf("a.com", "b.com"), rules.blocked)
        assertEquals(emptyList(), rules.allowed)
    }

    @Test
    fun `izin listesi geri kalan her seyi kapatir`() {
        val rules = WebPolicy(siteMode = SiteMode.ONLY_LISTED, blockedSites = setOf("a.com"), allowedSites = setOf("eba.gov.tr")).browserRules(emptySet())
        assertEquals(listOf("*"), rules.blocked)
        assertEquals(listOf("eba.gov.tr"), rules.allowed)
    }

    @Test
    fun `liste kapaliyken yazili siteler uygulanmaz`() {
        assertTrue(WebPolicy(blockedSites = setOf("a.com"), allowedSites = setOf("b.com")).browserRules(emptySet()).isEmpty)
    }

    @Test
    fun `uygulamasi kapaninca sitesi de yalnizca istenirse kapanir`() {
        val limit = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(30)))
        val used = listOf(UsageInterval(INSTA, at(MON, "10:00").toEpochMilli(), at(MON, "10:30").toEpochMilli()))
        fun sites(policy: Policy, usage: List<UsageInterval> = used, apps: List<AppEntry> = APPS) =
            RuleEngine.evaluate(noon, IST, policy, apps, usage).sitesClosedFor

        assertEquals(emptySet(), sites(limit))
        val both = limit.copy(web = WebPolicy(closeSiteOf = setOf(INSTA)))
        assertEquals(setOf(INSTA), sites(both))
        assertEquals(emptySet(), sites(both, usage = emptyList()))
        // Süresi dolan uygulamayı kaldırmak sitesini açmaz.
        assertEquals(setOf(INSTA), sites(both, apps = APPS.filter { it.packageName != INSTA }))
        assertEquals(listOf("instagram.com"), WebPolicy().browserRules(setOf(insta)).blocked)
    }

    @Test
    fun `kapanan uygulamanin sitesi izin listesinden de cikar`() {
        val web = WebPolicy(siteMode = SiteMode.ONLY_LISTED, allowedSites = setOf("instagram.com", "help.instagram.com/x", "eba.gov.tr"), closeSiteOf = setOf(insta))
        assertEquals(listOf("eba.gov.tr"), web.browserRules(setOf(insta)).allowed)
        assertEquals(3, web.browserRules(emptySet()).allowed.size)
    }

    @Test
    fun `istenen site listeye gore acilir`() {
        val only = WebPolicy(siteMode = SiteMode.ONLY_LISTED, allowedSites = setOf("eba.gov.tr", "youtube.com/kids"))
        assertEquals(only.allowedSites + "wikipedia.org", only.withSiteOpen("wikipedia.org").allowedSites)
        assertEquals(only, only.withSiteOpen("ders.eba.gov.tr/x"))
        assertEquals(only.allowedSites + "youtube.com", only.withSiteOpen("youtube.com").allowedSites)
        val block = WebPolicy(siteMode = SiteMode.BLOCK_LISTED, blockedSites = setOf("youtube.com/shorts", "x.com"))
        assertEquals(setOf("x.com"), block.withSiteOpen("youtube.com").blockedSites)
        assertEquals(setOf("youtube.com/shorts"), block.withSiteOpen("m.x.com").blockedSites)
        assertEquals(block, block.withSiteOpen("ornek.com"))
    }

    @Test
    fun `yetiskin filtresi acikken Chrome kendi DNS'ini kullanamaz`() {
        assertTrue(WebPolicy(adultFilter = true).browserRules(emptySet()).systemDnsOnly)
        assertFalse(WebPolicy(safeSearch = true).browserRules(emptySet()).systemDnsOnly)
    }

    @Test
    fun `site listesi acikken diger tarayicilar kapanir, yonetici acabilir`() {
        assertEquals(emptySet(), evaluate(Policy()).blockedPackages)
        val list = WebPolicy(siteMode = SiteMode.BLOCK_LISTED)
        assertEquals(setOf(firefox.packageName), evaluate(Policy(web = list)).blockedPackages)
        assertEquals(emptySet(), evaluate(Policy(web = list.copy(openBrowsers = setOf(firefox.packageName)))).blockedPackages)
    }

    @Test
    fun `ek sure diger tarayiciyi acmaz`() {
        val grant = Grant("g", TimeTarget(TargetType.APP, firefox.packageName), 60, noon.toEpochMilli(), GrantSource.MANAGER)
        assertEquals(setOf(firefox.packageName), evaluate(Policy(web = WebPolicy(siteMode = SiteMode.ONLY_LISTED)), grants = listOf(grant)).blockedPackages)
    }

    @Test
    fun `internet durunca arama, SMS ve secilenler bagli kalir`() {
        val web = WebPolicy(keepOnline = setOf(MAPS))
        val offline = APPS.filter(web::losesInternet).map { it.packageName }.toSet()
        assertTrue(INSTA in offline && BANK in offline)
        assertTrue(offline.none { it in setOf(MAPS, SMS, LAUNCHER) })
    }

    @Test
    fun `sureli internet kesintisi zamaninda biter ve uygulamalari kapatmaz`() {
        val until = noon.plusSeconds(600).toEpochMilli()
        val cut = evaluate(Policy(), RemoteControl(internetCut = InternetCut("i", noon.toEpochMilli(), until)))
        assertEquals("i", cut.internetCut?.id)
        assertEquals(emptySet(), cut.blockedPackages)
        assertEquals(600_000, cut.recheckInMillis)
        assertNull(evaluate(Policy(), RemoteControl(internetCut = InternetCut("i", 0, noon.toEpochMilli()))).internetCut)
    }

    @Test
    fun `eski surumun kurallari okunur ve degisiklikler anlatilir`() {
        assertEquals(WebPolicy(), Policy.fromJson("{}").web)
        val new = Policy(web = WebPolicy(adultFilter = true, siteMode = SiteMode.BLOCK_LISTED, blockedSites = setOf("a.com"), vpnBlocked = true))
        assertEquals(new, Policy.fromJson(new.toJson()))
        assertEquals(
            listOf("Yetişkin site filtresi: kapalı → açık", "Site listesi: yok → seçilen siteler kapalı", "Engellenen siteler: a.com eklenir", "VPN: serbest → kapalı"),
            describePolicyChanges(Policy(), new) { it },
        )
    }

    @Test
    fun `bilinen siteler Chrome'un anlayacagi bicimde yazili`() {
        listOf(INSTA, "com.google.android.youtube", "com.google.android.gm").flatMap(KnownSites::of).forEach { assertEquals(it, normalizeSite(it)) }
        assertEquals(listOf("mail.google.com"), KnownSites.of("com.google.android.gm"))
        assertEquals(emptyList(), KnownSites.of("com.ornek"))
    }

    @Test
    fun `internet kurallari kisiye anlatilir`() {
        fun WebPolicy.lines() = describe { "Instagram" }
        assertEquals(emptyList(), WebPolicy().lines())
        assertEquals(
            listOf(
                "Yetişkin siteleri kapalı.",
                "Google'da güvenli arama ve YouTube sitesinde kısıtlı mod açık.",
                "Kapalı siteler: a.com, b.com",
                "Site listesi Chrome'da geçerli, diğer tarayıcılar kapalı olabilir.",
                "Kapanınca Chrome'da sitesi de kapananlar: Instagram",
                "VPN kullanılamaz.",
            ),
            WebPolicy(true, true, SiteMode.BLOCK_LISTED, setOf("b.com", "a.com"), closeSiteOf = setOf(INSTA), vpnBlocked = true).lines(),
        )
        assertEquals("Yalnızca şu siteler açık: yok", WebPolicy(siteMode = SiteMode.ONLY_LISTED).lines().first())
    }
}
