package io.github.mrcan321.dijitalsaglik.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.GuardService
import io.github.mrcan321.dijitalsaglik.PhoneRole
import io.github.mrcan321.dijitalsaglik.core.isBirthYear
import io.github.mrcan321.dijitalsaglik.core.isSurelyAdult
import java.time.Year

private const val PARENT_RETRY_MILLIS = 24 * 60 * 60_000L
private const val PRIVACY_URL = "https://github.com/mrcan321/dijital-saglik/blob/main/docs/gizlilik.md"

/** Play sürümünün ilk ekranı. Google, bu tür uygulamalara yalnızca ebeveyn ve çocuk arasında izin verir. */
@Composable
fun RoleScreen(app: App) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val blocked = System.currentTimeMillis() < state.parentBlockedUntil
    var askingYear by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    fun choose(role: PhoneRole) {
        app.store.update { it.copy(role = role) }
        GuardService.startIfNeeded(app)
    }
    Page("Dijital Sağlık") {
        item {
            Section("Bu telefonu kim kullanıyor?") {
                Text("Ebeveyn kuralları kendi telefonundan koyar, çocuk kalan sürelerini görür ve ek süre isteyebilir. Uygulamayı iki telefona da kur.")
                Button(enabled = !blocked, onClick = { askingYear = true }) { Text("Ebeveyn") }
                if (blocked) Note("Ebeveyn şu an seçilemiyor. Yarın yeniden deneyebilirsin.")
                OutlinedButton(onClick = { choose(PhoneRole.CHILD) }) { Text("Çocuk") }
                Note("Ekranlarda ebeveynden “yönetici” diye söz edilir.")
            }
        }
        item { PrivacyLink() }
    }
    if (askingYear) {
        BirthYearDialog({ askingYear = false }) { year ->
            if (isSurelyAdult(year, Year.now().value)) asking = true
            else app.store.update { it.copy(parentBlockedUntil = System.currentTimeMillis() + PARENT_RETRY_MILLIS) }
        }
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

/** Ebeveynin yetkilerini çocuk almasın diye. Hangi cevabın beklendiğini söylemez. */
@Composable
private fun BirthYearDialog(onDismiss: () -> Unit, onYear: (Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val year = text.toIntOrNull()?.takeIf { isBirthYear(it, Year.now().value) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hangi yıl doğdun?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    text, { text = it.filter(Char::isDigit).take(4) }, label = { Text("Doğum yılı") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                Note("Kaydedilmez ve hiçbir yere gönderilmez.")
            }
        },
        confirmButton = { TextButton(enabled = year != null, onClick = { onDismiss(); onYear(year!!) }) { Text("Devam") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/** Kurulumda yanlış seçilen rolü geri alır; eşleştikten sonra gösterilmez. */
@Composable
internal fun ChangeRoleLink(text: String, app: App) = TextButton(onClick = { app.store.update { it.copy(role = null) } }) { Text(text) }

@Composable
internal fun PrivacyLink() {
    val context = LocalContext.current
    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, PRIVACY_URL.toUri())) }) { Text("Gizlilik politikası") }
}
