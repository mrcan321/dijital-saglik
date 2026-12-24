package io.github.mrcan321.dijitalsaglik.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.core.net.toUri

/**
 * Düğmeyle istenen izin. Android iki retten sonra soruyu hiç göstermez ve hemen "hayır" der; düğme o zaman
 * boşa basılmış gibi kalmasın diye iznin ayar ekranı açılır.
 */
@Composable
internal fun rememberPermissionButton(permission: String, onResult: () -> Unit = {}): () -> Unit {
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onResult()
        if (!granted && activity != null && !activity.shouldShowRequestPermissionRationale(permission)) {
            activity.startActivity(activity.settingsOf(permission))
        }
    }
    return { launcher.launch(permission) }
}

private fun Context.settingsOf(permission: String): Intent =
    if (permission == Manifest.permission.POST_NOTIFICATIONS) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
    }
