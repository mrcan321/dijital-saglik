package io.github.mrcan321.dijitalsaglik.core

import java.time.DayOfWeek
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpeningsTest {
    private val start = at(MON, "10:00")
    private val policy = Policy(openingLimits = mapOf(INSTA to WeekLimit.everyDay(3)))

    /** Her biri bir dakika süren, on dakikada bir [count] açma. */
    private fun opened(count: Int, pkg: String = INSTA, from: Instant = start) =
        List(count) { used(pkg, from.plusSeconds(it * 600L), 1) }

    private fun evaluate(
        now: Instant,
        usage: List<UsageInterval>,
        policy: Policy = this.policy,
        extras: List<ExtraOpenings> = emptyList(),
        grants: List<Grant> = emptyList(),
        foreground: Set<String> = emptySet(),
    ) = RuleEngine.evaluate(now, IST, policy, APPS, usage, grants, foreground = foreground, extraOpenings = extras)

    private fun openingsOf(vararg seconds: Pair<Int, Int>) =
        seconds.map { (from, to) -> UsageInterval(INSTA, from * 1000L, to * 1000L) }.openings()[INSTA].orEmpty().size

    @Test
    fun `kisa sure icinde geri donmek yeni acma degildir`() {
        assertEquals(1, openingsOf(0 to 60))
        assertEquals(1, openingsOf(0 to 60, 65 to 70, 90 to 120))
        assertEquals(2, openingsOf(0 to 60, 91 to 120))
        assertEquals(3, openingsOf(0 to 60, 300 to 310, 600 to 610))
    }

    @Test
    fun `bir an gorunup kapanan uygulama acilmis sayilmaz`() {
        assertEquals(0, openingsOf(0 to 1))
        assertEquals(1, openingsOf(0 to 1, 100 to 102, 200 to 201))
        // İlk ekran kısa sürüp yerini uygulamanın kendisine bırakırsa ikisi tek açmadır.
        assertEquals(1, openingsOf(0 to 1, 1 to 30))
    }

    @Test
    fun `kapali uygulamaya dokunmak hakki ne eksiltir ne geri getirir`() {
        fun tap(at: Instant) = UsageInterval(INSTA, at.toEpochMilli(), at.toEpochMilli() + 800)
        val taps = List(5) { tap(at(MON, "11:00").plusSeconds(it * 60L)) }
        val noon = at(MON, "12:00")
        assertEquals(2, evaluate(noon, opened(2) + taps).openings.getValue(INSTA).used)
        assertEquals(emptySet(), evaluate(noon, opened(2) + taps).blockedPackages)
        // Hak bitmişken dokunulursa 30 saniyelik dönüş süresi yeniden başlamaz.
        val again = tap(noon)
        assertEquals(setOf(INSTA), evaluate(Instant.ofEpochMilli(again.endMillis + 1_000), opened(3) + again).blockedPackages)
    }

    @Test
    fun `acma hakki bitince uygulama kapanir`() {
        val noon = at(MON, "12:00")
        assertEquals(emptySet(), evaluate(noon, opened(2)).blockedPackages)
        val done = evaluate(noon, opened(3))
        assertEquals(setOf(INSTA), done.blockedPackages)
        assertEquals(listOf<BlockReason>(BlockReason.OpeningLimit(3)), done.decisions.getValue(INSTA).reasons)
        assertEquals(3, done.openings.getValue(INSTA).used)
    }

    @Test
    fun `son acma cikana kadar surer`() {
        val usage = opened(3)
        val inside = Instant.ofEpochMilli(usage.last().endMillis)
        assertFalse(INSTA in evaluate(inside, usage, foreground = setOf(INSTA)).blockedPackages)

        // Çıktıktan sonra kısa süre geri dönülebilir, ardından kapanır; motor o ana kadar bekletmez.
        val left = evaluate(inside.plusSeconds(10), usage)
        assertFalse(INSTA in left.blockedPackages)
        assertEquals(20_001, left.recheckInMillis)
        assertTrue(INSTA in evaluate(inside.plusMillis(10_000 + left.recheckInMillis), usage).blockedPackages)
    }

    @Test
    fun `sinir ertesi gun sifirlanir ve gun gun degisir`() {
        assertEquals(emptySet(), evaluate(at(TUE, "10:00"), opened(3)).blockedPackages)
        val free = policy.copy(openingLimits = mapOf(INSTA to WeekLimit.everyDay(3).with(DayOfWeek.MONDAY, null)))
        assertEquals(emptySet(), evaluate(at(MON, "12:00"), opened(9), free).blockedPackages)
    }

    @Test
    fun `gun degisirken acik olan uygulama yeni gunun hakkindan dusmez`() {
        val overnight = used(INSTA, at(MON, "23:50"), 20)
        val now = at(TUE, "00:10")
        assertEquals(0, evaluate(now, listOf(overnight), foreground = setOf(INSTA)).openings.getValue(INSTA).used)
    }

    @Test
    fun `sifir hak o gun kapali demektir`() {
        val closed = policy.copy(openingLimits = mapOf(INSTA to WeekLimit.everyDay(0)))
        assertEquals(setOf(INSTA), evaluate(start, emptyList(), closed).blockedPackages)
    }

    @Test
    fun `arama ve sms acma sinirina girmez`() {
        val sms = Policy(openingLimits = mapOf(SMS to WeekLimit.everyDay(0)))
        assertEquals(emptySet(), evaluate(start, opened(5, SMS), sms).blockedPackages)
    }

    private fun request(granted: Int?, status: RequestStatus = RequestStatus.APPROVED, at: Instant = at(MON, "12:00")) =
        SupervisionRequest(
            "r", RequestKind.EXTRA_OPENINGS, status, start.toEpochMilli(), target = TimeTarget(TargetType.APP, INSTA),
            requestedOpenings = 5, grantedOpenings = granted, decidedAtMillis = at.toEpochMilli(),
        )

    @Test
    fun `yonetici ek acma verir`() {
        val day = UsageDay.at(at(MON, "13:00"), 0, IST)
        val extras = listOf(request(2)).extraOpeningsFor(day)
        assertEquals(listOf(ExtraOpenings(INSTA, 2, at(MON, "12:00").toEpochMilli())), extras)
        assertEquals(emptyList(), listOf(request(2, RequestStatus.DENIED), request(null), request(2, at = at(TUE, "12:00"))).extraOpeningsFor(day))

        val later = opened(1, from = at(MON, "13:00"))
        val now = at(MON, "14:00")
        assertEquals(emptySet(), evaluate(now, opened(3) + later, extras = extras).blockedPackages)
        assertEquals(setOf(INSTA), evaluate(now, opened(3) + later + opened(1, from = at(MON, "13:30")), extras = extras).blockedPackages)
    }

    @Test
    fun `sinir sonradan dusurulse de verilen hak kullanilir`() {
        val extras = listOf(request(2)).extraOpeningsFor(UsageDay.at(at(MON, "13:00"), 0, IST))
        val count = evaluate(at(MON, "13:00"), opened(10), extras = extras).openings.getValue(INSTA)
        assertEquals(12, count.allowed)
        assertFalse(count.exhausted)
    }

    @Test
    fun `cevapsiz ek acma istegi de gunde bir kez bes dakika acar`() {
        val pending = request(null, RequestStatus.PENDING).copy(decidedAtMillis = null)
        val now = at(MON, "12:00")
        val evaluation = evaluate(now, opened(3))
        assertEquals(pending, autoGrantCandidate(now, evaluation, listOf(pending), null))
        assertNull(autoGrantCandidate(now, evaluation, listOf(pending), evaluation.day.key))

        val granted = listOf(pending.copy(autoGrantedAtMillis = now.toEpochMilli())).grantsFor(evaluation.day)
        assertEquals(minutes(5), evaluate(now, opened(3), grants = granted).decisions.getValue(INSTA).remainingMillis)
    }

    @Test
    fun `uygulamaya verilen sure acma sinirini asar telefona verilen asmaz`() {
        val now = at(MON, "12:00")
        fun grant(target: TimeTarget) = listOf(Grant("g", target, 15, now.toEpochMilli(), GrantSource.MANAGER))
        assertEquals(emptySet(), evaluate(now, opened(3), grants = grant(TimeTarget(TargetType.APP, INSTA))).blockedPackages)
        assertEquals(setOf(INSTA), evaluate(now, opened(3), grants = grant(TimeTarget(TargetType.DEVICE))).blockedPackages)
    }

    @Test
    fun `son acma hakki bir kez haber verilir`() {
        val usage = opened(3)
        val now = Instant.ofEpochMilli(usage.last().endMillis)
        val quiet = policy.copy(warnMinutes = emptyList())
        fun check(usage: List<UsageInterval>, shown: Map<String, Int>) =
            dueWarnings(now, IST, evaluate(now, usage, quiet, foreground = setOf(INSTA)), setOf(INSTA), shown)

        assertEquals(emptyList(), check(usage.drop(1), emptyMap()).warnings)
        val first = check(usage, emptyMap())
        assertEquals(listOf<TimeWarning>(TimeWarning.LastOpening(INSTA)), first.warnings)
        assertEquals(emptyList(), check(usage, first.shown).warnings)
    }
}
