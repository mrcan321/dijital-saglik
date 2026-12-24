package io.github.mrcan321.dijitalsaglik

import android.content.pm.PackageManager
import io.github.mrcan321.dijitalsaglik.core.Policy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Google'ın Aile politikası (support.google.com/googleplay/android-developer/answer/9893335), 13 yaş altı da hedef kitlede olduğu için. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class FamilyPolicyTest {
    /** Bir kütüphane de ekleyebileceği için birleşmiş manifeste bakılır. */
    @Test
    fun `cocugun cihaz kimligini ve cevredeki aglari okuyacak izin istenmez`() {
        val app = RuntimeEnvironment.getApplication()
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        assertTrue("android.permission.ACCESS_FINE_LOCATION" in asked, "manifest okunamadı")
        val forbidden = setOf(
            "android.permission.ACCESS_WIFI_STATE",
            "android.permission.CHANGE_WIFI_STATE",
            "android.permission.NEARBY_WIFI_DEVICES",
            "android.permission.READ_PHONE_STATE",
            "android.permission.READ_PHONE_NUMBERS",
            "android.permission.BLUETOOTH_SCAN",
            "com.google.android.gms.permission.AD_ID",
        )
        assertEquals(emptySet(), asked intersect forbidden)
    }

    @Test
    fun `cocuk ebeveyn acmadan serbest yazamaz, once hatirlatmayi okur`() {
        val state = LocalState(managerUid = "anne")
        assertFalse(state.writesFreely)
        assertTrue(state.mustReadSafety)
        assertTrue(state.copy(policy = Policy(messaging = true)).writesFreely)
        assertFalse(state.copy(safetyRead = true).mustReadSafety)
    }
}
