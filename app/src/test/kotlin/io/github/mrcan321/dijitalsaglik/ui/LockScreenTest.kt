package io.github.mrcan321.dijitalsaglik.ui

import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.InstantBlock
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RuleEngine
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LockScreenTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val nowMillis = now.toEpochMilli()

    private fun evaluate(control: RemoteControl) = RuleEngine.evaluate(
        now, ZoneOffset.UTC, Policy(approvedApps = setOf("oyun", "ders")), listOf(AppEntry("oyun"), AppEntry("ders")), emptyList(), control = control,
    )

    @Test
    fun `anlik kilit her ekrani kapatir, acilinca hicbiri kalmaz`() {
        val locked = evaluate(RemoteControl(lock = InstantLock("k", nowMillis, nowMillis)))
        assertTrue(locked.closes(""))
        assertTrue(locked.closes("oyun"))
        val open = evaluate(RemoteControl())
        assertFalse(open.closes(""))
        assertFalse(open.closes("oyun"))
    }

    @Test
    fun `iki dakika sonrasi icin verilen kilit henuz kapatmaz`() {
        val waiting = evaluate(RemoteControl(lock = InstantLock("k", nowMillis, nowMillis + 120_000)))
        assertFalse(waiting.closes(""))
        assertFalse(waiting.closes("oyun"))
    }

    @Test
    fun `tek uygulama kapaninca yalniz onun ekrani durur`() {
        val block = InstantBlock("b", TimeTarget(TargetType.APP, "oyun"), "Oyun", nowMillis, null)
        val evaluation = evaluate(RemoteControl(blocks = listOf(block)))
        assertTrue(evaluation.closes("oyun"))
        assertFalse(evaluation.closes("ders"))
        assertFalse(evaluation.closes(""))
    }

    @Test
    fun `denetim kalkinca kilit ekrani durmaz`() = assertFalse(null.closes("oyun"))
}
