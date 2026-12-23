package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Geçici vekil ve aynı kişinin birden çok cihazı. */
class FamilyTest {
    private val noon = at(MON, "12:00")
    private fun evaluate(policy: Policy, usage: List<UsageInterval>, elsewhere: DayUsage, grants: List<Grant> = emptyList(), now: Instant = noon) =
        RuleEngine.evaluate(now, IST, policy, APPS, usage, grants, foreground = setOf(INSTA), elsewhere = elsewhere)

    private fun report(day: String, total: Int, byPackage: Map<String, Int> = emptyMap(), groups: Map<String, Int> = emptyMap()) =
        UsageReport(day, minutes(total), byPackage = byPackage.mapValues { minutes(it.value) }, groups = groups.mapValues { minutes(it.value) })

    // --- Vekil ---

    @Test
    fun `vekil yalnizca verilen yetkileri suresi bitene kadar kullanir`() {
        val deputy = Deputy("v", "Büyükanne", setOf(Power.REQUESTS, Power.LOCK), untilMillis = 1000)
        assertTrue(deputy.can(Power.LOCK, 999))
        assertFalse(deputy.can(Power.RULES, 999))
        assertFalse(deputy.can(Power.LOCK, 1000))
        assertFalse(deputy.isActive(1000))
    }

    // --- Ortak süre ---

    @Test
    fun `tablette harcanan sure telefonda da harcanmis sayilir`() {
        val policy = Policy(
            totalLimit = WeekLimit.everyDay(120),
            appLimits = mapOf(INSTA to WeekLimit.everyDay(60)),
            groups = listOf(SOCIAL.copy(limit = WeekLimit.everyDay(90))),
        )
        val here = listOf(used(INSTA, at(MON, "10:00"), 20))
        fun remaining(elsewhere: DayUsage) = evaluate(policy, here, elsewhere).decisions[INSTA]!!.remainingMillis
        assertEquals(minutes(40), remaining(DayUsage.NONE))
        assertEquals(minutes(10), remaining(DayUsage(byPackage = mapOf(INSTA to minutes(30)))))
        assertEquals(minutes(15), remaining(DayUsage(byGroup = mapOf(SOCIAL.id to minutes(55)))))
        assertEquals(minutes(5), remaining(DayUsage(totalMillis = minutes(95))))
    }

    @Test
    fun `tablette biten sure telefonu da kilitler`() {
        val result = evaluate(Policy(totalLimit = WeekLimit.everyDay(60)), emptyList(), DayUsage(totalMillis = minutes(60)))
        assertTrue(INSTA in result.blockedPackages)
        assertFalse(SMS in result.blockedPackages)
        assertEquals(BlockReason.TotalLimit(60), result.wholePhoneReason)
    }

    @Test
    fun `bu telefonun kendi kullanimi ayrica bilinir`() {
        val result = evaluate(Policy(), listOf(used(INSTA, at(MON, "10:00"), 20)), DayUsage(minutes(40), mapOf(INSTA to minutes(5), TIKTOK to minutes(35))))
        assertEquals(minutes(60), result.totalUsedMillis)
        assertEquals(mapOf(INSTA to minutes(25), TIKTOK to minutes(35)), result.usedByPackage)
        assertEquals(DayUsage(minutes(20), mapOf(INSTA to minutes(20))), result.here)
    }

    @Test
    fun `ek sure diger cihazdaki kullanimla eksilmez`() {
        val policy = Policy(totalLimit = WeekLimit.everyDay(60))
        val grant = Grant("g", TimeTarget(TargetType.DEVICE), 15, noon.toEpochMilli(), GrantSource.MANAGER)
        val before = evaluate(policy, emptyList(), DayUsage(totalMillis = minutes(60)), listOf(grant))
        assertFalse(INSTA in before.blockedPackages)
        val later = evaluate(policy, emptyList(), DayUsage(totalMillis = minutes(90)), listOf(grant), at(MON, "13:00"))
        assertEquals(minutes(15), later.decisions[INSTA]!!.remainingMillis)
    }

    @Test
    fun `mola yalnizca bu telefondaki araliksiz kullanima bakar`() {
        val result = evaluate(Policy(breaks = BreakRule(45, 5)), listOf(used(INSTA, at(MON, "11:50"), 10)), DayUsage(totalMillis = minutes(200)))
        assertEquals(minutes(35), result.untilBreakMillis)
    }

    @Test
    fun `diger cihazlarin yalnizca bugunku raporlari toplanir`() {
        val day = UsageDay.at(noon, 0, IST)
        val reports = listOf(
            report(day.key, 30, mapOf(INSTA to 30), mapOf("g" to 30)),
            report(day.key, 10, mapOf(INSTA to 5, TIKTOK to 5), mapOf("g" to 10)),
            report("2020-01-01", 500, mapOf(INSTA to 500)),
        )
        assertEquals(
            DayUsage(minutes(40), mapOf(INSTA to minutes(35), TIKTOK to minutes(5)), mapOf("g" to minutes(40))),
            DayUsage.elsewhere(reports, day),
        )
        assertEquals(DayUsage.NONE, DayUsage.elsewhere(emptyList(), day))
    }

    @Test
    fun `iki cihazin raporlari gun gun birlesir`() {
        val phone = listOf(
            UsageReport("2026-12-22", minutes(60), minutes(90), mapOf(INSTA to minutes(60)), mapOf(INSTA to 4), 10, List(24) { 60 }, mapOf(INSTA to List(24) { 60 })),
            report("2026-12-21", 5),
        )
        val tablet = listOf(UsageReport("2026-12-22", minutes(30), null, mapOf(INSTA to minutes(10), TIKTOK to minutes(20)), mapOf(INSTA to 1), 3))
        val merged = mergeReports(listOf(phone, tablet))
        assertEquals(listOf("2026-12-22", "2026-12-21"), merged.map { it.day })
        val day = merged.first()
        assertEquals(minutes(90) to minutes(90), day.totalMillis to day.totalLimitMillis)
        assertEquals(mapOf(INSTA to minutes(70), TIKTOK to minutes(20)), day.byPackage)
        assertEquals(mapOf(INSTA to 5) to 13, day.openings to day.unlocks)
        assertEquals(List(24) { 60 }, day.hourSeconds)
        assertEquals(phone, mergeReports(listOf(phone)))
        assertEquals(emptyList(), mergeReports(emptyList()))
    }

    @Test
    fun `vekillik pazar akşamına kadar`() {
        fun until(day: Int, hour: Int) = DeputyTerm.SUNDAY.endsAt(ZonedDateTime.of(2027, 1, day, hour, 0, 0, 0, IST)).toLocalDateTime().toString()
        assertEquals("2027-01-10T20:00", until(4, 9)) // pazartesi
        assertEquals("2027-01-10T20:00", until(10, 19)) // pazar, saat gelmeden
        assertEquals("2027-01-17T20:00", until(10, 20)) // pazar, saat gelince
        val now = ZonedDateTime.of(2027, 1, 4, 9, 0, 0, 0, IST)
        assertEquals(now.plusDays(7), DeputyTerm.ONE_WEEK.endsAt(now))
    }
}
