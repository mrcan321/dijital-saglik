package io.github.mrcan321.dijitalsaglik.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ActivityTest {
    private val today = LocalDate.parse(SUN)

    private fun report(
        date: LocalDate,
        total: Int,
        apps: Map<String, Int> = emptyMap(),
        openings: Map<String, Int> = emptyMap(),
        unlocks: Int = 0,
        nightMinutes: Int = 0,
    ) = UsageReport(
        date.toString(), minutes(total), byPackage = apps.mapValues { minutes(it.value) }, openings = openings, unlocks = unlocks,
        hourSeconds = List(24) { if (it == 1) nightMinutes * 60 else 0 },
    )

    private fun week(summary: List<UsageReport>) = summarizeActivity(summary, ActivityPeriod.WEEK, today, today)

    @Test
    fun `sure saatlere bolunur ve ust uste binen sayilmaz`() {
        val seconds = listOf(used(INSTA, at(MON, "10:50"), 80), used(WHATSAPP, at(MON, "11:00"), 30)).secondsByHour(IST)
        assertEquals(24, seconds.size)
        assertEquals(listOf(600, 3600, 600), seconds.slice(10..12))
        assertEquals(80 * 60, seconds.sum())
    }

    @Test
    fun `haftalik ozet toplar ve gunluk ortalama alir`() {
        // Yarım kalan bugün ortalamayı düşürmez ama toplama girer.
        val reports = (1L..6L).map { report(today.minusDays(it), 120, mapOf(INSTA to 40), mapOf(INSTA to 50), unlocks = 30) } +
            report(today, 10, mapOf(INSTA to 5), mapOf(INSTA to 2), unlocks = 3)
        val summary = week(reports)
        assertEquals(7, summary.days.size)
        assertEquals(today.minusDays(6), summary.from)
        assertEquals(minutes(730), summary.totalMillis)
        assertEquals(minutes(120), summary.millisPerDay)
        assertEquals(302, summary.openings)
        assertEquals(183, summary.unlocks)
        assertEquals(30, summary.unlocksPerDay)
        val insta = summary.apps.single()
        assertEquals(302, insta.openings)
        assertEquals(50, insta.openingsPerDay)
        assertEquals(minutes(40), insta.millisPerDay)
        assertNull(summary.change)
        assertEquals(listOf<Highlight>(Highlight.OftenOpened(INSTA, 50)), summary.highlights)
    }

    @Test
    fun `onceki donemle karsilastirir`() {
        val reports = (0L..13L).map { ago ->
            val recent = ago < 7
            report(today.minusDays(ago), if (recent) 150 else 100, mapOf(TIKTOK to if (recent) 60 else 30, INSTA to 20))
        }
        val summary = week(reports)
        assertEquals(50, summary.change)
        assertEquals(mapOf(TIKTOK to 100, INSTA to 0), summary.apps.associate { it.packageName to it.change })
        assertEquals(listOf<Highlight>(Highlight.Rising(TIKTOK, 100)), summary.highlights)
    }

    @Test
    fun `onceki donemin yarisindan azi varsa karsilastirmaz`() {
        val reports = (0L..9L).map { report(today.minusDays(it), 100) }
        assertNull(week(reports).change)
        assertEquals(0, week(reports + report(today.minusDays(10), 100)).change)
    }

    @Test
    fun `eksik gunler ortalamayi dusurmez`() {
        val summary = week(listOf(report(today.minusDays(1), 60), report(today.minusDays(4), 120)))
        assertEquals(minutes(90), summary.millisPerDay)
        assertEquals(5, summary.days.count { it.report == null })
    }

    @Test
    fun `tek gun onceki haftanin ortalamasiyla karsilastirilir bugun karsilastirilmaz`() {
        val reports = (0L..8L).map { report(today.minusDays(it), if (it == 1L) 200 else 100) }
        fun day(date: LocalDate) = summarizeActivity(reports, ActivityPeriod.DAY, date, today)
        assertEquals(100, day(today.minusDays(1)).change)
        assertNull(day(today).change)
        assertEquals(minutes(100), day(today).totalMillis)
    }

    @Test
    fun `gece kullanimi one cikar`() {
        val reports = (1L..6L).map { report(today.minusDays(it), 100, nightMinutes = 40) }
        assertEquals(listOf<Highlight>(Highlight.AtNight(40)), week(reports).highlights)
        assertEquals(2400, week(reports).hourSeconds[1])
    }

    @Test
    fun `veri yoksa bos ozet`() {
        val summary = summarizeActivity(emptyList(), ActivityPeriod.MONTH, today, today)
        assertFalse(summary.hasData)
        assertEquals(30, summary.days.size)
        assertEquals(0, summary.millisPerDay)
        assertEquals(emptyList(), summary.highlights)
    }

    @Test
    fun `eski surumun raporu okunur`() {
        val old = CoreJson.decodeFromString(UsageReport.serializer(), """{"day":"$SAT","totalMillis":60000,"byPackage":{"$INSTA":60000}}""")
        assertEquals(minutes(1), week(listOf(old)).totalMillis)
        assertEquals(0, week(listOf(old)).openings)
    }

    @Test
    fun `kilit acma sayilir`() {
        val tracker = UsageTracker()
        listOf(100L, 500L, 900L).forEach { tracker.add(UsageEvent(it, UsageEventType.UNLOCKED)) }
        assertEquals(2, tracker.unlocksSince(500))
        tracker.forgetBefore(600)
        assertEquals(1, tracker.unlocksSince(0))
    }
}
