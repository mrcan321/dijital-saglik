package io.github.mrcan321.dijitalsaglik.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mrcan321.dijitalsaglik.AlarmSound
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.app
import io.github.mrcan321.dijitalsaglik.core.RING_VALID_MILLIS
import io.github.mrcan321.dijitalsaglik.core.RingCommand

/** Kaybolan telefonu çaldırır. */
class Ringer(private val app: App) {
    private val sound = AlarmSound(app, app.scope)

    @Volatile
    var stoppedId: String? = null
        private set

    @Synchronized
    fun handle(command: RingCommand?) {
        if (command == null) return stop()
        if (command.id == app.store.value.lastRingId) return
        app.store.update { it.copy(lastRingId = command.id) }
        if (System.currentTimeMillis() - command.sentAtMillis > RING_VALID_MILLIS) {
            stoppedId = command.id
        } else {
            sound.start(MAX_RING_MILLIS, ::stop)
            app.notifier.ringing(app.store.value.managerName ?: "Yöneticin")
        }
    }

    @Synchronized
    fun stop() {
        if (!sound.stop()) return
        stoppedId = app.store.value.lastRingId
        app.notifier.stopRinging()
        app.supervisor.wake()
    }

    private companion object {
        const val MAX_RING_MILLIS = 2 * 60_000L
    }
}

/** Bildirimdeki "Sustur" düğmesi. */
class RingStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.app.supervisor.ringer.stop()
}
