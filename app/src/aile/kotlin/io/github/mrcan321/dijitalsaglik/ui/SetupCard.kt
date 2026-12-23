package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import io.github.mrcan321.dijitalsaglik.LocalState

/** Koruma henüz kurulmadı veya kaldırıldı. */
@Composable
internal fun SetupCard(state: LocalState) = Section(if (state.released) "Koruma kaldırıldı" else "Bu telefon korunmuyor") {
    if (state.released) Text("Bu telefonda artık hiçbir kural uygulanmıyor.")
    Text("Kuralların işlemesi için uygulamanın bilgisayardan, ADB ile yetkilendirilmesi gerekir. Proje klasöründe şunu çalıştır:")
    SelectionContainer { Text("./araclar/telefon.sh kur", fontFamily = FontFamily.Monospace) }
    Note("Yalnızca başkasını yöneteceksen buna gerek yok, Yönettiklerim bölümüne geç.")
}

/** Aile sürümünde bütün izinleri Device Owner verir. */
@Composable
internal fun MissingPermissions(state: LocalState) = Unit
