package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable
import java.util.Locale

/** Acil durum çağrısı. [liveUntilMillis] olana kadar konum sık sık güncellenir. */
@Serializable
data class Sos(val id: String, val startedAtMillis: Long, val liveUntilMillis: Long = startedAtMillis + SOS_LIVE_MILLIS)

const val SOS_LIVE_MILLIS = 15 * MILLIS_PER_MINUTE

fun mapLink(point: GeoPoint): String = "https://maps.google.com/?q=%.5f,%.5f".format(Locale.ROOT, point.lat, point.lng)

/** Çağrı sunucuya ulaşmadıysa kısa süre, ulaştı ama yönetici görmediyse biraz daha uzun beklenip SMS gönderilir. */
fun Sos.needsSms(nowMillis: Long, reachedServer: Boolean, seen: Boolean): Boolean {
    val waited = nowMillis - startedAtMillis
    return !seen && nowMillis < liveUntilMillis && waited >= if (reachedServer) SOS_UNSEEN_MILLIS else SOS_UNSENT_MILLIS
}

private const val SOS_UNSENT_MILLIS = 15_000L
private const val SOS_UNSEEN_MILLIS = 2 * MILLIS_PER_MINUTE

/** İnternet yokken yöneticiye giden SMS. Türkçe harf kullanılmaz: SMS iki parçaya bölünmesin. */
fun sosSms(name: String, fix: LocationFix?, clock: String): String {
    val where = fix?.let { "Konum ($clock, ${it.accuracyMeters} m): ${mapLink(it.point)}" } ?: "Konum bilinmiyor."
    return "ACIL DURUM: ${name.withoutTurkishLetters()} yardim istiyor. $where"
}

private fun String.withoutTurkishLetters(): String {
    val from = "çÇğĞıİöÖşŞüÜâÂîÎûÛ"
    val to = "cCgGiIoOsSuUaAiIuU"
    return map { c -> from.indexOf(c).let { if (it >= 0) to[it] else c } }.joinToString("").take(30)
}

/** Pil uyarısı bir boşalmada bir kez verilir. Telefon şarj olunca yeniden kurulur. */
@Serializable
data class BatteryWatch(val warned: Boolean = false) {
    fun next(percent: Int, charging: Boolean): Pair<BatteryWatch, Boolean> = when {
        charging || percent >= BATTERY_RESET_PERCENT -> BatteryWatch(false) to false
        percent <= BATTERY_LOW_PERCENT && !warned -> BatteryWatch(true) to true
        else -> this to false
    }
}

const val BATTERY_LOW_PERCENT = 10
private const val BATTERY_RESET_PERCENT = 25
