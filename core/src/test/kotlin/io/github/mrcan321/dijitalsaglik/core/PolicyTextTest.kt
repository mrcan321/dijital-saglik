package io.github.mrcan321.dijitalsaglik.core

import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals

class PolicyTextTest {
    private val labels = mapOf(INSTA to "Instagram", WHATSAPP to "WhatsApp")
    private fun label(pkg: String) = labels[pkg] ?: pkg

    @Test
    fun `kurallar json olarak kayipsiz gidip gelir`() {
        val policy = Policy(
            resetMinute = 240,
            totalLimit = WeekLimit.everyDay(120).with(DayOfWeek.SUNDAY, null),
            appLimits = mapOf(INSTA to WeekLimit.everyDay(30)),
            groups = listOf(SOCIAL),
            windows = listOf(NIGHT),
            alwaysOpen = setOf(WHATSAPP),
        )
        assertEquals(policy, Policy.fromJson(policy.toJson()))
    }

    @Test
    fun `yeni surumun ekledigi alan eski surumu bozmaz`() {
        assertEquals(Policy(resetMinute = 60), Policy.fromJson("""{"resetMinute":60,"gelecekteki":true}"""))
    }

    @Test
    fun `sureler okunur yazilir`() {
        assertEquals("1 sa 35 dk", formatMinutes(95))
        assertEquals("2 sa", formatMinutes(120))
        assertEquals("doldu", formatRemaining(0))
        assertEquals("1 dk'dan az", formatRemaining(30_000))
        assertEquals("sınırsız", formatLimit(WeekLimit.NONE))
        assertEquals(
            "hafta içi 1 sa, hafta sonu 2 sa",
            formatLimit(WeekLimit.everyDay(60).with(DayOfWeek.SATURDAY, 120).with(DayOfWeek.SUNDAY, 120)),
        )
        assertEquals("her gün 23.00-07.00", formatHours(NIGHT))
    }

    @Test
    fun `oneri farklari yoneticiye cumle olarak gosterilir`() {
        val old = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(30)), windows = listOf(NIGHT))
        val new = old.copy(
            appLimits = mapOf(INSTA to WeekLimit.everyDay(45)),
            windows = listOf(NIGHT.copy(startMinute = 23 * 60 + 30)),
            alwaysOpen = setOf(WHATSAPP),
        )
        assertEquals(
            listOf(
                "Instagram: her gün 30 dk → her gün 45 dk",
                "Saat kilidi Gece: her gün 23.00-07.00, tüm telefon → her gün 23.30-07.00, tüm telefon",
                "Her zaman açık: WhatsApp eklenir",
            ),
            describePolicyChanges(old, new, ::label),
        )
        assertEquals(emptyList(), describePolicyChanges(old, old, ::label))
    }

    @Test
    fun `gunler, uyarilar ve kullanilan sure okunur yazilir`() {
        assertEquals(listOf("yok", "5 dk kala", "10, 5 ve 1 dk kala"), listOf(emptyList(), listOf(5), listOf(1, 10, 5, 5)).map(::formatWarnings))
        assertEquals(listOf("hafta sonu", "hiçbir gün", "Pzt Çar"), listOf(setOf(7, 6), emptySet(), setOf(3, 1)).map(::formatDays))
        assertEquals(listOf("0 dk", "1 dk'dan az", "1 dk"), listOf(0L, 59_999L, 119_999L).map(::formatUsed))
        assertEquals("1 sa 1 dk", formatRemaining(minutes(61)))
        assertEquals("her gün kapalı", formatOpeningLimit(WeekLimit.everyDay(0)))
        assertEquals("hafta içi 3 kez, hafta sonu sınırsız", formatOpeningLimit(WeekLimit.everyDay(3).with(DayOfWeek.SATURDAY, null).with(DayOfWeek.SUNDAY, null)))
        assertEquals("25 Ocak, süre ve saat kuralları durur", formatHoliday(Holiday("2027-01-25", "2027-01-25")))
        assertEquals("her zaman", formatAppHours(null))
    }
}
