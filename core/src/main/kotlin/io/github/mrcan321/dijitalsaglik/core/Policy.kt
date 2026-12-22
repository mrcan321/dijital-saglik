package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DayOfWeek

/** Haftanın her günü için ayrı süre. `null` sınırsız, `0` o gün tamamen kapalı demektir. */
@Serializable
data class WeekLimit(val minutes: List<Int?>) {
    init {
        require(minutes.size == 7) { "Yedi gün bekleniyor, gelen: ${minutes.size}" }
        require(minutes.all { it == null || it in 0..MINUTES_PER_DAY }) { "Süre 0-1440 dakika olmalı" }
    }

    fun forDay(day: DayOfWeek): Int? = minutes[day.value - 1]

    fun with(day: DayOfWeek, value: Int?): WeekLimit =
        WeekLimit(minutes.toMutableList().also { it[day.value - 1] = value })

    val isUnlimited: Boolean get() = minutes.all { it == null }

    companion object {
        val NONE = WeekLimit(List(7) { null })
        fun everyDay(value: Int?) = WeekLimit(List(7) { value })
    }
}

@Serializable
data class AppGroup(
    val id: String,
    val name: String,
    val packages: Set<String> = emptySet(),
    val limit: WeekLimit = WeekLimit.NONE,
)

/**
 * Saat aralığı kilidi. [days] aralığın **başladığı** günlerdir (1 = Pazartesi).
 * Bitiş başlangıçtan küçük veya ona eşitse aralık ertesi güne sarkar.
 */
@Serializable
data class TimeWindow(
    val id: String,
    val name: String,
    val days: Set<Int>,
    val startMinute: Int,
    val endMinute: Int,
    /** true: her zaman açık olanlar dışında bütün telefon. false: yalnızca [groupIds]. */
    val wholePhone: Boolean = true,
    val groupIds: Set<String> = emptySet(),
    val enabled: Boolean = true,
) {
    init {
        require(startMinute in 0 until MINUTES_PER_DAY && endMinute in 0 until MINUTES_PER_DAY)
        require(days.all { it in 1..7 })
    }
}

/** Yöneticinin yazdığı kuralların tamamı. Tek parça halinde kaydedilir ve gönderilir. */
@Serializable
data class Policy(
    /** Günlük sürelerin sıfırlandığı an, gece yarısından itibaren dakika. */
    val resetMinute: Int = 0,
    val totalLimit: WeekLimit = WeekLimit.NONE,
    val appLimits: Map<String, WeekLimit> = emptyMap(),
    val groups: List<AppGroup> = emptyList(),
    val windows: List<TimeWindow> = emptyList(),
    /** Yöneticinin "süre dolsa da açık kalsın" dedikleri. */
    val alwaysOpen: Set<String> = emptySet(),
    /** Harita ve banka varsayılan olarak açıktır; yöneticinin bundan çıkardıkları. */
    val notAlwaysOpen: Set<String> = emptySet(),
    /** Sonradan yüklenip yöneticinin onayladıkları. */
    val approvedApps: Set<String> = emptySet(),
    /** Yöneticinin tümüyle kapattıkları. */
    val blockedApps: Set<String> = emptySet(),
    /** İstek bu kadar dakika cevapsız kalırsa günde bir kez [AUTO_GRANT_MINUTES] dakika açılır. */
    val noAnswerWaitMinutes: Int = 20,
    /** Anlık kilitte de açık kalacak uygulamalar. */
    val lockOpen: Set<String> = emptySet(),
    /** Arama, SMS ve rehber anlık kilitte varsayılan olarak açıktır; yöneticinin bundan çıkardıkları. */
    val lockNotOpen: Set<String> = emptySet(),
    /** Süre bitmeden veya saat kilidi başlamadan kaç dakika kala uyarılacağı. Boşsa uyarı yok. */
    val warnMinutes: List<Int> = listOf(5, 1),
) {
    init {
        require(resetMinute in 0 until MINUTES_PER_DAY)
        require(noAnswerWaitMinutes in 1..MINUTES_PER_DAY)
        require(warnMinutes.all { it in 1..MINUTES_PER_DAY })
    }

    fun group(id: String): AppGroup? = groups.firstOrNull { it.id == id }

    fun toJson(): String = CoreJson.encodeToString(serializer(), this)

    companion object {
        fun fromJson(text: String): Policy = CoreJson.decodeFromString(serializer(), text)
    }
}

const val MINUTES_PER_DAY = 24 * 60

/** Yönetici cevap vermediğinde günde bir kez açılan süre. */
const val AUTO_GRANT_MINUTES = 5

/** Eski sürüm yeni alanları görmezden gelir; böylece iki telefon aynı anda güncellenmek zorunda kalmaz. */
val CoreJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}
