package io.github.mrcan321.dijitalsaglik.ui

import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.cloud.CloudException
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.test.assertContains
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class UserMessageTest {
    @Test
    fun `yeni projedeki eksik adim soylenir`() {
        assertContains(userMessage(FirebaseFirestoreException("reddedildi", Code.PERMISSION_DENIED)), "güvenlik kuralları")
        val signIn = userMessage(FirebaseException("[ CONFIGURATION_NOT_FOUND ]"))
        assertContains(signIn, "Anonymous")
        assertContains(signIn, "CONFIGURATION_NOT_FOUND")
    }

    @Test
    fun `internet sorunu projeye yuklenmez`() {
        listOf(FirebaseNetworkException("ağ"), FirebaseFirestoreException("ağ", Code.UNAVAILABLE), IOException()).forEach {
            assertContains(userMessage(it), "İnternet bağlantısını")
        }
        assertEquals("Kod 8 karakter olmalı", userMessage(CloudException("Kod 8 karakter olmalı")))
    }
}
