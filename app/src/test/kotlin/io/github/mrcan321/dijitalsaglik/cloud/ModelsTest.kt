package io.github.mrcan321.dijitalsaglik.cloud

import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.Deputy
import io.github.mrcan321.dijitalsaglik.core.InstantBlock
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.InternetCut
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RingCommand
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelsTest {
    private val now = 1_000_000_000L

    private fun device(
        id: String,
        manager: String? = "ayse",
        name: String = id,
        protection: String = "active",
        siblings: List<String> = emptyList(),
        deputies: List<Deputy> = emptyList(),
        lastSeen: Long? = now,
    ) = DeviceDoc(
        id = id, name = name, managerUid = manager, managerName = "Ayşe", protection = protection, lastSeenMillis = lastSeen,
        usageAccess = true, releaseRequested = false, pairedAtMillis = 0, ack = Ack(), consent = 2,
        siblings = siblings.associateWith { it }, deputies = deputies,
    )

    @Test
    fun `denetim serbest kalinca veya bitirme istegi bir gun cevapsiz kalinca bitmistir`() {
        val day = 86_400_000L
        assertFalse(device("tel", lastSeen = now - 5 * day).hasEnded(now))
        assertTrue(device("tel", protection = "released").hasEnded(now))
        assertFalse(device("tel", lastSeen = now - day).copy(releaseRequested = true).hasEnded(now))
        assertTrue(device("tel", lastSeen = now - day - 1).copy(releaseRequested = true).hasEnded(now))
    }

    private fun fatma(vararg powers: Power, until: Long = now + 1) = Deputy("fatma", "Fatma", powers.toSet(), until)

    @Test
    fun `yonetici her yetkiyle, vekil yalnizca verilenlerle gorur`() {
        val phone = device("tel", deputies = listOf(fatma(Power.LOCK)))
        val owner = listOf(phone).seenBy("ayse", now).single()
        assertTrue(owner.access.isOwner && Power.entries.all(owner::can))
        assertEquals("Ayşe", owner.access.name)

        val deputy = listOf(phone).seenBy("fatma", now).single()
        assertFalse(deputy.access.isOwner)
        assertEquals(listOf(Power.LOCK), Power.entries.filter(deputy::can))
        assertEquals("Fatma", deputy.access.name)
    }

    @Test
    fun `yabanci ve suresi biten vekil telefonu gormez`() {
        val phone = device("tel", deputies = listOf(fatma(Power.LOCK, until = now)))
        assertEquals(emptyList(), listOf(phone).seenBy("fatma", now))
        assertEquals(emptyList(), listOf(phone).seenBy("mehmet", now))
    }

    @Test
    fun `kural ve komutlar kisinin butun cihazlarina gider`() {
        val seen = listOf(device("tel", siblings = listOf("tablet")), device("tablet", siblings = listOf("tel")), device("baska")).seenBy("ayse", now)
        assertEquals(listOf("tel", "tablet"), seen.first { it.id == "tel" }.rulesGroup)
        assertEquals(listOf("tel", "tablet"), seen.first { it.id == "tel" }.commandGroup)
        assertEquals(listOf("baska"), seen.first { it.id == "baska" }.rulesGroup)
    }

    @Test
    fun `korumasi kalkmis cihaza kural gider, komut gitmez`() {
        val seen = listOf(device("tel", siblings = listOf("tablet")), device("tablet", protection = "released", siblings = listOf("tel")))
            .seenBy("ayse", now).first { it.id == "tel" }
        assertEquals(listOf("tel", "tablet"), seen.rulesGroup)
        assertEquals(listOf("tel"), seen.commandGroup)
    }

    @Test
    fun `vekil, ayni yetkisi olmayan diger cihaza dokunmaz`() {
        fun groupWith(tabletDeputies: List<Deputy>) = listOf(
            device("tel", siblings = listOf("tablet"), deputies = listOf(fatma(Power.RULES))),
            device("tablet", siblings = listOf("tel"), deputies = tabletDeputies),
        ).seenBy("fatma", now).first { it.id == "tel" }.rulesGroup

        assertEquals(listOf("tel"), groupWith(emptyList()))
        assertEquals(listOf("tel"), groupWith(listOf(fatma(Power.LOCK))))
        // Vekillik iki cihazda farklı anda bitebilir; yetki aynıysa birlikte yönetilir.
        assertEquals(listOf("tel", "tablet"), groupWith(listOf(fatma(Power.RULES, until = now + 999))))
    }

    @Test
    fun `komutlar yazilip aynen okunur`() {
        val control = RemoteControl(
            lock = InstantLock("k", 1, 2, 3, "Yemek hazır", "Ayşe"),
            blocks = listOf(InstantBlock("b", TimeTarget(TargetType.APP, "com.ornek"), "Örnek", 4)),
            ring = RingCommand("r", 5),
            locate = RingCommand("n", 6),
            sosSeen = "s",
            internetCut = InternetCut("i", 7, null, "Ayşe"),
        )
        val fields = mapOf(
            "lock" to control.lock?.toMap(),
            "blocks" to CoreJson.encodeToString(BLOCKS, control.blocks),
            "ring" to control.ring?.toMap(),
            "locate" to control.locate?.toMap(),
            "sosSeen" to control.sosSeen,
            "internetCut" to control.internetCut?.toMap(),
        )
        assertEquals(control, remoteControl(fields))
        assertEquals(RemoteControl(), remoteControl(emptyMap()))
    }

    @Test
    fun `bozuk komut yok sayilir, digerleri islemeye devam eder`() {
        val ring = RingCommand("r", 5)
        val broken = listOf<Map<String, Any?>>(
            mapOf("lock" to "metin"),
            mapOf("lock" to mapOf("id" to "k")),
            mapOf("lock" to mapOf("id" to 5, "sentAtMillis" to 1L, "startsAtMillis" to 1L)),
            mapOf("blocks" to "json değil"),
            mapOf("blocks" to 7L),
            mapOf("internetCut" to mapOf("id" to "i", "sentAtMillis" to "dün")),
            mapOf("sosSeen" to 3L),
        )
        broken.forEach { assertEquals(RemoteControl(ring = ring), remoteControl(it + ("ring" to ring.toMap())), "$it") }
    }

    @Test
    fun `taninmayan yetki yok sayilir`() {
        assertEquals(setOf(Power.LOCK), listOf("LOCK", "GELECEKTEKI", 4).toPowers())
        assertEquals(emptySet(), null.toPowers())
    }

    @Test
    fun `haber alinamayan telefon`() {
        val hour = 3_600_000L
        val recent = System.currentTimeMillis() - 11 * hour
        val old = System.currentTimeMillis() - 13 * hour
        assertFalse(ManagerWatcher.isSilent(device("tel", lastSeen = recent), afterHours = 12))
        assertTrue(ManagerWatcher.isSilent(device("tel", lastSeen = old), afterHours = 12))
        assertFalse(ManagerWatcher.isSilent(device("tel", lastSeen = old, protection = "released"), afterHours = 12))
        assertFalse(ManagerWatcher.isSilent(device("tel", lastSeen = null), afterHours = 12))
    }
}
