package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertEquals

class LostUsageTest {
    private val dayStart = at(MON, "04:00").toEpochMilli()
    private val insta = used(INSTA, at(MON, "10:00"), 30)
    private val game = used(GAME, at(MON, "11:00"), 60)

    private fun List<UsageInterval>.minutesOf(pkg: String) = (millisByPackage()[pkg] ?: 0) / MILLIS_PER_MINUTE

    @Test
    fun `silinen uygulamanin kaydi kaybolunca suresi korunur`() {
        val usage = restoreLostUsage(listOf(insta, game), listOf(insta), dayStart)
        assertEquals(60, usage.minutesOf(GAME))
        assertEquals(minutes(90), usage.unionMillis())
    }

    @Test
    fun `yeniden yuklenen uygulamanin yeni suresi eskisine eklenir`() {
        val again = used(GAME, at(MON, "15:00"), 10)
        val usage = restoreLostUsage(listOf(insta, game), listOf(insta, again), dayStart)
        assertEquals(70, usage.minutesOf(GAME))
    }

    @Test
    fun `art arda hesapta sure ve liste buyumez`() {
        var usage = listOf(insta, game)
        repeat(50) { step ->
            usage = restoreLostUsage(usage, listOf(insta, used(GAME, at(MON, "15:00"), 1 + step)), dayStart)
        }
        assertEquals(60 + 50, usage.minutesOf(GAME))
        assertEquals(3, usage.size)
    }

    @Test
    fun `kayip yoksa sistem kaydi aynen kullanilir`() {
        val corrected = insta.copy(endMillis = insta.endMillis - 5_000)
        assertEquals(listOf(corrected), restoreLostUsage(listOf(insta), listOf(corrected), dayStart))
        assertEquals(listOf(insta), restoreLostUsage(emptyList(), listOf(insta), dayStart))
    }

    @Test
    fun `dunku kullanim bugune tasinmaz`() {
        val nextDay = at(TUE, "04:00").toEpochMilli()
        assertEquals(emptyList(), restoreLostUsage(listOf(insta, game), emptyList(), nextDay))
    }

    @Test
    fun `gun sinirini asan kullanimin yalnizca bugunku kismi korunur`() {
        val late = used(GAME, at(MON, "03:30"), 60)
        assertEquals(30, restoreLostUsage(listOf(late), emptyList(), dayStart).minutesOf(GAME))
    }

    @Test
    fun `silinip yeniden yuklenen uygulama kilitli kalir`() {
        val policy = Policy(appLimits = mapOf(GAME to WeekLimit.everyDay(60)), approvedApps = setOf(GAME))
        val usage = restoreLostUsage(listOf(game), emptyList(), dayStart)
        val decision = RuleEngine.evaluate(
            at(MON, "13:00"), IST, policy, listOf(AppEntry(GAME, preinstalled = false)), usage, emptyList(), emptyMap(), emptySet(), true,
        ).decisions.getValue(GAME)
        assertEquals(true, decision.blocked)
    }
}
