package io.github.mrcan321.dijitalsaglik.device

import android.app.Application
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import io.github.mrcan321.dijitalsaglik.core.UsageInterval
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowUsageStatsManager.EventBuilder
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class UsageReaderTest {
    private val context = RuntimeEnvironment.getApplication()
    private val records = shadowOf(context.getSystemService(UsageStatsManager::class.java))
    private val reader = UsageReader(context)

    private fun record(seconds: Int, type: Int, pkg: String) = records.addEvent(
        EventBuilder.buildEvent().setPackage(pkg).setClass("$pkg.Ekran").setTimeStamp(START + seconds * 1_000L).setEventType(type).build(),
    )

    private fun sync(seconds: Int) = reader.sync(START, START + seconds * 1_000L, emptySet())

    @Test
    fun `gec yazilan kapanma kaydi bir sonraki okumada gorulur`() {
        record(10, UsageEvents.Event.ACTIVITY_RESUMED, GAME)
        assertEquals(setOf(GAME), sync(20).foreground)

        // Uygulama 19. saniyede kapandı ama Android bunu ancak 20. saniyedeki okumadan sonra yazdı.
        record(19, UsageEvents.Event.ACTIVITY_PAUSED, GAME)
        val tracker = sync(30)
        assertEquals(emptySet<String>(), tracker.foreground)
        assertEquals(listOf(UsageInterval(GAME, START + 10_000, START + 19_000)), tracker.intervals(START, START + 30_000))
    }

    @Test
    fun `gec yazilan acilis kaydi da sayilir`() {
        sync(20)
        record(19, UsageEvents.Event.ACTIVITY_RESUMED, GAME)
        assertEquals(setOf(GAME), sync(30).foreground)
    }

    @Test
    fun `yeniden okunan kayitlar iki kez sayilmaz`() {
        record(10, UsageEvents.Event.ACTIVITY_RESUMED, GAME)
        record(12, UsageEvents.Event.ACTIVITY_PAUSED, GAME)
        record(14, UsageEvents.Event.SCREEN_INTERACTIVE, "android")
        for (seconds in 15..60 step 5) sync(seconds)
        record(61, UsageEvents.Event.ACTIVITY_RESUMED, GAME)
        val tracker = sync(65)
        assertEquals(1, tracker.unlocksSince(START))
        assertEquals(
            listOf(UsageInterval(GAME, START + 10_000, START + 12_000), UsageInterval(GAME, START + 61_000, START + 65_000)),
            tracker.intervals(START, START + 65_000),
        )
    }

    private companion object {
        const val START = 1_800_000_000_000L
        const val GAME = "com.ornek.oyun"
    }
}
