package io.github.mrcan321.dijitalsaglik.core

import kotlin.math.abs
import kotlinx.serialization.Serializable

/** Telefonun saatinin o anki hali. */
data class ClockReading(
    /** Tarih, saat ve saat dilimi kendiliğinden ayarlanıyor. */
    val automatic: Boolean,
    /** Çalışan bir internet bağlantısı var; Android saati oradan düzeltebilir. */
    val online: Boolean,
    val wallMillis: Long,
    /** Telefon açıldığından beri geçen süre. Elle değiştirilemez. */
    val elapsedMillis: Long,
    /** Telefonun kaçıncı açılışı. */
    val boot: Int,
    val zone: String,
)

/**
 * Kurallar telefonun saatiyle işler; saati ileri alan kişi saat kilidini aşar, süresini sıfırlar. Aile sürümünde
 * saat ayarı kapalıdır. Play sürümünde kapatılamaz, onun yerine elle ayarlanan saate güvenilmez.
 *
 * Otomatik saat yeniden açılınca Android düzeltmeyi internetten alır. İnternet kesikken saati değiştirip otomatiği
 * geri açmak işe yaramasın diye, saat ya bozulmadan önceki haline dönmeli ya da internet varken bir süre geçmelidir.
 */
@Serializable
data class ClockWatch(
    val isTrusted: Boolean = true,
    /** Güvenilen son saat ile telefonun açık kaldığı süre arasındaki fark; [boot] değişmedikçe sabittir. */
    val offsetMillis: Long = 0,
    val boot: Int = -1,
    val zone: String = "",
    /** Otomatik saat açıkken internetin geldiği an. */
    val onlineSince: Long? = null,
) {
    fun next(now: ClockReading): ClockWatch {
        val offset = now.wallMillis - now.elapsedMillis
        if (!now.automatic) return copy(isTrusted = false, onlineSince = null)
        val shift = abs(offset - offsetMillis)
        val sameStart = boot == now.boot && zone == now.zone
        // Saat her hesapta birkaç milisaniye oynar, her seferinde yeni bir hal sayılmaz.
        if (isTrusted) return if (sameStart && shift < NOISE_MILLIS) this else trusted(now, offset)
        if (sameStart && shift <= TOLERANCE_MILLIS) return trusted(now, offset)
        if (!now.online) return copy(onlineSince = null)
        val since = onlineSince?.takeIf { it <= now.elapsedMillis } ?: now.elapsedMillis
        return if (now.elapsedMillis - since >= SETTLE_MILLIS) trusted(now, offset) else copy(onlineSince = since)
    }

    private fun trusted(now: ClockReading, offset: Long) = ClockWatch(true, offset, now.boot, now.zone)

    companion object {
        const val SETTLE_MILLIS = MILLIS_PER_MINUTE
        private const val TOLERANCE_MILLIS = 2 * MILLIS_PER_MINUTE
        private const val NOISE_MILLIS = 5_000L
    }
}
