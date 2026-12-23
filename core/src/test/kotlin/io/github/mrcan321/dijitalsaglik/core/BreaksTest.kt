package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BreaksTest {
    private val rule = BreakRule(afterMinutes = 45, minutes = 5)
    private val start = at(MON, "10:00")
    private fun state(vararg usage: UsageInterval, now: String) = rule.stateAt(usage.toList(), at(MON, now).toEpochMilli())

    @Test
    fun `sure dolmadan mola yok`() {
        assertEquals(BreakState(minutes(44), null), state(used(INSTA, start, 44), now = "10:44"))
    }

    @Test
    fun `45 dakika dolunca 5 dakika mola baslar ve kendiliginden biter`() {
        val usage = used(INSTA, start, 45)
        assertEquals(at(MON, "10:50").toEpochMilli(), state(usage, now = "10:45").untilMillis)
        assertEquals(at(MON, "10:50").toEpochMilli(), state(usage, now = "10:49").untilMillis)
        assertEquals(BreakState(0, null), state(usage, now = "10:50"))
    }

    @Test
    fun `kisa ara birikeni sifirlamaz`() {
        val result = state(used(INSTA, start, 40), used(TIKTOK, at(MON, "10:44"), 5), now = "10:49")
        assertEquals(at(MON, "10:54").toEpochMilli(), result.untilMillis)
    }

    @Test
    fun `mola kadar suren ara molanin yerine gecer`() {
        assertEquals(minutes(10), state(used(INSTA, start, 40), used(INSTA, at(MON, "10:45"), 10), now = "10:55").usedMillis)
        assertEquals(0, state(used(INSTA, start, 40), now = "10:45").usedMillis)
    }

    @Test
    fun `kisa aranin kendisi kullanim sayilmaz`() {
        assertEquals(minutes(41), state(used(INSTA, start, 40), used(INSTA, at(MON, "10:43"), 1), now = "10:44").usedMillis)
    }

    @Test
    fun `mola sirasindaki kullanim yeni birikime girmez`() {
        // Kilit birkaç dakika gecikmiş: 10.45'ten 10.48'e kadar kullanılmış.
        val usage = listOf(used(INSTA, start, 48), used(INSTA, at(MON, "10:50"), 10))
        assertEquals(minutes(10), rule.stateAt(usage, at(MON, "11:00").toEpochMilli()).usedMillis)
    }

    @Test
    fun `kural sonradan konunca uzun kullanim gecmisteki molalara bolunur`() {
        // 10.45-10.50 ve 11.35-11.40 mola sayılır, geriye 20 dakika kalır.
        assertEquals(BreakState(minutes(20), null), state(used(INSTA, start, 120), now = "12:00"))
    }

    @Test
    fun `ayni anda acik iki uygulama iki kez sayilmaz`() {
        assertEquals(minutes(30), state(used(INSTA, start, 30), used(TIKTOK, start, 30), now = "10:30").usedMillis)
    }

    @Test
    fun `saatinden sonraki kullanim hesaba katilmaz`() {
        assertEquals(minutes(10), state(used(INSTA, start, 60), now = "10:10").usedMillis)
    }

    // --- Kural motoruyla birlikte ---

    private val policy = Policy(breaks = rule)
    private fun evaluate(vararg usage: UsageInterval, now: String, rules: Policy = policy, grants: List<Grant> = emptyList(), front: Set<String> = emptySet()) =
        RuleEngine.evaluate(at(MON, now), IST, rules, APPS, usage.toList(), grants, foreground = front)

    @Test
    fun `molada arama sms harita ve banka acik kalir`() {
        val result = evaluate(used(INSTA, start, 45), now = "10:46")
        assertEquals(setOf(INSTA, TIKTOK, WHATSAPP), result.blockedPackages)
        assertIs<BlockReason.Break>(result.wholePhoneReason)
        assertTrue(result.recheckInMillis <= minutes(4))
    }

    @Test
    fun `harita ve arama molayi getirmez`() {
        val result = evaluate(used(MAPS, start, 90), used(SMS, at(MON, "11:30"), 20), now = "11:50")
        assertNull(result.breakUntil)
        assertEquals(minutes(45), result.untilBreakMillis)
    }

    @Test
    fun `ek sure molayi kaldirmaz`() {
        val grant = Grant("g", TimeTarget(TargetType.DEVICE), 60, at(MON, "10:44").toEpochMilli(), GrantSource.MANAGER)
        assertTrue(INSTA in evaluate(used(INSTA, start, 45), now = "10:46", grants = listOf(grant)).blockedPackages)
    }

    @Test
    fun `tatilde mola yok`() {
        val holiday = policy.copy(holiday = Holiday(MON, MON))
        assertFalse(INSTA in evaluate(used(INSTA, start, 45), now = "10:46", rules = holiday).blockedPackages)
    }

    @Test
    fun `molaya az kala yeniden hesaplanir ve uyarilir`() {
        val result = evaluate(used(INSTA, start, 41), now = "10:41", front = setOf(INSTA))
        assertEquals(minutes(4), result.recheckInMillis)
        val warnings = dueWarnings(at(MON, "10:41"), IST, result, setOf(INSTA), emptyMap()).warnings
        assertEquals(listOf<TimeWarning>(TimeWarning.BreakStarting(minutes(4), 5, isLast = false)), warnings)
        assertEquals(emptyList(), dueWarnings(at(MON, "10:41"), IST, result, setOf(MAPS), emptyMap()).warnings)
    }

    @Test
    fun `mola surerken cevapsiz istek 5 dakika acmaz`() {
        val rules = policy.copy(totalLimit = WeekLimit.everyDay(45))
        val request = SupervisionRequest(
            "i", RequestKind.EXTRA_TIME, createdAtMillis = at(MON, "10:20").toEpochMilli(), target = TimeTarget(TargetType.DEVICE), requestedMinutes = 10,
        )
        val usage = used(INSTA, start, 45)
        assertNull(autoGrantCandidate(at(MON, "10:46"), evaluate(usage, now = "10:46", rules = rules), listOf(request), null))
        assertEquals("i", autoGrantCandidate(at(MON, "10:51"), evaluate(usage, now = "10:51", rules = rules), listOf(request), null)?.id)
    }
}
