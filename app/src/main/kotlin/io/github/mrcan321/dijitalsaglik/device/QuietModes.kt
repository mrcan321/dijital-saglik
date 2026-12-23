package io.github.mrcan321.dijitalsaglik.device

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy
import android.util.Log
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.ui.MainActivity

/**
 * Bildirimleri susturma ve ekranı renksizleştirme. İkisi de Android'in "Rahatsız Etme" kurallarıyla yapılır.
 * Bunun izni Device Owner'a kendiliğinden verilmez; `telefon.sh` kurulumda ADB ile verir, kişi ayarlardan
 * kapatabilir. Kurallar sistemde durur, bu yüzden çıkışta silinmeleri gerekir.
 */
class QuietModes(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    val hasAccess: Boolean get() = manager.isNotificationPolicyAccessGranted

    fun update(quiet: Boolean, gray: Boolean) {
        if (!hasAccess) return
        apply(QUIET, quiet)
        apply(GRAY, gray)
    }

    /** Uygulamanın eklediği bütün kuralları siler. */
    fun clear() = guarded("silme") {
        if (hasAccess) manager.automaticZenRules.keys.forEach(manager::removeAutomaticZenRule)
    }

    private fun apply(mode: Mode, on: Boolean) = guarded(mode.title) {
        val id = manager.automaticZenRules.entries.firstOrNull { it.value.conditionId == mode.condition }?.key
            ?: if (on) manager.addAutomaticZenRule(mode.rule()) else return@guarded
        val isOn = manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE
        if (isOn == on) return@guarded
        // Kişi kuralı elle kapattıysa Android bir sonraki açılışa kadar bekler; önce kapatmak bunu sıfırlar.
        if (on) manager.setAutomaticZenRuleState(id, mode.state(Condition.STATE_FALSE))
        manager.setAutomaticZenRuleState(id, mode.state(if (on) Condition.STATE_TRUE else Condition.STATE_FALSE))
    }

    /** @param policy hangi seslerin duyulacağı; `null` ise hiçbir bildirim susmaz */
    private class Mode(val title: String, key: String, val policy: ZenPolicy?, val effects: ZenDeviceEffects?) {
        val condition: Uri = Uri.Builder().scheme(Condition.SCHEME).authority(AUTHORITY).appendPath(key).build()
        fun state(value: Int) = Condition(condition, title, value)
    }

    private fun Mode.rule(): AutomaticZenRule = AutomaticZenRule.Builder(title, condition)
        .setConfigurationActivity(ComponentName(context, MainActivity::class.java))
        .setInterruptionFilter(
            if (policy == null) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY,
        )
        .setZenPolicy(policy)
        .setDeviceEffects(effects)
        .setType(AutomaticZenRule.TYPE_MANAGED)
        .setTriggerDescription("Dijital Sağlık açar ve kapatır")
        .build()

    private inline fun guarded(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.e(TAG, "Mod değiştirilemedi: $name", e)
        }
    }

    private companion object {
        const val AUTHORITY = "io.github.mrcan321.dijitalsaglik"

        /** Aramalar, alarmlar ve müzik duyulur; diğer bildirimler sessizce listeye düşer. */
        val QUIET = Mode(
            "Bildirim sessizliği",
            "sessiz",
            policy = ZenPolicy.Builder()
                .disallowAllSounds()
                .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE)
                .allowRepeatCallers(true)
                .allowAlarms(true)
                .allowMedia(true)
                .allowSystem(true)
                .build(),
            effects = null,
        )

        val GRAY = Mode(
            "Renksiz ekran",
            "renksiz",
            policy = null,
            effects = ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build(),
        )
    }
}
