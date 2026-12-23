package io.github.mrcan321.dijitalsaglik.device

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.core.EarnKind

/** Telefonun kendi adım sayacı. Yalnızca yürüyerek süre kazandıran bir kural varken dinlenir. */
class Pedometer(private val app: App) : SensorEventListener {
    private val manager = app.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private var listening = false

    /** Telefon açıldığından beri atılan adım. */
    @Volatile
    var counter: Long? = null
        private set

    val available: Boolean get() = sensor != null

    fun update(state: LocalState) {
        val wanted = sensor != null && state.isSupervised && state.policy.earn.rules.any { it.kind == EarnKind.STEPS }
        if (wanted == listening) return
        if (wanted) {
            app.protection.setStepPermission(true)
            // İzin yeni verildiyse kayıt ilk seferde tutmayabilir, sonraki hesapta yeniden denenir.
            listening = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, BATCH_MICROS)
        } else {
            manager.unregisterListener(this)
            listening = false
            counter = null
            app.protection.setStepPermission(false)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        counter = event.values[0].toLong()
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        const val BATCH_MICROS = 30_000_000
    }
}
