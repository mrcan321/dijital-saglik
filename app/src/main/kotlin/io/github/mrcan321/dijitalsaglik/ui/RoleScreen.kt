package io.github.mrcan321.dijitalsaglik.ui

import android.content.Intent
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.GuardService
import io.github.mrcan321.dijitalsaglik.PhoneRole

private const val PRIVACY_URL = "https://github.com/mrcan321/dijital-saglik/blob/main/docs/gizlilik.md"

/** Play sürümünün ilk ekranı. Google, bu tür uygulamalara yalnızca ebeveyn ve çocuk arasında izin verir. */
@Composable
fun RoleScreen(app: App) {
    var asking by remember { mutableStateOf(false) }
    fun choose(role: PhoneRole) {
        app.store.update { it.copy(role = role) }
        GuardService.startIfNeeded(app)
    }
    Page("Dijital Sağlık") {
        item {
            Section("Bu telefonu kim kullanıyor?") {
                Text("Ebeveyn kuralları kendi telefonundan koyar, çocuk kalan sürelerini görür ve ek süre isteyebilir. Uygulamayı iki telefona da kur.")
                Button(onClick = { asking = true }) { Text("Ebeveyn") }
                OutlinedButton(onClick = { choose(PhoneRole.CHILD) }) { Text("Çocuk") }
                Note("Ekranlarda ebeveynden “yönetici” diye söz edilir.")
            }
        }
        item { PrivacyLink() }
    }
    if (asking) {
        ConfirmDialog(
            "Yalnızca kendi çocuğun için",
            "Bu uygulama yalnızca ebeveyni veya yasal velisi olduğun, 18 yaşından küçük çocukların telefonunda kullanılabilir. Çocuk, telefonunda uygulamanın çalıştığını her zaman görür. Bir yetişkini takip etmek için kullanılamaz.",
            "Ebeveyni veya velisiyim",
            { asking = false },
        ) { choose(PhoneRole.PARENT) }
    }
}

/** Kurulumda yanlış seçilen rolü geri alır; eşleştikten sonra gösterilmez. */
@Composable
internal fun ChangeRoleLink(text: String, app: App) = TextButton(onClick = { app.store.update { it.copy(role = null) } }) { Text(text) }

@Composable
internal fun PrivacyLink() {
    val context = LocalContext.current
    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, PRIVACY_URL.toUri())) }) { Text("Gizlilik politikası") }
}
