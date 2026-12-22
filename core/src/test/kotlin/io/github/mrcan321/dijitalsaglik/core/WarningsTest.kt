package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WarningsTest {
    private val start = at(MON, "12:00")
    private val policy = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(30)))

    private fun check(
        usedSeconds: Int,
        shown: Map<String, Int> = emptyMap(),
        policy: Policy = this.policy,
        foreground: Set<String> = setOf(INSTA),
        grants: List<Grant> = emptyList(),
    ): WarningResult {
        val now = start.plusSeconds(usedSeconds.toLong())
        val usage = listOf(UsageInterval(INSTA, start.toEpochMilli(), now.toEpochMilli()))
        val evaluation = RuleEngine.evaluate(now, IST, policy, APPS, usage, grants)
        return dueWarnings(now, IST, policy, evaluation, foreground, shown)
    }

    private fun window(now: Instant, foreground: Set<String>, window: TimeWindow = NIGHT, groups: List<AppGroup> = emptyList()): List<TimeWarning> {
        val policy = Policy(windows = listOf(window), groups = groups)
        return dueWarnings(now, IST, policy, RuleEngine.evaluate(now, IST, policy, APPS, emptyList()), foreground, emptyMap()).warnings
    }

    @Test
    fun `her esikte bir kez uyarir`() {
        assertEquals(emptyList(), check(24 * 60).warnings)
        val first = check(25 * 60)
        assertEquals(TimeWarning.AppEnding(INSTA, minutes(5), isLast = false), first.warnings.single())
        assertEquals(emptyList(), check(26 * 60, first.shown).warnings)
        val last = check(29 * 60 + 5, first.shown)
        assertTrue(last.warnings.single().isLast)
        assertEquals(emptyList(), check(29 * 60 + 30, last.shown).warnings)
    }

    @Test
    fun `sure bittikten sonra uyarmaz`() = assertEquals(emptyList(), check(30 * 60).warnings)

    @Test
    fun `ek sure gelince uyarilar bastan baslar`() {
        val shown = check(29 * 60 + 5).shown
        val grant = Grant("g", TimeTarget(TargetType.APP, INSTA), 15, start.toEpochMilli(), GrantSource.MANAGER)
        val extended = check(30 * 60, shown, grants = listOf(grant))
        assertEquals(emptyList(), extended.warnings)
        assertEquals(emptyMap(), extended.shown)
    }

    @Test
    fun `yonetici dakikalari degistirir veya kapatir`() {
        assertEquals(1, check(20 * 60, policy = policy.copy(warnMinutes = listOf(10))).warnings.size)
        assertEquals(emptyList(), check(29 * 60, policy = policy.copy(warnMinutes = emptyList())).warnings)
    }

    @Test
    fun `ekranda olmayan uygulama icin uyarmaz`() =
        assertEquals(emptyList(), check(26 * 60, foreground = setOf(WHATSAPP)).warnings)

    @Test
    fun `saat kilidi baslamadan etkilenecek uygulama acikken uyarir`() {
        val before = at(MON, "22:56")
        val warning = window(before, setOf(INSTA)).single() as TimeWarning.WindowStarting
        assertEquals(at(MON, "23:00"), warning.startsAt)
        assertFalse(warning.isLast)
        assertEquals(emptyList(), window(at(MON, "22:50"), setOf(INSTA)))
        assertEquals(emptyList(), window(before, setOf(MAPS)))
        assertEquals(emptyList(), window(before, emptySet()))
        assertEquals(emptyList(), window(at(MON, "23:30"), setOf(INSTA)))
    }

    @Test
    fun `gruba ait saat kilidi yalnizca o grubu uyarir`() {
        val before = at(MON, "22:56")
        val groupNight = NIGHT.copy(wholePhone = false, groupIds = setOf(SOCIAL.id))
        assertEquals(1, window(before, setOf(INSTA), groupNight, listOf(SOCIAL)).size)
        assertEquals(emptyList(), window(before, setOf(WHATSAPP), groupNight, listOf(SOCIAL)))
    }
}
