package io.github.mrcan321.dijitalsaglik

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Yönetici telefonunda acil durum çağrısının sesi. Telefon sessizdeyken de çalar. */
class SosAlarm(app: App) {
    private val sound = AlarmSound(app, app.scope)

    fun start() = sound.start(MAX_MILLIS) { sound.stop() }

    fun stop() {
        sound.stop()
    }

    private companion object {
        const val MAX_MILLIS = 3 * 60_000L
    }
}

/** Bildirimdeki "Sustur" düğmesi. */
class SosStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.app.sosAlarm.stop()
}
