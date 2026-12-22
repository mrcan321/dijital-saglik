package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlacesTest {
    private val taksim = GeoPoint(41.0370, 28.9850)

    /** Verilen noktadan metre olarak kuzeye ve doğuya kaydırır. */
    private fun GeoPoint.move(north: Int, east: Int) =
        GeoPoint(lat + north / 111_195.0, lng + east / (111_195.0 * kotlin.math.cos(Math.toRadians(lat))))

    private fun fix(point: GeoPoint, accuracy: Int = 10, at: Long = 0) = LocationFix(point, accuracy, at)

    private val school = Place("okul", "Okul", Area.circle(taksim, 100), setOf("OKUL-WIFI"))
    private val places = listOf(school)

    @Test
    fun `mesafe metre olarak dogru`() {
        assertEquals(1000.0, taksim.distanceTo(taksim.move(1000, 0)), 1.0)
        assertEquals(500.0, taksim.distanceTo(taksim.move(300, 400)), 1.0)
        // İstanbul - Ankara yaklaşık 350 km.
        assertEquals(350_000.0, taksim.distanceTo(GeoPoint(39.9334, 32.8597)), 5_000.0)
    }

    @Test
    fun `daire kenarina uzaklik iceride eksi`() {
        val area = Area.circle(taksim, 100)
        assertEquals(-100.0, area.distanceTo(taksim), 0.1)
        assertEquals(50.0, area.distanceTo(taksim.move(0, 150)), 0.5)
    }

    @Test
    fun `serbest sekilde girinti disarida sayilir`() {
        // L biçimli alan: sağ üst köşe alanın dışında.
        val area = Area.polygon(
            listOf(0 to 0, 0 to 200, 100 to 200, 100 to 100, 200 to 100, 200 to 0).map { (n, e) -> taksim.move(n, e) },
        )
        assertEquals(-50.0, area.distanceTo(taksim.move(50, 50)), 0.5)
        assertEquals(-50.0, area.distanceTo(taksim.move(150, 50)), 0.5)
        assertEquals(50.0, area.distanceTo(taksim.move(150, 150)), 0.5)
        assertEquals(30.0, area.distanceTo(taksim.move(-30, 100)), 0.5)
    }

    @Test
    fun `eksik sekil kabul edilmez`() {
        assertFailsWith<IllegalArgumentException> { Area.polygon(listOf(taksim, taksim.move(1, 1))) }
        assertFailsWith<IllegalArgumentException> { Area.circle(taksim, 0) }
    }

    @Test
    fun `iceri girince gelir, sinirdan azicik cikinca ayrilmaz`() {
        val inside = Presence().withFix(places, fix(taksim))
        assertEquals(setOf("okul"), inside.placeIds)
        val edge = inside.withFix(places, fix(taksim.move(140, 0)))
        assertEquals(setOf("okul"), edge.placeIds)
        assertEquals(emptySet(), edge.withFix(places, fix(taksim.move(200, 0))).placeIds)
        // Dışarıdan gelirken aynı nokta içeride sayılmaz.
        assertEquals(emptySet(), Presence().withFix(places, fix(taksim.move(140, 0))).placeIds)
    }

    @Test
    fun `belirsiz olcum yer degistirmez`() {
        assertEquals(emptySet(), Presence().withFix(places, fix(taksim, accuracy = 400)).placeIds)
        val inside = Presence().withFix(places, fix(taksim))
        assertEquals(setOf("okul"), inside.withFix(places, fix(taksim.move(400, 0), accuracy = 900)).placeIds)
    }

    @Test
    fun `kaba olcum yalnizca sinira yakinken yetersizdir`() {
        assertTrue(Presence().isUncertain(places, fix(taksim, accuracy = 400)))
        assertFalse(Presence().isUncertain(places, fix(taksim, accuracy = 50)))
        assertFalse(Presence().isUncertain(places, fix(taksim.move(3_000, 0), accuracy = 400)))
        assertFalse(Presence().isUncertain(listOf(school.copy(area = null)), fix(taksim, accuracy = 400)))
    }

    @Test
    fun `buyuk alanda kaba olcum yeter`() {
        val city = listOf(Place("sehir", "Şehir", Area.circle(taksim, 5_000)))
        assertEquals(setOf("sehir"), Presence().withFix(city, fix(taksim, accuracy = 1_500)).placeIds)
    }

    @Test
    fun `agi gormek yeter, birkac dakika gorunmeyince ayrilir`() {
        val minute = MILLIS_PER_MINUTE
        val seen = Presence().withScan(places, setOf("Komşu", "OKUL-WIFI"), 0)
        assertEquals(setOf("okul"), seen.placeIds)
        assertEquals(setOf("okul"), seen.withScan(places, setOf("Komşu"), 3 * minute).placeIds)
        assertEquals(emptySet(), seen.withScan(places, setOf("Komşu"), 6 * minute).placeIds)
        // Arada yeniden görülürse süre baştan başlar.
        val again = seen.withScan(places, setOf("OKUL-WIFI"), 5 * minute)
        assertEquals(setOf("okul"), again.withScan(places, emptySet(), 10 * minute).placeIds)
    }

    @Test
    fun `alan disinda olsa da ag gorunuyorsa oradadir`() {
        val seen = Presence().withScan(places, setOf("OKUL-WIFI"), 0).withFix(places, fix(taksim.move(900, 0)))
        assertEquals(setOf("okul"), seen.placeIds)
    }

    @Test
    fun `silinen yer ve kaldirilan ag unutulur`() {
        val both = Presence().withFix(places, fix(taksim)).withScan(places, setOf("OKUL-WIFI"), 0)
        assertEquals(emptySet(), both.forPlaces(emptyList()).placeIds)
        val onlyArea = both.forPlaces(listOf(school.copy(wifiNames = emptySet())))
        assertEquals(setOf("okul"), onlyArea.byArea)
        assertEquals(emptySet(), onlyArea.byWifi)
    }

    @Test
    fun `ayni yerde gecen sure tek durak olur`() {
        val route = listOf(fix(taksim, 30, 0), fix(taksim.move(20, 0), 10, 1_000), fix(taksim.move(500, 0), 10, 2_000))
            .fold(emptyList<RoutePoint>()) { all, next -> all.plusFix(next) }
        assertEquals(2, route.size)
        assertEquals(1_000, route[0].untilMillis)
        assertEquals(10, route[0].accuracyMeters)
        assertEquals(2_000, route[1].fromMillis)
    }

    @Test
    fun `rotaya belirsiz ve eski olcum girmez, uzunlugu sinirlidir`() {
        val start = emptyList<RoutePoint>().plusFix(fix(taksim, 10, 1_000))
        assertEquals(start, start.plusFix(fix(taksim.move(2_000, 0), ROUTE_WORST_ACCURACY_METERS + 1, 2_000)))
        assertEquals(start, start.plusFix(fix(taksim.move(2_000, 0), 10, 500)))
        val long = (1..ROUTE_MAX_POINTS + 5).fold(emptyList<RoutePoint>()) { all, i -> all.plusFix(fix(taksim.move(i * 200, 0), 10, i * 1_000L)) }
        assertEquals(ROUTE_MAX_POINTS, long.size)
        assertEquals((ROUTE_MAX_POINTS + 5) * 1_000L, long.last().fromMillis)
    }

    @Test
    fun `duraklar uzun kalinan yerlerdir ve bilinen yerin adini alir`() {
        val minute = MILLIS_PER_MINUTE
        val route = listOf(
            RoutePoint(taksim, 10, 0, 30 * minute),
            RoutePoint(taksim.move(900, 0), 10, 35 * minute, 36 * minute),
            RoutePoint(taksim.move(2_000, 0), 10, 45 * minute, 60 * minute),
        )
        assertEquals(listOf("Okul", null), route.stops(places).map { it.placeName })
    }

    @Test
    fun `harita izdusumu gidip gelince ayni noktayi verir`() {
        val back = Mercator.point(Mercator.x(taksim.lng), Mercator.y(taksim.lat))
        assertEquals(taksim.lat, back.lat, 1e-9)
        assertEquals(taksim.lng, back.lng, 1e-9)
        assertEquals(0.5, Mercator.y(0.0), 1e-12)
        // OSM'nin 41.0370, 28.9850 için 15. düzeydeki karosu.
        assertEquals(19022 to 12281, (Mercator.x(taksim.lng) * 32768).toInt() to (Mercator.y(taksim.lat) * 32768).toInt())
        val east = taksim.move(0, 1_000)
        assertEquals(1_000.0, (Mercator.x(east.lng) - Mercator.x(taksim.lng)) / Mercator.perMeter(taksim.lat), 2.0)
    }

    // --- Kurallar ---

    private val noon = at(MON, "12:00")
    private val base = Policy(
        totalLimit = WeekLimit.everyDay(60),
        appLimits = mapOf(TIKTOK to WeekLimit.everyDay(30)),
        groups = listOf(AppGroup("sosyal", "Sosyal medya", setOf(INSTA, TIKTOK), WeekLimit.everyDay(45))),
    )

    private fun evaluate(place: Place, policy: Policy = base, minutes: Int = 0, there: Boolean = true, grants: List<Grant> = emptyList()) =
        RuleEngine.evaluate(
            noon, IST, policy.copy(places = listOf(place)), APPS,
            if (minutes == 0) emptyList() else listOf(used(TIKTOK, noon.minusSeconds(minutes * 60L), minutes)),
            grants, placeIds = if (there) setOf(place.id) else emptySet(),
        )

    @Test
    fun `yerdeyken secilen grup ve uygulama kapanir, ayrilinca acilir`() {
        val place = Place("okul", "Okul", closedGroups = setOf("sosyal"), closedApps = setOf(WHATSAPP))
        assertEquals(setOf(INSTA, TIKTOK, WHATSAPP), evaluate(place).blockedPackages)
        assertEquals(emptySet(), evaluate(place, there = false).blockedPackages)
        assertEquals(listOf(BlockReason.AtPlace("okul", "Okul")), evaluate(place).decisions.getValue(INSTA).reasons)
    }

    @Test
    fun `yer telefonu kilitlerse anlik kilitte acik kalanlar calisir`() {
        val place = Place("okul", "Okul", lockPhone = true)
        val result = evaluate(place, base.copy(lockOpen = setOf(MAPS)))
        assertEquals(setOf(INSTA, TIKTOK, WHATSAPP, BANK), result.blockedPackages)
        assertEquals(BlockReason.AtPlace("okul", "Okul"), result.wholePhoneReason)
    }

    @Test
    fun `kamera yalnizca oradayken kapanir`() {
        val place = Place("okul", "Okul", cameraOff = true)
        assertTrue(evaluate(place).cameraOff)
        assertFalse(evaluate(place, there = false).cameraOff)
    }

    @Test
    fun `gevsek yerde butun sureler uzar`() {
        val place = Place("ev", "Büyükanne", extraMinutes = 60)
        val home = evaluate(place, minutes = 50)
        assertEquals(emptySet(), home.blockedPackages)
        assertEquals(120 * MILLIS_PER_MINUTE, home.totalLimitMillis)
        assertEquals(105 * MILLIS_PER_MINUTE, home.groupLimitMillis["sosyal"])
        assertEquals(40 * MILLIS_PER_MINUTE, home.decisions.getValue(TIKTOK).remainingMillis)
        assertEquals(setOf(INSTA, TIKTOK), evaluate(place, minutes = 50, there = false).blockedPackages)
    }

    @Test
    fun `kurallarin islemedigi yerde sure ve saat kilidi yok, onay ve anlik kilit surer`() {
        val place = Place("ev", "Büyükanne", limitsOff = true)
        val policy = base.copy(
            windows = listOf(TimeWindow("ders", "Ders", (1..7).toSet(), 9 * 60, 15 * 60)),
            openingLimits = mapOf(INSTA to WeekLimit.everyDay(0)),
            blockedApps = setOf(WHATSAPP),
        )
        val result = evaluate(place, policy, minutes = 90)
        assertEquals(setOf(WHATSAPP), result.blockedPackages)
        assertEquals(null, result.totalLimitMillis)
        assertTrue(result.activeWindows.isEmpty())
        val warnings = dueWarnings(at(MON, "08:57"), IST, policy, result.copy(activeWindows = emptyList()), setOf(INSTA), emptyMap())
        assertTrue(warnings.warnings.isEmpty())
    }

    @Test
    fun `yer kilidini yoneticinin suresi asar, kendiliginden acilan asmaz`() {
        val place = Place("okul", "Okul", closedGroups = setOf("sosyal"))
        fun grant(source: GrantSource) = listOf(Grant("g", TimeTarget(TargetType.APP, INSTA), 10, noon.toEpochMilli(), source))
        assertEquals(setOf(TIKTOK), evaluate(place, grants = grant(GrantSource.MANAGER)).blockedPackages)
        assertEquals(setOf(INSTA, TIKTOK), evaluate(place, grants = grant(GrantSource.AUTO)).blockedPackages)
        val waiting = SupervisionRequest(
            "i", RequestKind.EXTRA_TIME, createdAtMillis = noon.minusSeconds(3_600).toEpochMilli(), target = TimeTarget(TargetType.APP, INSTA),
        )
        val policy = base.copy(places = listOf(place))
        assertEquals(null, autoGrantCandidate(noon, policy, evaluate(place), listOf(waiting), null))
        assertEquals("i", autoGrantCandidate(noon, policy, evaluate(place, there = false), listOf(waiting), null)?.id)
    }

    @Test
    fun `yer degisiklikleri okunur cumle olur`() {
        val before = base.copy(places = listOf(school))
        val after = base.copy(
            places = listOf(school.copy(closedGroups = setOf("sosyal"), cameraOff = true, notify = false), Place("ev", "Ev", extraMinutes = 60)),
            locationOn = true,
        )
        assertEquals(
            listOf(
                "Okul: giriş ve çıkış bildirilir → Sosyal medya kapanır, kamera kapanır",
                "Yeni yer: Ev, süreler 1 sa artar, giriş ve çıkış bildirilir",
                "Konum: kapalı → açık",
            ),
            describePolicyChanges(before, after) { it },
        )
    }

    @Test
    fun `kurallar yerlerle birlikte kaydedilip okunur`() {
        val policy = base.copy(places = listOf(school.copy(extraMinutes = 15)), sosButton = true, sosNumber = "+905551112233")
        assertEquals(policy, Policy.fromJson(policy.toJson()))
    }
}
