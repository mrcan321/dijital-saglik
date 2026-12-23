package io.github.mrcan321.dijitalsaglik.ui

import io.github.mrcan321.dijitalsaglik.cloud.Ack
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_MINUTE
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.WeekLimit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManagerTextTest {
    private val now = System.currentTimeMillis()

    private fun device(ack: Ack) = DeviceDoc(
        id = "tel", name = "Elif'in telefonu", managerUid = "ayse", managerName = "Ayşe", protection = "active", lastSeenMillis = now,
        usageAccess = true, releaseRequested = false, pairedAtMillis = 0, ack = ack, consent = 2,
    )

    @Test
    fun `kilit telefona ulasmadan kilitli denmez`() {
        val lock = InstantLock("k", now, now)
        assertEquals("Kilit gönderildi, telefona ulaşması bekleniyor.", lockStatus(device(Ack()), lock, now))
        assertEquals("Kilitli, sen açana kadar.", lockStatus(device(Ack(lock = "k")), lock, now))
        val delayed = lock.copy(startsAtMillis = now + 2 * MILLIS_PER_MINUTE)
        assertTrue(lockStatus(device(Ack(lock = "k")), delayed, now).endsWith("olunca kilitlenecek."))
    }

    @Test
    fun `kodla acilan veya suresi dolan kilit gecerli sayilmaz`() {
        val control = RemoteControl(lock = InstantLock("k", now, now, now + 1000))
        assertEquals("k", currentLock(device(Ack()), control, now)?.id)
        assertNull(currentLock(device(Ack(opened = setOf("k"))), control, now))
        assertNull(currentLock(device(Ack()), control, now + 1000))
        assertNull(currentLock(device(Ack()), null, now))
    }

    @Test
    fun `acil cagri yonetici gorene kadar acik kalir`() {
        val calling = device(Ack(sos = "s", sosAtMillis = now - 60 * MILLIS_PER_MINUTE))
        assertTrue(openSos(calling, null))
        assertTrue(openSos(calling, RemoteControl(sosSeen = "onceki")))
        assertFalse(openSos(calling, RemoteControl(sosSeen = "s")))
        assertFalse(openSos(device(Ack()), null))
    }

    @Test
    fun `sinir kaldirilinca kuraldan da silinir`() {
        val limited = Policy().withAppLimit("a", WeekLimit.everyDay(30)).withOpeningLimit("a", WeekLimit.everyDay(10))
        assertEquals(setOf("a"), limited.appLimits.keys + limited.openingLimits.keys)
        assertEquals(Policy(), limited.withAppLimit("a", WeekLimit.NONE).withOpeningLimit("a", WeekLimit.NONE))
    }

    @Test
    fun `grafik cizgileri en buyuk degeri kapsar`() {
        for (max in listOf(1L, 2, 3, 7, 40, 299, 5000)) {
            val ticks = countTicks(max)
            assertTrue(ticks.size <= 3 && ticks.last() >= max, "$max -> $ticks")
        }
        assertEquals(listOf(30, 60, 90).map { it * MILLIS_PER_MINUTE }, minuteTicks(80 * MILLIS_PER_MINUTE))
    }
}
