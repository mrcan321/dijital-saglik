package io.github.mrcan321.dijitalsaglik.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UsageDayTest {
    @Test
    fun `gece yarisi sifirlamada gun takvim gunudur`() {
        val day = UsageDay.at(at(SAT, "00:00"), 0, IST)
        assertEquals(DayOfWeek.SATURDAY, day.dayOfWeek)
        assertEquals(at(SAT, "00:00"), day.start)
        assertEquals(at(SUN, "00:00"), day.end)
    }

    @Test
    fun `sifirlama saatinden once onceki gun surer`() {
        assertEquals(DayOfWeek.FRIDAY, UsageDay.at(at(SAT, "03:59"), 240, IST).dayOfWeek)
        assertEquals(DayOfWeek.SATURDAY, UsageDay.at(at(SAT, "04:00"), 240, IST).dayOfWeek)
    }

    @Test
    fun `yaz saatine gecilen gun 23 saat surer`() {
        val berlin = ZoneId.of("Europe/Berlin")
        val noon = LocalDateTime.parse("2027-03-28T12:00").atZone(berlin).toInstant()
        val day = UsageDay.at(noon, 0, berlin)
        assertEquals(23, Duration.between(day.start, day.end).toHours())
    }

    @Test
    fun `gece araligi ertesi sabaha sarkar`() {
        assertNull(NIGHT.activeUntil(at(MON, "22:59"), IST))
        assertEquals(at(TUE, "07:00"), NIGHT.activeUntil(at(MON, "23:00"), IST))
        assertEquals(at(TUE, "07:00"), NIGHT.activeUntil(at(TUE, "06:59"), IST))
        assertNull(NIGHT.activeUntil(at(TUE, "07:00"), IST))
    }

    @Test
    fun `sarkan aralik basladigi gune aittir`() {
        val fridayNight = NIGHT.copy(days = setOf(5))
        assertEquals(at(SAT, "07:00"), fridayNight.activeUntil(at(SAT, "02:00"), IST))
        assertNull(fridayNight.activeUntil(at(SAT, "23:30"), IST))
        assertNull(fridayNight.activeUntil(at(FRI, "02:00"), IST))
    }

    @Test
    fun `baslangic ve bitis ayniysa tam gun surer`() {
        val allDay = NIGHT.copy(days = setOf(6), startMinute = 480, endMinute = 480)
        assertEquals(at(SUN, "08:00"), allDay.activeUntil(at(SUN, "07:59"), IST))
    }

    @Test
    fun `sonraki baslangic bir hafta sonrasi olabilir`() {
        val mondayOnly = NIGHT.copy(days = setOf(1))
        assertEquals(at(MON, "23:00"), mondayOnly.nextStart(at(MON, "10:00"), IST))
        assertEquals(at("2027-01-11", "23:00"), mondayOnly.nextStart(at(MON, "23:00"), IST))
        assertNull(mondayOnly.copy(days = emptySet()).nextStart(at(MON, "10:00"), IST))
        assertNull(mondayOnly.copy(enabled = false).nextStart(at(MON, "10:00"), IST))
    }
}
