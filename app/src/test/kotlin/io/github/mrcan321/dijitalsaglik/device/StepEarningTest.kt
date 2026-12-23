package io.github.mrcan321.dijitalsaglik.device

import android.Manifest
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Process
import io.github.mrcan321.dijitalsaglik.AdminReceiver
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.core.EarnKind
import io.github.mrcan321.dijitalsaglik.core.EarnPolicy
import io.github.mrcan321.dijitalsaglik.core.EarnRule
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.WeekLimit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Emülatörde adım sayacı yok; burada sayaç taklit edilir, gerisi uygulamanın kendi döngüsüdür. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class StepEarningTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val sensors get() = app.getSystemService(SensorManager::class.java)
    private val counter: Sensor = ShadowSensor.newInstance(Sensor.TYPE_STEP_COUNTER)
    private val loop = CoroutineScope(Dispatchers.Default)

    @Before
    fun setUp() {
        shadowOf(sensors).addSensor(counter)
        shadowOf(app.getSystemService(DevicePolicyManager::class.java)).setDeviceOwner(ComponentName(app, AdminReceiver::class.java))
        shadowOf(app.getSystemService(AppOpsManager::class.java))
            .setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        install(GAME)
        // Süre baştan bitmiş: oyun yalnızca adımla açılabilir.
        app.store.update {
            it.copy(
                managerUid = "ayse",
                baseline = setOf(GAME),
                policy = Policy(
                    totalLimit = WeekLimit.everyDay(0),
                    earn = EarnPolicy(dailyCapMinutes = 25, rules = listOf(EarnRule("adim", EarnKind.STEPS, "Yürüyüş", 10, stepsPerReward = 2000))),
                ),
            )
        }
        loop.launch { app.supervisor.run() }
    }

    @After
    fun tearDown() = loop.cancel()

    @Test
    fun `yuruyen kisi telefonun acilmasini kazanir`() {
        waitUntil("oyun kilitlenmeli") { app.protection.isSuspended(GAME) }
        waitUntil("sayaç dinlenmeli") { shadowOf(sensors).hasListener(app.supervisor.pedometer, counter) }

        // Telefon açıldığından beri atılmış adımlar ödül getirmez.
        walkTo(50_000)
        waitUntil("ilk değer okunmalı") { app.store.value.steps.counter == 50_000L }
        assertEquals(emptyList(), app.store.value.earned)

        walkTo(51_999)
        waitUntil("adım sayılmalı") { app.store.value.steps.steps == 1_999 }
        assertEquals(emptyList(), app.store.value.earned)
        assertTrue(app.protection.isSuspended(GAME))

        walkTo(52_000)
        waitUntil("ödül yazılmalı") { app.store.value.earned.size == 1 }
        waitUntil("oyun açılmalı") { !app.protection.isSuspended(GAME) }

        // Tavan 25 dakika: üçüncü ödül kısalır, dördüncü yazılmaz.
        walkTo(70_000)
        waitUntil("ödüller yazılmalı") { app.store.value.earned.size == 3 }
        val day = app.supervisor.evaluation.value!!.day
        assertEquals(25, app.store.value.earnedOn(day).sumOf { it.minutes })
    }

    @Test
    fun `yuruyus kurali kalkinca sayac dinlenmez ve izin geri verilir`() {
        waitUntil("sayaç dinlenmeli") { shadowOf(sensors).hasListener(app.supervisor.pedometer, counter) }
        val policies = app.getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(app, AdminReceiver::class.java)
        fun grant() = policies.getPermissionGrantState(admin, app.packageName, Manifest.permission.ACTIVITY_RECOGNITION)
        assertEquals(DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED, grant())

        app.store.update { it.copy(policy = it.policy.copy(earn = EarnPolicy())) }
        app.supervisor.wake()
        waitUntil("sayaç bırakılmalı") { !shadowOf(sensors).hasListener(app.supervisor.pedometer, counter) }
        assertFalse(grant() == DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
    }

    private fun walkTo(total: Int) {
        shadowOf(sensors).sendSensorEventToListeners(
            SensorEventBuilder.newBuilder().setSensor(counter).setValues(floatArrayOf(total.toFloat())).build(),
        )
        app.supervisor.wake()
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            check(System.nanoTime() < end) { what }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun install(name: String) {
        val packages = shadowOf(app.packageManager)
        packages.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply {
                    packageName = name
                    uid = 12_345
                    flags = ApplicationInfo.FLAG_INSTALLED
                    enabled = true
                }
            },
        )
        val activity = ComponentName(name, "$name.Ana")
        packages.addActivityIfNotPresent(activity)
        packages.addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    private companion object {
        const val GAME = "ornek.oyun"
    }
}
