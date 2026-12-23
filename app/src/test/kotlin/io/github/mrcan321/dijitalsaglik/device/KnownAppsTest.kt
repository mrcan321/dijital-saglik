package io.github.mrcan321.dijitalsaglik.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KnownAppsTest {
    @Test
    fun `bir uygulama iki listede birden olamaz`() {
        val lists = mapOf("harita" to KnownApps.MAPS, "banka" to KnownApps.BANKS, "rehber" to KnownApps.CONTACTS, "sistem" to KnownApps.SYSTEM)
        val repeated = lists.flatMap { (name, packages) -> packages.map { it to name } }.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
        assertEquals(emptyMap(), repeated)
        assertTrue(KnownApps.CATEGORIES.keys.none { pkg -> lists.values.any { pkg in it } }, "türü olan uygulama her zaman açık olamaz")
    }

    @Test
    fun `mesajlasma uygulamalari kendiliginden sosyal medyaya girmez`() {
        listOf("com.whatsapp", "org.telegram.messenger", "com.turkcell.bip").forEach {
            assertTrue(it in KnownApps.CATEGORIES)
            assertEquals(null, KnownApps.CATEGORIES[it])
        }
    }
}
