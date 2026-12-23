package io.github.mrcan321.dijitalsaglik

import android.content.Context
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Alarm sesi kanalından çalan yüksek ses; telefon sessizdeyken de duyulur. */
class AlarmSound(private val context: Context, private val scope: CoroutineScope) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(VibratorManager::class.java)
    private var stopSound: (() -> Unit)? = null
    private var timeout: Job? = null

    /** @param onTimeout süre dolunca çağrılır; durdurma işi çağırana kalır */
    @Synchronized
    fun start(maxMillis: Long, onTimeout: () -> Unit) {
        stop()
        val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        attempt("ses düzeyi") {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        val stopPlaying = SOUNDS.firstNotNullOfOrNull(::play) ?: beep(maxMillis)
        attempt("titreşim") {
            vibrator.vibrate(
                CombinedVibration.createParallel(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0)),
                VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build(),
            )
        }
        stopSound = {
            stopPlaying()
            attempt("titreşim") { vibrator.cancel() }
            attempt("ses düzeyi") { audio.setStreamVolume(AudioManager.STREAM_ALARM, volume, 0) }
        }
        timeout = scope.launch {
            delay(maxMillis)
            onTimeout()
        }
    }

    /** @return çalıyorduysa true */
    @Synchronized
    fun stop(): Boolean {
        val sound = stopSound ?: return false
        stopSound = null
        sound()
        timeout?.cancel()
        return true
    }

    private fun play(type: Int): (() -> Unit)? = RingtoneManager.getActualDefaultRingtoneUri(context, type)?.let(::play)

    private fun play(uri: Uri): (() -> Unit)? {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            player.setDataSource(context, uri)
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
    private fun beep(maxMillis: Long): () -> Unit {
        val tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) }.getOrNull() ?: return {}
        tone.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, maxMillis.toInt())
        return { tone.release() }
    }

    /** Rahatsız etme ayarı ses değiştirmeyi yasaklayabilir; çalma yine de sürsün. */
    private inline fun attempt(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w(TAG, "Çalma adımı başarısız: $name", e)
        }
    }

    private companion object {
        val SOUNDS = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)
    }
}
