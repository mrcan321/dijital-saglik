package io.github.mrcan321.dijitalsaglik.device

import android.app.Application
import android.app.AutomaticZenRule
import android.app.NotificationManager
import io.github.mrcan321.dijitalsaglik.BuildConfig
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QuietModesTest {
    private val manager = RuntimeEnvironment.getApplication().getSystemService(NotificationManager::class.java)
    private val modes = QuietModes(RuntimeEnvironment.getApplication())
    private val rule get() = manager.automaticZenRules.entries.single()

    @Before
    fun setUp() = shadowOf(manager).setNotificationPolicyAccessGranted(true)

    /** Android "yönetilen" türü yalnızca Device Owner'a açar; Play sürümü onu kullanırsa kural hiç eklenmez. */
    @Test
    fun `kural turu surume uyar`() {
        modes.keep(quiet = false, gray = true, nowMillis = 0)
        assertEquals(if (BuildConfig.PLAY) AutomaticZenRule.TYPE_OTHER else AutomaticZenRule.TYPE_MANAGED, rule.value.type)
        assertTrue(rule.value.deviceEffects!!.shouldDisplayGrayscale())
    }

    @Test
    fun `kisinin kapattigi mod yeniden acilir`() {
        modes.keep(quiet = false, gray = true, nowMillis = 0)
        manager.updateAutomaticZenRule(rule.key, rule.value.apply { isEnabled = false })
        assertFalse(rule.value.isEnabled)
        modes.keep(quiet = false, gray = true, nowMillis = 60_000)
        assertTrue(rule.value.isEnabled)
    }

    @Test
    fun `temizlenince hic kural kalmaz`() {
        modes.keep(quiet = true, gray = true, nowMillis = 0)
        assertEquals(2, manager.automaticZenRules.size)
        modes.clear()
        assertTrue(manager.automaticZenRules.isEmpty())
    }
}
