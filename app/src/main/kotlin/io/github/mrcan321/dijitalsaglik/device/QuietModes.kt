package io.github.mrcan321.dijitalsaglik.device

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.ui.MainActivity

/**
 * Bildirimleri susturma ve ekranı renksizleştirme. İkisi de Android'in "Rahatsız Etme" kurallarıyla yapılır.
 * Bunun izni Device Owner'a kendiliğinden verilmez; `telefon.sh` kurulumda ADB ile verir, kişi ayarlardan
 * kapatabilir. Kurallar sistemde durur, bu yüzden çıkışta silinmeleri gerekir.
 */
class QuietModes(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var shown: Pair<Boolean, Boolean>? = null
    private var checkedAt = 0L

    /** Uygulamanın kendi kuralını açıp kapatabilmesi Android 15'te geldi. */
    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    val hasAccess: Boolean get() = isSupported && manager.isNotificationPolicyAccessGranted

    /** Kişi bu modları hızlı ayarlardan kapatabilir; açık kalması gerekenler ara sıra yeniden açılır. */
    fun keep(quiet: Boolean, gray: Boolean, nowMillis: Long) {
        val wanted = quiet to gray
        val due = nowMillis - checkedAt >= CHECK_MILLIS || nowMillis < checkedAt
        if (wanted == shown && !(due && (quiet || gray))) return
        shown = wanted
        checkedAt = nowMillis
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM || !hasAccess) return
        guarded("sessizlik") { ZenRules(context, manager).quiet(quiet) }
        guarded("renksiz ekran") { ZenRules(context, manager).gray(gray) }
    }

    /**
     * Telefonun başka bir parçası, örneğin Google'ın Dijital Denge'si, bizden sonra renkleri geri açabilir. Android
     * bunu kurala yansıtmaz: kural açık, ekran renkli kalır. Tek çare kuralı kapatıp yeniden açmaktır.
     * Bu işlev kapatır, bir sonraki [keep] açar.
     *
     * @return kural kapatıldıysa `true`. O zaman [keep] öncesinde [REPAINT_MILLIS] beklenmeli; Android arka arkaya
     * gelen kapatma ve açmayı hiç değişiklik olmamış sayar.
     */
    fun beginRepaint(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM || shown?.second != true || !hasAccess) return false
        shown = null
        guarded("renksiz ekran") { ZenRules(context, manager).gray(false) }
        return true
    }

    /** Uygulamanın eklediği bütün kuralları siler. */
    fun clear() = guarded("silme") {
        shown = null
        if (hasAccess) manager.automaticZenRules.keys.forEach(manager::removeAutomaticZenRule)
    }

    private inline fun guarded(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.e(TAG, "Mod değiştirilemedi: $name", e)
        }
    }

    companion object {
        const val REPAINT_MILLIS = 1_000L
        private const val CHECK_MILLIS = 30_000L
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private class ZenRules(private val context: Context, private val manager: NotificationManager) {
    /** Aramalar, alarmlar ve müzik duyulur; diğer bildirimler sessizce listeye düşer. */
    fun quiet(on: Boolean) = apply(
        Mode(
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
        ),
        on,
    )

    fun gray(on: Boolean) = apply(
        Mode("Renksiz ekran", "renksiz", policy = null, effects = ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build()),
        on,
    )

    private fun apply(mode: Mode, on: Boolean) {
        val id = manager.automaticZenRules.entries.firstOrNull { it.value.conditionId == mode.condition }?.key
            ?: if (on) manager.addAutomaticZenRule(mode.rule()) else return
        val isOn = manager.getAutomaticZenRuleState(id) == Condition.STATE_TRUE
        if (isOn == on) return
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

    private companion object {
        const val AUTHORITY = "io.github.mrcan321.dijitalsaglik"
    }
}
