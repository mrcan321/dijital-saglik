package io.github.mrcan321.dijitalsaglik.core

import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryTest {
    private val at = ZonedDateTime.of(2027, 1, 4, 20, 0, 0, 0, IST).toInstant().toEpochMilli()
    private val instagram = TimeTarget(TargetType.APP, "insta")

    @Test
    fun `kural kaydı ne değiştiğini ve eski hâli taşır`() {
        val old = Policy()
        val new = old.copy(appLimits = mapOf("insta" to WeekLimit.everyDay(30)))
        val note = rulesNote(old, new) { "Instagram" }!!
        assertTrue(note.lines.single().contains("Instagram"))
        assertEquals(old, Policy.fromJson(note.before!!))
        assertNull(rulesNote(old, old) { it })
    }

    @Test
    fun `kilit kaydı süreyi ve notu yazar`() {
        val lock = InstantLock("k", at, at + 2 * MILLIS_PER_MINUTE, at + 60 * MILLIS_PER_MINUTE, "Yemek hazır")
        assertEquals(listOf("2 dakika geri sayımla", "Bitiş: 4 Ocak 21.00", "“Yemek hazır”"), lockNote(lock, IST).lines)
        assertEquals(listOf("Yeniden açılana kadar"), lockNote(InstantLock("k", at, at), IST).lines)
        assertEquals("Kilit açıldı", lockNote(null, IST).title)
    }

    @Test
    fun `uygulama kapatma ve açma ayrı yazılır`() {
        val block = InstantBlock("b", instagram, "Instagram", at)
        assertEquals("Instagram kapatıldı", blocksNote(emptyList(), listOf(block), IST)?.title)
        assertEquals("Instagram açıldı", blocksNote(listOf(block), emptyList(), IST)?.title)
        val longer = block.copy(id = "b2", untilMillis = at + 60 * MILLIS_PER_MINUTE)
        assertEquals(ChangeNote("Instagram kapatıldı", listOf("Bitiş: 4 Ocak 21.00")), blocksNote(listOf(block), listOf(longer), IST))
        assertNull(blocksNote(listOf(block), listOf(block), IST))
    }

    @Test
    fun `istek kararları`() {
        val request = SupervisionRequest("r", RequestKind.EXTRA_TIME, createdAtMillis = at, label = "Instagram", target = instagram)
        assertEquals(ChangeNote("Ek süre isteği 20 dk verildi", listOf("Instagram")), decisionNote(request, true, 20, null))
        assertEquals("Ek süre isteği reddedildi", decisionNote(request, false, null, null).title)
        assertEquals("Görev 10 dk verildi", decisionNote(request.copy(kind = RequestKind.TASK), true, 10, null).title)
    }

    @Test
    fun `eski hâle dönünce sonradan verilen uygulama onayları kalır`() {
        val before = Policy(approvedApps = setOf("a"), trialApps = mapOf("b" to 5L), resetMinute = 60)
        val now = Policy(approvedApps = setOf("a", "b"), trialApps = mapOf("c" to 9L), resetMinute = 0)
        val restored = now.restoredTo(before)
        assertEquals(setOf("a", "b"), restored.approvedApps)
        assertEquals(mapOf("c" to 9L), restored.trialApps)
        assertEquals(60, restored.resetMinute)
    }

    @Test
    fun `istek türünün gerektirdiği yetki`() {
        assertEquals(
            setOf(RequestKind.RULE_PROPOSAL, RequestKind.APP_APPROVAL),
            RequestKind.entries.filter { it.power == Power.RULES }.toSet(),
        )
    }

    @Test
    fun `internet, ek süre ve her tür karar yazılır`() {
        assertEquals(ChangeNote("İnternet açıldı"), internetNote(null, IST))
        val cut = InternetCut("i", at, at + 60 * MILLIS_PER_MINUTE)
        assertEquals(ChangeNote("İnternet durduruldu", listOf("Bitiş: 4 Ocak 21.00")), internetNote(cut, IST))
        assertEquals(
            ChangeNote("Ek süre verildi", listOf("Instagram: 15 dk", "“Aferin”")),
            bonusNote(Bonus("b", instagram, 15, at, "Instagram", "Aferin")),
        )
        fun title(kind: RequestKind, approved: Boolean, openings: Int? = null) =
            decisionNote(SupervisionRequest("r", kind, createdAtMillis = at), approved, null, openings).also { assertEquals(emptyList(), it.lines) }.title
        assertEquals("Ek süre isteği 3 açma verildi", title(RequestKind.EXTRA_OPENINGS, true, 3))
        assertEquals("Kural önerisi reddedildi", title(RequestKind.RULE_PROPOSAL, false))
        assertEquals("Yeni uygulama onaylandı", title(RequestKind.APP_APPROVAL, true))
    }
}
