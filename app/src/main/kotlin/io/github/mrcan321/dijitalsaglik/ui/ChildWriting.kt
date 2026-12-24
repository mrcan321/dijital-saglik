package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App

// Denetlenen kişinin yazı veya fotoğraf gönderdiği yerler. Play sürümünde Google'ın Aile politikası geçerlidir:
// yazışmayı ebeveyn açar, çocuk ilk kez göndermeden önce bir güvenlik hatırlatması okur.

private val READY_REASONS = listOf("Ödevim için", "Ailemle veya arkadaşımla konuşmak için", "Başladığımı bitirmek için", "Dinlenmek için", "Başka bir sebep")
private const val REASON_LENGTH = 300

/** İsteğin sebebi: yazışma açıksa kendi cümlesi, değilse hazır sebeplerden biri. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReasonInput(app: App, label: String, reason: String, minLines: Int = 1, onChange: (String) -> Unit) {
    val state by app.store.state.collectAsStateWithLifecycle()
    when {
        !state.writesFreely -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            READY_REASONS.forEach { FilterChip(reason == it, { onChange(it) }, { Text(it) }) }
        }
        state.mustReadSafety -> SafetyReminder(app)
        else -> OutlinedTextField(
            reason, { onChange(it.take(REASON_LENGTH)) }, label = { Text(label) }, minLines = minLines, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SafetySection(app: App) = Section(highlight = true) { SafetyReminder(app) }

@Composable
private fun SafetyReminder(app: App) {
    Text("Göndermeden önce", style = MaterialTheme.typography.titleMedium)
    Text(
        "• Yazdıkların ve fotoğrafların internetten yöneticine gider. İsteklerini ve görev fotoğraflarını, yöneticinin bir süreliğine yetki verdiği kişi de görebilir.\n" +
            "• Şifreni yazma. Başkasının fotoğrafını veya özel bilgisini gönderme.\n" +
            "• İnternette tanıştığın biri söylediği kişi olmayabilir. Adresini, okulunu veya fotoğrafını isterse ya da buluşmak isterse kabul etme, hemen güvendiğin bir yetişkine söyle.",
    )
    Button(onClick = { app.store.update { it.copy(safetyRead = true) } }) { Text("Okudum, anladım") }
}
