package io.github.mrcan321.dijitalsaglik.device

import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import io.github.mrcan321.dijitalsaglik.AdminReceiver
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class LockNoticeTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() {
        shadowOf(app.getSystemService(DevicePolicyManager::class.java)).setDeviceOwner(ComponentName(app, AdminReceiver::class.java))
        app.store.update { it.copy(managerUid = "ayse", managerName = "Ayşe") }
    }

    private fun titles() = app.getSystemService(NotificationManager::class.java).activeNotifications
        .map { it.notification.extras.getCharSequence("android.title").toString() }

    @Test
    fun `sonradan baslayacak kilit geri sayar`() {
        app.supervisor.onControl(RemoteControl(lock = InstantLock("k", now, now + 120_000)))
        assertEquals(listOf("Ayşe telefonunu kilitliyor"), titles())

        app.supervisor.onControl(RemoteControl())
        assertEquals(emptyList(), titles())
    }

    @Test
    fun `hemen kilitleyen yoneticinin saati ileriyse geri sayim cikmaz`() {
        app.supervisor.onControl(RemoteControl(lock = InstantLock("k", now + 30_000, now + 30_000)))
        assertEquals(emptyList(), titles())
    }
}
