package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class OfflineCodeTest {
    private val secret = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
    private val now = at(MON, "12:03").toEpochMilli()

    private fun verify(code: String, at: Long = now, used: Set<String> = emptySet(), key: String = secret) =
        OfflineCode.verify(key, code, at, used)

    @Test
    fun `kod ne icin uretildiyse onu yapar`() {
        OfflineCode.ACTIONS.forEach { action ->
            val code = OfflineCode.create(secret, action, now)
            assertEquals(OfflineCode.LENGTH, code.length)
            assertEquals(action, verify(code)?.action)
        }
    }

    @Test
    fun `bosluklu yazilabilir`() {
        val code = OfflineCode.create(secret, 0, now)
        assertEquals(0, verify("${code.take(3)} ${code.drop(3)}")?.action)
    }

    @Test
    fun `birkac dakika gecerlidir, sonra gecmez`() {
        val code = OfflineCode.create(secret, 0, now)
        assertEquals(0, verify(code, now + minutes(OfflineCode.VALID_MINUTES))?.action)
        assertEquals(0, verify(code, now - minutes(3))?.action)
        assertNull(verify(code, now + minutes(11)))
        assertNull(verify(code, now - minutes(11)))
    }

    @Test
    fun `ayni kod ikinci kez gecmez`() {
        val code = OfflineCode.create(secret, 30, now)
        val first = verify(code)!!
        assertNull(verify(code, used = setOf(first.useKey)))
        assertNull(verify(code, now + minutes(4), used = setOf(first.useKey)))
    }

    @Test
    fun `baska telefonun kodu ve eksik kod gecmez`() {
        val other = OfflineCode.newSecret()
        assertNotEquals(other, OfflineCode.newSecret())
        assertNull(verify(OfflineCode.create(other, 0, now)))
        assertNull(verify("12345"))
        assertNull(verify(""))
    }
}
