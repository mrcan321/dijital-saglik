package io.github.mrcan321.dijitalsaglik.core

import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DigestTest {
    private val sunday = LocalDate.of(2026, 12, 27)
    private fun due(date: LocalDate, time: String) = dueDigest(ZonedDateTime.of(date, java.time.LocalTime.parse(time), IST))

    @Test
    fun `ozet pazar aksami gider`() {
        assertNull(due(sunday, "18:59"))
        assertEquals(sunday, due(sunday, "19:00"))
    }

    @Test
    fun `pazar kapali olan telefon ozeti carsambaya kadar alir`() {
        assertEquals(sunday, due(sunday.plusDays(1), "09:00"))
        assertEquals(sunday, due(sunday.plusDays(3), "23:00"))
        assertNull(due(sunday.plusDays(4), "00:00"))
        assertNull(due(sunday.plusDays(6), "20:00"))
    }

    private fun week(last: LocalDate, minutesPerDay: Int, apps: Map<String, Int> = mapOf(INSTA to minutesPerDay)) = (0L until 7).map {
        UsageReport(last.minusDays(it).toString(), minutes(minutesPerDay), byPackage = apps.mapValues { (_, value) -> minutes(value) })
    }

    @Test
    fun `ozet ortalamayi, degisimi ve en cok kullanilanlari soyler`() {
        val apps = mapOf(INSTA to 65, TIKTOK to 20, WHATSAPP to 10, GAME to 5)
        val reports = week(sunday, 100, apps) + week(sunday.minusWeeks(1), 80)
        assertEquals(
            "Günde ortalama 1 sa 40 dk, geçen haftadan %25 fazla. En çok: insta 1 sa 5 dk, tik 20 dk, wa 10 dk.",
            digestText(reports, sunday) { mapOf(INSTA to "insta", TIKTOK to "tik", WHATSAPP to "wa")[it] ?: it },
        )
    }

    @Test
    fun `azalis ve ayni kalma ayri soylenir`() {
        fun text(before: Int) = digestText(week(sunday, 60) + week(sunday.minusWeeks(1), before), sunday) { "A" }
        assertEquals("Günde ortalama 1 sa, geçen haftadan %50 az. En çok: A 1 sa.", text(120))
        assertEquals("Günde ortalama 1 sa, geçen haftayla aynı. En çok: A 1 sa.", text(61))
    }

    @Test
    fun `ilk haftada karsilastirma yapilmaz, kayit yoksa ozet gitmez`() {
        assertEquals("Günde ortalama 1 sa. En çok: A 1 sa.", digestText(week(sunday, 60), sunday) { "A" })
        assertNull(digestText(emptyList(), sunday) { "A" })
        assertNull(digestText(week(sunday.minusWeeks(2), 60), sunday) { "A" })
    }
}
