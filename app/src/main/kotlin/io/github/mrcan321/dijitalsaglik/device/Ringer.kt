package io.github.mrcan321.dijitalsaglik.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.CombinedVibration
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.app
import io.github.mrcan321.dijitalsaglik.core.RING_VALID_MILLIS
import io.github.mrcan321.dijitalsaglik.core.RingCommand
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Kaybolan telefonu çaldırır. Alarm sesi kanalını kullanır; telefon sessizdeyken de duyulur.
 */
class Ringer(private val app: App) {
    private val audio = app.getSystemService(AudioManager::class.java)
    private val vibrator = app.getSystemService(VibratorManager::class.java)
    private var stopSound: (() -> Unit)? = null
    private var timeout: Job? = null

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
            start()
        }
    }

    private fun start() {
        stopSound?.invoke()
        val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        attempt("ses düzeyi") {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        val stopPlaying = SOUNDS.firstNotNullOfOrNull(::play) ?: beep()
        attempt("titreşim") {
            vibrator.vibrate(
                CombinedVibration.createParallel(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0)),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        }
        stopSound = {
            stopPlaying()
            attempt("titreşim") { vibrator.cancel() }
            attempt("ses düzeyi") { audio.setStreamVolume(AudioManager.STREAM_ALARM, volume, 0) }
        }
        app.notifier.ringing(app.store.value.managerName ?: "Yöneticin")
        timeout?.cancel()
        timeout = app.scope.launch {
            delay(MAX_RING_MILLIS)
            stop()
        }
    }

    @Synchronized
    fun stop() {
        val sound = stopSound ?: return
        stopSound = null
        sound()
        timeout?.cancel()
        stoppedId = app.store.value.lastRingId
        app.notifier.stopRinging()
        app.supervisor.wake()
    }

    private fun play(type: Int): (() -> Unit)? = RingtoneManager.getActualDefaultRingtoneUri(app, type)?.let(::play)

    private fun play(uri: Uri): (() -> Unit)? {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            player.setDataSource(app, uri)
            player.isLooping = true
            player.prepare()
            player.start();
            { player.release() }
        } catch (e: Exception) {
            Log.w(TAG, "Zil sesi çalınamadı: $uri", e)
            player.release()
            null
        }
    }

    /** Telefonda hiç zil sesi yoksa. */
    private fun beep(): () -> Unit {
        val tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) }.getOrNull() ?: return {}
        tone.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, MAX_RING_MILLIS.toInt())
        return { tone.release() }
    }

    /** Rahatsız etme ayarı ses değiştirmeyi yasaklayabilir; çalma yine de sürsün. */
    private inline fun attempt(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w(TAG, "Çaldırma adımı başarısız: $name", e)
        }
    }

    private companion object {
        const val MAX_RING_MILLIS = 2 * 60_000L
        val SOUNDS = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)
    }
}

/** Bildirimdeki "Sustur" düğmesi. */
class RingStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.app.supervisor.ringer.stop()
}
