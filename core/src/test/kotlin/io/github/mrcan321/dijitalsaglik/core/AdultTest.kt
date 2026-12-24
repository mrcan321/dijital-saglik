package io.github.mrcan321.dijitalsaglik.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdultTest {
    @Test
    fun `18 yasini doldurdugu kesin olmayan yetiskin sayilmaz`() {
        assertTrue(isSurelyAdult(2007, 2026))
        // Doğum günü henüz gelmemiş olabilir.
        assertFalse(isSurelyAdult(2008, 2026))
        assertFalse(isSurelyAdult(2016, 2026))
    }

    @Test
    fun `yazim hatasi dogum yili sayilmaz`() {
        listOf(198, 1080, 1915, 2027, 0).forEach { assertFalse(isBirthYear(it, 2026), "$it") }
        listOf(1916, 1985, 2026).forEach { assertTrue(isBirthYear(it, 2026), "$it") }
    }
}
