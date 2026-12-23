package io.github.mrcan321.dijitalsaglik

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DeviceAdminService
import android.content.Context
import android.content.Intent

/** Yalnızca Device Owner olabilmek için gerekir. Kısıtlamalar eşleşmeden sonra uygulanır. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        GuardService.startIfNeeded(context)
    }
}

class KeepAliveService : DeviceAdminService() {
    override fun onCreate() {
        super.onCreate()
        GuardService.startIfNeeded(this)
    }
}
