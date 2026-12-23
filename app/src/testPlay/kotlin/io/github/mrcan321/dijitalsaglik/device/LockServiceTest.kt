package io.github.mrcan321.dijitalsaglik.device

import android.accessibilityservice.AccessibilityService
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.RuleEngine
import io.github.mrcan321.dijitalsaglik.ui.LockActivity
import io.github.mrcan321.dijitalsaglik.ui.MainActivity
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class LockServiceTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val service by lazy { Robolectric.setupService(LockService::class.java) }

    @Before
    fun setUp() {
        listOf(GAME, SETTINGS).forEach { pkg ->
            shadowOf(app.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    packageName = pkg
                    name = "$pkg.Ekran"
                },
            )
        }
    }

    private fun apply(policy: Policy) {
        val apps = listOf(AppEntry(GAME), AppEntry(SETTINGS, AppKind.CORE, settings = true))
        val now = Instant.now()
        val evaluation = RuleEngine.evaluate(now, ZoneOffset.UTC, policy, apps, emptyList(), emptyList())
        app.protection.enforce(evaluation, apps, appsChanged = false, now.toEpochMilli())
    }

    /** @return yerine kilit ekranı konan uygulama */
    private fun open(packageName: String, className: String = "$packageName.Ekran"): String? {
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        event.packageName = packageName
        event.className = className
        service.onAccessibilityEvent(event)
        val started = shadowOf(app).nextStartedActivity ?: return null
        assertEquals(ComponentName(app, LockActivity::class.java), started.component)
        return started.getStringExtra("paket")
    }

    @Test
    fun `kurulumda izin acilinca uygulama geri gelir, sonraki baglanislarda gelmez`() {
        LockService.settingUp = true
        Robolectric.buildService(LockService::class.java).create().get().let { connect(it) }
        assertEquals(ComponentName(app, MainActivity::class.java), shadowOf(app).nextStartedActivity.component)
        Robolectric.buildService(LockService::class.java).create().get().let { connect(it) }
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `izin baska hizmetler de acikken dogru okunur`() {
        fun set(value: String?) = Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, value)
        assertFalse(app.protection.isReady)
        set("com.ornek.okuyucu/.Okuyucu")
        assertFalse(app.protection.isReady)
        set("com.ornek.okuyucu/.Okuyucu:${ComponentName(app, LockService::class.java).flattenToString()}")
        assertTrue(app.protection.isReady)
        set("")
        assertFalse(app.protection.isReady)
    }

    private fun connect(service: LockService) =
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)

    @Test
    fun `kapali uygulama acilinca ustu ortulur`() {
        assertNull(open(GAME))
        apply(Policy(blockedApps = setOf(GAME)))
        assertEquals(GAME, open(GAME))
        assertNull(open(SETTINGS))
    }

    @Test
    fun `ayarlar yalnizca kilitliyken ortulur`() {
        apply(Policy(settingsLocked = true))
        assertEquals(SETTINGS, open(SETTINGS))
        assertNull(open(GAME))
    }

    @Test
    fun `uygulamanin baloncugu ekrandakini ortmez`() {
        apply(Policy(blockedApps = setOf(GAME)))
        assertNull(open(GAME, "android.widget.FrameLayout"))
    }

    @Test
    fun `arka plana dusen uygulamanin gec gelen olayi ondeki uygulamayi ortmez`() {
        apply(Policy(blockedApps = setOf(GAME)))
        used(UsageEvents.Event.ACTIVITY_RESUMED, secondsAgo = 4)
        used(UsageEvents.Event.ACTIVITY_PAUSED, secondsAgo = 2)
        assertNull(open(GAME))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertNull(shadowOf(app).nextStartedActivity)

        // Geri dönüldüğünde kayıt olaydan sonra yazılsa da örtülür.
        assertNull(open(GAME))
        used(UsageEvents.Event.ACTIVITY_RESUMED, secondsAgo = 0)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals(GAME, shadowOf(app).nextStartedActivity.getStringExtra("paket"))
    }

    private fun used(type: Int, secondsAgo: Int) = shadowOf(app.getSystemService(UsageStatsManager::class.java))
        .addEvent(GAME, System.currentTimeMillis() - secondsAgo * 1000, type)

    @Test
    fun `denetim bitince hicbir sey ortulmez`() {
        apply(Policy(blockedApps = setOf(GAME)))
        app.protection.release()
        assertNull(open(GAME))
    }

    private companion object {
        const val GAME = "com.ornek.oyun"
        const val SETTINGS = "com.android.settings"
    }
}
