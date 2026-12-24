package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ClockWatchTest {
    private val noon = 1_800_000_000_000L
    private val hour = 60 * MILLIS_PER_MINUTE

    /** [minute] dakikada telefon; [ahead] saatin ne kadar ileri alındığı. */
    private fun phone(minute: Long, ahead: Long = 0, automatic: Boolean = true, online: Boolean = true, boot: Int = 7, zone: String = "Europe/Istanbul") =
        ClockReading(automatic, online, noon + minute * MILLIS_PER_MINUTE + ahead, hour + minute * MILLIS_PER_MINUTE, boot, zone)

    private fun ClockWatch.after(vararg readings: ClockReading) = readings.fold(this) { watch, reading -> watch.next(reading) }

    private val healthy = ClockWatch().next(phone(0))
    private val moved = healthy.after(phone(1, automatic = false), phone(2, ahead = 12 * hour, automatic = false))

    @Test
    fun `otomatik saatin kendi duzeltmeleri guveni bozmaz`() {
        assertTrue(healthy.isTrusted)
        assertTrue(healthy.after(phone(1, ahead = 3 * hour), phone(2, zone = "Europe/Berlin"), phone(3, boot = 8)).isTrusted)
    }

    @Test
    fun `saat oynamadikca yeni bir hal yazilmaz`() = assertSame(healthy, healthy.after(phone(1, ahead = 40), phone(600, ahead = -900)))

    @Test
    fun `elle ayarlanan saate dogru olsa da guvenilmez`() = assertFalse(healthy.next(phone(1, automatic = false)).isTrusted)

    @Test
    fun `saat eski haline donunce hemen guvenilir`() {
        assertFalse(moved.isTrusted)
        assertTrue(moved.next(phone(3, online = false)).isTrusted)
    }

    @Test
    fun `internetsizken otomatigi geri acmak yanlis saati kabul ettirmez`() {
        val offline = moved.after(phone(3, ahead = 12 * hour, online = false), phone(300, ahead = 12 * hour, online = false))
        assertFalse(offline.isTrusted)
        // Telefonu yeniden başlatmak da işe yaramaz.
        assertFalse(offline.next(phone(301, ahead = 12 * hour, online = false, boot = 8)).isTrusted)
    }

    @Test
    fun `saat dilimini elle degistirip otomatigi internetsiz acmak ise yaramaz`() {
        val zone = "Pacific/Honolulu"
        assertFalse(healthy.after(phone(1, automatic = false, zone = zone), phone(2, online = false, zone = zone)).isTrusted)
    }

    @Test
    fun `internet varken android saati duzeltecek kadar beklenir`() {
        // Kurulurken saat zaten yanlışsa eski haline dönmesi beklenemez.
        val waiting = moved.next(phone(3, ahead = 5 * MILLIS_PER_MINUTE))
        assertFalse(waiting.isTrusted)
        assertTrue(waiting.next(phone(4, ahead = 5 * MILLIS_PER_MINUTE)).isTrusted)
    }

    @Test
    fun `internet kesilirse bekleme bastan baslar`() {
        val ahead = 12 * hour
        assertFalse(moved.after(phone(3, ahead), phone(4, ahead, online = false), phone(5, ahead)).isTrusted)
    }

    @Test
    fun `durum saklanip okunabilir`() =
        assertEquals(moved, CoreJson.decodeFromString(ClockWatch.serializer(), CoreJson.encodeToString(ClockWatch.serializer(), moved)))
}
