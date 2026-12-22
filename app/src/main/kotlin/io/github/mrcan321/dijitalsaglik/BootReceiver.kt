package io.github.mrcan321.dijitalsaglik

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GuardService.startIfNeeded(context)
    }
}
