package io.github.mrcan321.dijitalsaglik.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.core.ROUTE_DAYS
import io.github.mrcan321.dijitalsaglik.device.LockService

/** Kilitleme izni kapalı: ilk kurulum, denetimin bitmesi veya kişinin izni kapatması. */
@Composable
internal fun SetupCard(state: LocalState) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    Section(if (state.isSupervised) "Kurallar uygulanamıyor" else "Uygulama kilitleme izni gerekli", highlight = true) {
        when {
            state.isSupervised -> Text("Erişilebilirlik izni kapatılmış. ${state.managerName ?: "Yöneticin"} bunu görüyor.")
            state.released -> Text("Denetim bitti, bu telefonda artık hiçbir kural uygulanmıyor. Yeniden başlamak için izni açman gerekir.")
            else -> Text("Süresi dolan uygulamaların kapanabilmesi için erişilebilirlik iznini açman gerekiyor.")
        }
        Button(onClick = { asking = true }) { Text("İzni aç") }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Bu izin ne işe yarar?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dijital Sağlık, Android'in erişilebilirlik hizmetini yalnızca şunun için kullanır: süresi dolan veya yöneticinin kapattığı bir uygulama açılınca yerine kilit ekranını göstermek.")
                    Text("• Hangi uygulamanın açıldığını görür.\n• Ekrandaki yazıları, yazdıklarını ve şifrelerini okuyamaz.\n• Bu izinle gördüğü bilgi telefondan çıkmaz.")
                    Text("Kabul edersen açılan ekranda Dijital Sağlık'ı bulup aç. Bazı telefonlarda “İndirilen uygulamalar” veya “Yüklü hizmetler” bölümündedir. Açınca buraya kendiliğinden dönersin.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    LockService.settingUp = true
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }) { Text("Kabul ediyorum") }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Vazgeç") } },
        )
    }
}

/** Denetlenen telefonda eksik kalan diğer izinler. */
@Composable
internal fun MissingPermissions(state: LocalState) {
    DeliveryCard("Süre uyarılarını ve yöneticinin mesajlarını göremezsin.")
    if (state.sharesLocation) LocationAccessCard()
}

/** Google, konumun ne için toplandığının izin istenmeden hemen önce yazılmasını ister. */
@Composable
private fun LocationAccessCard() {
    val context = LocalContext.current
    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var foreground by remember { mutableStateOf(true) }
    var background by remember { mutableStateOf(true) }
    var enabled by remember { mutableStateOf(true) }
    fun refresh() {
        foreground = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        background = granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        enabled = context.getSystemService(LocationManager::class.java).isLocationEnabled
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose {}
    }
    // Android iki retten sonra soruyu göstermez; o zaman izin ancak uygulama ayarlarından açılır.
    fun openAppSettings() =
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
    val askBackground = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        refresh()
        if (!ok) openAppSettings()
    }
    val askForeground = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        if (foreground) askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else openAppSettings()
    }
    if (foreground && background && enabled) return
    Section("Konum izni gerekli", highlight = true) {
        if (foreground && background) {
            Text("Telefonun konumu kapalı. Yöneticin bunu görüyor.")
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text("Konumu aç") }
            return@Section
        }
        Text("Dijital Sağlık, uygulama kapalıyken veya kullanılmıyorken de konum verisi toplar. Yöneticin böylece son yerini ve $ROUTE_DAYS günlük rotanı görür, okul gibi yerlere bağlı kurallar koyar ve acil durumda seni bulur.")
        Text("Konumun başka kimseyle paylaşılmaz. Açılan soruda önce “Uygulamayı kullanırken”, sonra “Her zaman izin ver” seçeneğini işaretle.")
        Button(onClick = {
            if (foreground) {
                askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } else {
                askForeground.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        }) { Text("Kabul ediyorum") }
    }
}
