package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ControlTest {
    private val noon = at(MON, "12:00")
    private val normalApps = setOf(INSTA, TIKTOK, WHATSAPP, MAPS, BANK)

    private fun evaluate(
        control: RemoteControl,
        policy: Policy = Policy(),
        now: Instant = noon,
        grants: List<Grant> = emptyList(),
        usage: List<UsageInterval> = emptyList(),
    ) = RuleEngine.evaluate(now, IST, policy, APPS, usage, grants, control = control)

    private fun lock(starts: Instant = noon, until: Instant? = null) =
        InstantLock("k", noon.toEpochMilli(), starts.toEpochMilli(), until?.toEpochMilli(), "Yemek hazır")

    private fun grant(target: TimeTarget) = Grant("g", target, 60, noon.toEpochMilli(), GrantSource.MANAGER)

    @Test
    fun `anlik kilit harita ve banka dahil her seyi kapatir, arama ve SMS acik kalir`() {
        val result = evaluate(RemoteControl(lock()))
        assertEquals(normalApps, result.blockedPackages)
        assertEquals(BlockReason.Locked(null), result.wholePhoneReason)
    }

    @Test
    fun `anlik kilidin acik listesi sure dolunca acik kalanlardan ayridir`() {
        val policy = Policy(alwaysOpen = setOf(WHATSAPP), lockOpen = setOf(MAPS), lockNotOpen = setOf(SMS))
        assertEquals(normalApps - MAPS + SMS, evaluate(RemoteControl(lock()), policy).blockedPackages)
    }

    @Test
    fun `cikistan once verilmis komutlar yeniden eslesince uygulanmaz, sonrakiler uygulanir`() {
        fun block(id: String) = InstantBlock(id, TimeTarget(TargetType.APP, INSTA), "Instagram", noon.toEpochMilli())
        val old = RemoteControl(lock(), listOf(block("b1")), internetCut = InternetCut("i1", noon.toEpochMilli()), sosSeen = "s")
        val opened = old.commandIds()
        assertEquals(setOf("k", "b1", "i1"), opened)
        assertEquals(RemoteControl(sosSeen = "s"), old.without(opened))
        val new = old.copy(blocks = old.blocks + block("b2"), internetCut = InternetCut("i2", noon.toEpochMilli()))
        assertEquals(setOf("b2", "i2"), new.without(opened).commandIds())
        assertEquals(old, old.without(emptySet()))
    }

    @Test
    fun `ana ekran ve ayarlar listeden cikarilsa da kapanmaz`() {
        assertFalse(LAUNCHER in evaluate(RemoteControl(lock()), Policy(lockNotOpen = setOf(LAUNCHER))).blockedPackages)
    }

    @Test
    fun `geri sayim bitene kadar kapanmaz ve tam o anda yeniden hesaplanir`() {
        val starts = noon.plusSeconds(120)
        val waiting = evaluate(RemoteControl(lock(starts)))
        assertEquals(emptySet(), waiting.blockedPackages)
        assertEquals("k", waiting.lock?.id)
        assertFalse(waiting.lockActive)
        assertNull(waiting.wholePhoneReason)
        assertEquals(120_000, waiting.recheckInMillis)
        assertEquals(normalApps, evaluate(RemoteControl(lock(starts)), now = starts).blockedPackages)
    }

    @Test
    fun `hemen kilitlenen telefon saati geri kalmis olsa da beklemez`() {
        assertEquals(normalApps, evaluate(RemoteControl(lock()), now = noon.minusSeconds(30)).blockedPackages)
    }

    @Test
    fun `sureli kilit kendiliginden acilir`() {
        val until = noon.plusSeconds(900)
        val control = RemoteControl(lock(until = until))
        assertEquals(900_000, evaluate(control).recheckInMillis)
        assertEquals(normalApps, evaluate(control, now = until.minusMillis(1)).blockedPackages)
        val after = evaluate(control, now = until)
        assertEquals(emptySet(), after.blockedPackages)
        assertNull(after.lock)
    }

    @Test
    fun `yoneticinin verdigi sure bile anlik kilidi acmaz`() {
        val grants = listOf(grant(TimeTarget(TargetType.DEVICE)), grant(TimeTarget(TargetType.APP, INSTA)))
        assertTrue(INSTA in evaluate(RemoteControl(lock()), grants = grants).blockedPackages)
    }

    @Test
    fun `tek uygulama veya grup kapatilir, digerleri calisir`() {
        val one = InstantBlock("b", TimeTarget(TargetType.APP, MAPS), "Haritalar", noon.toEpochMilli())
        val group = one.copy(id = "c", target = TimeTarget(TargetType.GROUP, SOCIAL.id))
        val policy = Policy(groups = listOf(SOCIAL))
        assertEquals(setOf(MAPS), evaluate(RemoteControl(blocks = listOf(one)), policy).blockedPackages)
        val result = evaluate(RemoteControl(blocks = listOf(group)), policy, grants = listOf(grant(TimeTarget(TargetType.APP, INSTA))))
        assertEquals(setOf(INSTA, TIKTOK), result.blockedPackages)
        assertIs<BlockReason.ClosedNow>(result.decisions.getValue(INSTA).reasons.single())
    }

    @Test
    fun `kapatmanin suresi bitince uygulama acilir`() {
        val until = noon.plusSeconds(600)
        val control = RemoteControl(blocks = listOf(InstantBlock("b", TimeTarget(TargetType.APP, INSTA), "", 0, until.toEpochMilli())))
        assertEquals(600_000, evaluate(control).recheckInMillis)
        assertEquals(emptySet(), evaluate(control, now = until).blockedPackages)
    }

    @Test
    fun `arama ve SMS tek basina kapatilamaz`() {
        val control = RemoteControl(blocks = listOf(InstantBlock("b", TimeTarget(TargetType.APP, SMS), "", 0)))
        assertEquals(emptySet(), evaluate(control).blockedPackages)
    }

    @Test
    fun `gunde bir kez acilan 5 dakika anlik kilitte harcanmaz`() {
        val policy = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(0)), groups = listOf(SOCIAL))
        val request = SupervisionRequest(
            "r", RequestKind.EXTRA_TIME, createdAtMillis = at(MON, "11:00").toEpochMilli(), target = TimeTarget(TargetType.APP, INSTA),
        )
        fun candidate(control: RemoteControl) =
            autoGrantCandidate(noon, evaluate(control, policy), listOf(request), lastAutoGrantDay = null)
        assertEquals(request, candidate(RemoteControl()))
        assertNull(candidate(RemoteControl(lock())))
        val block = InstantBlock("b", TimeTarget(TargetType.GROUP, SOCIAL.id), "", 0)
        assertNull(candidate(RemoteControl(blocks = listOf(block))))
        assertEquals(request, candidate(RemoteControl(blocks = listOf(block.copy(target = TimeTarget(TargetType.APP, TIKTOK))))))
    }

    @Test
    fun `bonus sinir dolunca harcanir ve ertesi gune kalmaz`() {
        val policy = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(30)))
        val usage = listOf(used(INSTA, at(MON, "10:00"), 30))
        val bonus = Bonus("1", TimeTarget(TargetType.APP, INSTA), 20, at(MON, "09:00").toEpochMilli())
        val today = UsageDay.at(noon, 0, IST)
        val result = evaluate(RemoteControl(), policy, grants = listOf(bonus).bonusGrantsFor(today), usage = usage)
        assertEquals(minutes(20), result.decisions.getValue(INSTA).remainingMillis)
        assertEquals(emptyList(), listOf(bonus).bonusGrantsFor(UsageDay.at(at(TUE, "12:00"), 0, IST)))
    }

    @Test
    fun `sabaha kadar secenegi gece yarisindan sonra ayni gunun sabahidir`() {
        assertEquals(at(TUE, "07:00"), nextClockTime(at(MON, "22:30"), 7 * 60, IST))
        assertEquals(at(TUE, "07:00"), nextClockTime(at(TUE, "01:30"), 7 * 60, IST))
        assertEquals(at(TUE, "07:00"), nextClockTime(at(MON, "07:00"), 7 * 60, IST))
    }
}
