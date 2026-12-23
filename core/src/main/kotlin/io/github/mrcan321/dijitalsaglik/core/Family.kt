package io.github.mrcan321.dijitalsaglik.core

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import kotlinx.serialization.Serializable

/** Geçici vekile verilebilen yetkiler. Adları Firestore'da ve güvenlik kurallarında da geçer. */
enum class Power(val title: String, val hint: String) {
    REQUESTS("İsteklere cevap", "Ek süre verir, görev onaylar. İstemeden de süre verebilir."),
    LOCK("Anlık komutlar", "Telefonu kilitler ve açar, uygulama kapatır, interneti durdurur, telefonu çaldırır."),
    RULES("Kuralları değiştirme", "Süre ve saat kurallarını düzenler, yeni uygulamaları onaylar."),
    REPORTS("Kullanım özeti", "Hangi uygulamanın ne kadar kullanıldığını görür."),
    LOCATION("Konum", "Son yeri ve günlük rotayı görür."),
}

/** Yöneticinin bir süreliğine yetki verdiği kişi. */
@Serializable
data class Deputy(val uid: String, val name: String, val powers: Set<Power>, val untilMillis: Long) {
    fun can(power: Power, nowMillis: Long): Boolean = isActive(nowMillis) && power in powers

    fun isActive(nowMillis: Long): Boolean = nowMillis < untilMillis
}

/** Vekilliğin ne kadar süreceği. */
enum class DeputyTerm(val title: String, private val days: Long) {
    ONE_DAY("1 gün", 1),
    TWO_DAYS("2 gün", 2),
    SUNDAY("Pazar 20.00", 0),
    ONE_WEEK("1 hafta", 7),
    TWO_WEEKS("2 hafta", 14),
    ;

    /** Pazar akşamı 20.00'den sonra "Pazar" bir sonraki haftadır. */
    fun endsAt(now: ZonedDateTime): ZonedDateTime {
        if (this != SUNDAY) return now.plusDays(days)
        val sunday = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).with(LocalTime.of(20, 0))
        return if (sunday > now) sunday else sunday.plusWeeks(1)
    }
}

/** Bugünkü kullanım: bu telefonunki ya da aynı kişinin diğer cihazlarınınki. Sınırlar hepsinin toplamına bakar. */
data class DayUsage(
    /** Toplam süreye sayılan kullanım. */
    val totalMillis: Long = 0,
    val byPackage: Map<String, Long> = emptyMap(),
    val byGroup: Map<String, Long> = emptyMap(),
) {
    companion object {
        val NONE = DayUsage()

        /** @param reports diğer cihazların raporları; başka günlere ait olanlar sayılmaz */
        fun elsewhere(reports: Iterable<UsageReport>, day: UsageDay): DayUsage {
            val today = reports.filter { it.day == day.key }
            return DayUsage(today.sumOf { it.totalMillis }, today.map { it.byPackage }.summed(), today.map { it.groups }.summed())
        }
    }
}

/**
 * Bir kişinin birkaç cihazından gelen raporları gün gün tek rapora toplar.
 * Kilit açma sayısı ve saat dağılımı da toplanır; aynı anda iki cihaz kullanıldıysa ikisi de sayılır.
 */
fun mergeReports(devices: List<List<UsageReport>>): List<UsageReport> {
    devices.singleOrNull()?.let { return it }
    return devices.flatten().groupBy { it.day }.map { (day, reports) ->
        reports.singleOrNull() ?: UsageReport(
            day = day,
            totalMillis = reports.sumOf { it.totalMillis },
            totalLimitMillis = reports.firstNotNullOfOrNull { it.totalLimitMillis },
            byPackage = reports.map { it.byPackage }.summed(),
            openings = reports.flatMap { it.openings.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, counts) -> counts.sum() },
            unlocks = reports.sumOf { it.unlocks },
            hourSeconds = reports.map { it.hourSeconds }.summedHours(),
            hourSecondsByPackage = reports.flatMap { it.hourSecondsByPackage.entries }.groupBy({ it.key }, { it.value })
                .mapValues { (_, hours) -> hours.summedHours() },
            earned = reports.flatMap { it.earned },
            groups = reports.map { it.groups }.summed(),
        )
    }.sortedByDescending { it.day }
}

private fun List<Map<String, Long>>.summed(): Map<String, Long> =
    flatMap { it.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, values) -> values.sum() }

private fun List<List<Int>>.summedHours(): List<Int> =
    if (all { it.isEmpty() }) emptyList() else List(24) { hour -> sumOf { it.getOrElse(hour) { 0 } } }
