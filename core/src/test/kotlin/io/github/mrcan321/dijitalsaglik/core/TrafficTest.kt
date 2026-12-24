package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrafficTest {
    private val minute = MILLIS_PER_MINUTE
    private val home = GeoPoint(39.9208, 32.8541)

    private fun fix(metersNorth: Int = 0, accuracy: Int = 20, at: Long = 0) =
        LocationFix(GeoPoint(home.lat + metersNorth / 111_195.0, home.lng), accuracy, at)

    @Test
    fun `degisen bilgi 5 dakikada, degismeyen 15 dakikada bir gider`() {
        assertFalse(Traffic.isStatusDue(changed = true, 5 * minute - 1))
        assertTrue(Traffic.isStatusDue(changed = true, 5 * minute))
        assertFalse(Traffic.isStatusDue(changed = false, 15 * minute - 1))
        assertTrue(Traffic.isStatusDue(changed = false, 15 * minute))
    }

    @Test
    fun `telefonun saati geri alininca beklenmez`() {
        assertTrue(Traffic.isDue(-1, Traffic.ACTIVE_MILLIS))
        assertTrue(Traffic.isStatusDue(changed = false, -MILLIS_PER_DAY))
        assertTrue(Traffic.isLocationDue(fix(), fix(), -minute))
    }

    @Test
    fun `yerinde duran telefonun konumu seyrek gider`() {
        val sent = fix()
        assertFalse(Traffic.isLocationDue(fix(metersNorth = 70), sent, 14 * minute))
        assertTrue(Traffic.isLocationDue(fix(metersNorth = 70), sent, 15 * minute))
        assertFalse(Traffic.isLocationDue(null, null, 14 * minute))
    }

    @Test
    fun `yer degistiren telefonun konumu iki dakikada bir gider`() {
        assertFalse(Traffic.isLocationDue(fix(metersNorth = 90), fix(), 2 * minute - 1))
        assertTrue(Traffic.isLocationDue(fix(metersNorth = 90), fix(), 2 * minute))
        assertTrue(Traffic.isLocationDue(fix(), null, 2 * minute))
    }

    @Test
    fun `olcum hatasi kadar kayma yer degistirmek sayilmaz`() {
        assertFalse(Traffic.isLocationDue(fix(metersNorth = 250, accuracy = 300), fix(), 5 * minute))
    }

    @Test
    fun `cok daha kesin olcum ayni yerdeyken de gider`() {
        assertTrue(Traffic.isLocationDue(fix(accuracy = 20), fix(accuracy = 300), 2 * minute))
        assertFalse(Traffic.isLocationDue(fix(accuracy = 20), fix(accuracy = 30), 2 * minute))
    }

    /**
     * Uygulamadaki döngünün bir günü. Ücretsiz plan bütün telefonlara birlikte günde 20.000 yazma verir.
     * @return yazma sayısı
     */
    private fun writesPerDay(screenOnHours: Int, movingHours: Int, shared: Boolean = false): Int {
        var writes = 0
        var reportAt = -Traffic.IDLE_MILLIS
        var statusAt = -Traffic.IDLE_MILLIS
        var locationAt = -Traffic.IDLE_MILLIS
        var routeAt = -Traffic.IDLE_MILLIS
        var sent: LocationFix? = null
        for (i in 0 until MINUTES_PER_DAY) {
            val now = i * minute
            val screenOn = i < screenOnHours * 60
            if (Traffic.isDue(now - reportAt, if (screenOn && shared) Traffic.SHARED_MILLIS else Traffic.ACTIVE_MILLIS)) {
                reportAt = now
                if (screenOn) writes++
                if (Traffic.isStatusDue(screenOn, now - statusAt)) {
                    statusAt = now
                    writes++
                }
            }
            if (movingHours > 0) {
                // Yolda dakikada 500 metre; dururken ölçüm biraz oynar.
                val here = fix(metersNorth = minOf(i, movingHours * 60) * 500 + i % 3 * 20, at = now)
                if (Traffic.isLocationDue(here, sent, now - locationAt)) {
                    locationAt = now
                    sent = here
                    writes++
                    if (Traffic.isDue(now - routeAt, Traffic.ACTIVE_MILLIS)) {
                        routeAt = now
                        writes++
                    }
                }
            }
        }
        return writes
    }

    @Test
    fun `ucretsiz kota kirk telefona yeter`() {
        val limit = 20_000 / 40
        val plain = writesPerDay(screenOnHours = 5, movingHours = 0)
        val tracked = writesPerDay(screenOnHours = 5, movingHours = 2)
        assertTrue(plain <= limit / 2, "konumsuz: $plain")
        assertTrue(tracked <= limit, "konumla: $tracked")
        // İki cihazı bağlı kişide kullanım dakikada bir gider.
        val shared = writesPerDay(screenOnHours = 5, movingHours = 2, shared = true)
        assertTrue(shared <= 2 * limit, "bağlı cihaz: $shared")
        println("Bir telefonun günlük yazması: konumsuz $plain, konumla $tracked, bağlı cihazda $shared")
    }
}
