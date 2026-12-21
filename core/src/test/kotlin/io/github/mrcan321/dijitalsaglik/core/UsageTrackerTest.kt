package io.github.mrcan321.dijitalsaglik.core

import io.github.mrcan321.dijitalsaglik.core.UsageEventType.*
import kotlin.test.Test
import kotlin.test.assertEquals

class UsageTrackerTest {
    private val tracker = UsageTracker(homePackages = setOf(LAUNCHER))
    private fun event(t: Long, type: UsageEventType, pkg: String? = null, activity: String? = "Main") =
        tracker.add(UsageEvent(t, type, pkg, activity))

    private fun millis(pkg: String, to: Long = 1_000) = tracker.intervals(0, to).millisByPackage()[pkg] ?: 0

    @Test
    fun `uygulama acilip kapaninca suresi sayilir`() {
        event(100, RESUMED, INSTA)
        event(400, PAUSED, INSTA)
        event(450, STOPPED, INSTA)
        assertEquals(300, millis(INSTA))
    }

    @Test
    fun `hala acik uygulama su ana kadar sayilir`() {
        event(100, RESUMED, INSTA)
        assertEquals(900, millis(INSTA))
        assertEquals(setOf(INSTA), tracker.foreground)
    }

    @Test
    fun `uygulama icinde ekran degisimi sureyi bolmez`() {
        event(100, RESUMED, INSTA, "A")
        event(200, PAUSED, INSTA, "A")
        event(200, RESUMED, INSTA, "B")
        event(250, STOPPED, INSTA, "A")
        event(500, PAUSED, INSTA, "B")
        assertEquals(400, millis(INSTA))
    }

    @Test
    fun `ayni ekranin ikinci kopyasi acilinca sure devam eder`() {
        event(100, RESUMED, INSTA)
        event(200, PAUSED, INSTA)
        event(200, RESUMED, INSTA)
        event(250, STOPPED, INSTA)
        event(500, PAUSED, INSTA)
        assertEquals(400, millis(INSTA))
    }

    @Test
    fun `coken uygulamanin suresi durur`() {
        event(100, RESUMED, INSTA)
        event(300, STOPPED, INSTA)
        assertEquals(200, millis(INSTA))
    }

    @Test
    fun `ana ekrana donulunce digerleri kapanir`() {
        event(100, RESUMED, INSTA)
        event(300, RESUMED, LAUNCHER)
        assertEquals(200, millis(INSTA))
        assertEquals(setOf(LAUNCHER), tracker.foreground)
    }

    @Test
    fun `ekran kapaninca sure durur ve gec gelen olaylar bozmaz`() {
        event(100, RESUMED, INSTA)
        event(300, SCREEN_OFF)
        event(310, PAUSED, INSTA)
        event(320, STOPPED, INSTA)
        event(600, RESUMED, INSTA)
        event(700, PAUSED, INSTA)
        assertEquals(300, millis(INSTA))
    }

    @Test
    fun `ani kapanmada telefonun kapali oldugu sure sayilmaz`() {
        event(100, RESUMED, INSTA)
        event(150, RESUMED, WHATSAPP)
        event(900, STARTUP)
        assertEquals(50, millis(INSTA))
    }

    @Test
    fun `bolunmus ekranda toplam iki kez sayilmaz`() {
        event(100, RESUMED, INSTA)
        event(200, RESUMED, WHATSAPP)
        event(400, PAUSED, INSTA)
        event(500, PAUSED, WHATSAPP)
        assertEquals(300, millis(INSTA))
        assertEquals(300, millis(WHATSAPP))
        assertEquals(400, tracker.intervals(0, 1_000).unionMillis())
    }

    @Test
    fun `gun siniri araliklari kirpar`() {
        event(100, RESUMED, INSTA)
        event(900, PAUSED, INSTA)
        assertEquals(listOf(UsageInterval(INSTA, 500, 900)), tracker.intervals(500, 1_000))
        tracker.forgetBefore(900)
        assertEquals(emptyList(), tracker.intervals(0, 1_000))
    }
}
