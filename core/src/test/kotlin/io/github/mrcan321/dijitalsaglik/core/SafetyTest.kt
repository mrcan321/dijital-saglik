package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SafetyTest {
    @Test
    fun `acil durum mesaji tek SMS'e sigar ve ondalik noktasi dogrudur`() {
        val text = sosSms("Çağrı Işık'ın telefonu", LocationFix(GeoPoint(41.037, 28.985), 1_200, 0), "22.14")
        assertEquals(
            "ACIL DURUM: Cagri Isik'in telefonu yardim istiyor. Konum (22.14, 1200 m): https://maps.google.com/?q=41.03700,28.98500",
            text,
        )
        assertTrue(text.length <= 160)
        assertTrue(text.all { it.code < 128 })
    }

    @Test
    fun `konum yoksa bunu soyler`() {
        assertEquals("ACIL DURUM: Elif yardim istiyor. Konum bilinmiyor.", sosSms("Elif", null, "22.14"))
    }

    @Test
    fun `cagri sunucuya ulasmazsa 15 saniyede, gorulmezse 2 dakikada SMS gider`() {
        val sos = Sos("s", startedAtMillis = 0)
        assertEquals(false, sos.needsSms(14_000, reachedServer = false, seen = false))
        assertEquals(true, sos.needsSms(15_000, reachedServer = false, seen = false))
        assertEquals(false, sos.needsSms(60_000, reachedServer = true, seen = false))
        assertEquals(true, sos.needsSms(120_000, reachedServer = true, seen = false))
        assertEquals(false, sos.needsSms(120_000, reachedServer = true, seen = true))
        assertEquals(false, sos.needsSms(SOS_LIVE_MILLIS, reachedServer = false, seen = false))
    }

    @Test
    fun `pil uyarisi bir bosalmada bir kez gelir`() {
        val levels = listOf(30, 11, 10, 9, 5)
        var watch = BatteryWatch()
        val warned = levels.filter { level -> watch.next(level, charging = false).let { (next, warn) -> watch = next; warn } }
        assertEquals(listOf(10), warned)
        // Şarja takılınca yeniden kurulur.
        watch = watch.next(6, charging = true).first
        assertTrue(watch.next(6, charging = false).second)
        // Biraz dolup yeniden azalınca ikinci kez uyarmaz.
        assertEquals(false, BatteryWatch(warned = true).next(15, charging = false).first.next(9, charging = false).second)
    }
}
