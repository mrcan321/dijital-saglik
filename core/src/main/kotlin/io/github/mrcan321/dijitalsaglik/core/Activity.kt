package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Denetlenen telefonun bir gün için gönderdiği özet. */
@Serializable
data class UsageReport(
    /** [UsageDay.key] */
    val day: String,
    val totalMillis: Long,
    val totalLimitMillis: Long? = null,
    val byPackage: Map<String, Long> = emptyMap(),
    val openings: Map<String, Int> = emptyMap(),
    /** Telefonun kilidinin kaç kez açıldığı. */
    val unlocks: Int = 0,
    /** Toplama sayılan kullanımın günün 24 saatine dağılımı, saniye. */
    val hourSeconds: List<Int> = emptyList(),
    val hourSecondsByPackage: Map<String, List<Int>> = emptyMap(),
    /** O gün görev ve etkinliklerle kazanılan süre. */
    val earned: List<Earned> = emptyList(),
    /** Grupların kullanımı, grup kimliğiyle. Aynı kişinin diğer cihazları grup sınırını buradan toplar. */
    val groups: Map<String, Long> = emptyMap(),
)

/** Kullanımın günün saatlerine dağılımı: 24 değer, saniye. Üst üste binen süre bir kez sayılır. */
fun Iterable<UsageInterval>.secondsByHour(zone: ZoneId): List<Int> {
    val millis = LongArray(24)
    var coveredUntil = Long.MIN_VALUE
    for (interval in sortedBy { it.startMillis }) {
        var at = maxOf(interval.startMillis, coveredUntil)
        while (at < interval.endMillis) {
            val local = Instant.ofEpochMilli(at).atZone(zone)
            val hourEnd = local.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
            val end = minOf(hourEnd, interval.endMillis)
            millis[local.hour] += end - at
            at = end
        }
        coveredUntil = maxOf(coveredUntil, interval.endMillis)
    }
    return millis.map { (it / 1000).toInt() }
}

enum class ActivityPeriod(val days: Int) { DAY(1), WEEK(7), MONTH(30) }

data class DayActivity(val date: LocalDate, val report: UsageReport?)

data class AppActivity(
    val packageName: String,
    val millis: Long,
    val openings: Int,
    val millisPerDay: Long,
    val openingsPerDay: Int,
    /** Önceki döneme göre günlük sürenin değişimi, yüzde. Karşılaştıracak veri yoksa `null`. */
    val change: Int?,
)

/** Yöneticinin kısıtlama fikri edinmesi için öne çıkarılanlar. */
sealed interface Highlight {
    data class OftenOpened(val packageName: String, val perDay: Int) : Highlight
    data class Rising(val packageName: String, val change: Int) : Highlight
    data class AtNight(val minutesPerDay: Int) : Highlight
}

data class ActivitySummary(
    /** Eskiden yeniye; veri göndermediği günlerde rapor yoktur. */
    val days: List<DayActivity>,
    val totalMillis: Long,
    val openings: Int,
    val unlocks: Int,
    val millisPerDay: Long,
    val unlocksPerDay: Int,
    val change: Int?,
    /** Süreye göre çoktan aza. */
    val apps: List<AppActivity>,
    /** Bir günün saatlerine düşen ortalama kullanım, 24 değer. */
    val hourSeconds: List<Int>,
    val highlights: List<Highlight>,
    /** Ortalamalara giren günler; bugün yalnızca tek başınaysa girer. */
    private val averaged: List<UsageReport>,
) {
    fun hourSecondsOf(packageName: String): List<Int> = averaged.averageHours { it.hourSecondsByPackage[packageName] }

    val hasData: Boolean get() = days.any { it.report != null }
    val from: LocalDate get() = days.first().date
    val to: LocalDate get() = days.last().date
}

/** Gece sayılan saatler: 23.00-06.00. */
val NIGHT_HOURS = listOf(23, 0, 1, 2, 3, 4, 5)

private const val OFTEN_OPENED_PER_DAY = 15
private const val NOTABLE_MINUTES_PER_DAY = 15
private const val NOTABLE_CHANGE = 30

/** Tek gün, önceki 7 günün ortalamasıyla karşılaştırılır. */
private const val DAY_COMPARED_WITH = 7

/**
 * [last] gününde biten dönemin özeti. Bugün henüz bitmediği için, dönemde başka gün varsa ortalamaya ve
 * karşılaştırmaya katılmaz; yoksa her sabah "kullanım azaldı" görünürdü.
 */
fun summarizeActivity(reports: List<UsageReport>, period: ActivityPeriod, last: LocalDate, today: LocalDate): ActivitySummary {
    val byDate = reports.associateBy { LocalDate.parse(it.day) }
    val days = (period.days - 1L downTo 0L).map { last.minusDays(it) }.map { DayActivity(it, byDate[it]) }
    val shown = days.mapNotNull { it.report }
    val averaged = days.filter { it.date != today }.mapNotNull { it.report }.ifEmpty { shown }

    val comparedDays = if (period == ActivityPeriod.DAY) DAY_COMPARED_WITH else period.days
    val before = (0L until comparedDays).mapNotNull { byDate[days.first().date.minusDays(1 + it)] }
    val comparable = averaged.any { it.day != today.toString() } && before.size * 2 >= comparedDays

    fun change(now: Long, then: Long): Int? =
        if (comparable && then > 0) ((now - then) * 100.0 / then).roundToInt() else null

    val apps = shown.flatMapTo(LinkedHashSet()) { it.byPackage.keys }.map { pkg ->
        val perDay = averaged.average { it.byPackage[pkg] ?: 0 }
        AppActivity(
            packageName = pkg,
            millis = shown.sumOf { it.byPackage[pkg] ?: 0 },
            openings = shown.sumOf { it.openings[pkg] ?: 0 },
            millisPerDay = perDay,
            openingsPerDay = averaged.average { (it.openings[pkg] ?: 0).toLong() }.toInt(),
            change = change(perDay, before.average { it.byPackage[pkg] ?: 0 }),
        )
    }.sortedByDescending { it.millis }

    val hours = averaged.averageHours { it.hourSeconds }
    val perDay = averaged.average { it.totalMillis }
    return ActivitySummary(
        days = days,
        totalMillis = shown.sumOf { it.totalMillis },
        openings = shown.sumOf { it.openings.values.sum() },
        unlocks = shown.sumOf { it.unlocks },
        millisPerDay = perDay,
        unlocksPerDay = averaged.average { it.unlocks.toLong() }.toInt(),
        change = change(perDay, before.average { it.totalMillis }),
        apps = apps,
        hourSeconds = hours,
        highlights = highlights(apps, hours),
        averaged = averaged,
    )
}

private fun highlights(apps: List<AppActivity>, hours: List<Int>): List<Highlight> = buildList {
    apps.maxByOrNull { it.openingsPerDay }?.takeIf { it.openingsPerDay >= OFTEN_OPENED_PER_DAY }
        ?.let { add(Highlight.OftenOpened(it.packageName, it.openingsPerDay)) }
    apps.filter { (it.change ?: 0) >= NOTABLE_CHANGE && it.millisPerDay >= NOTABLE_MINUTES_PER_DAY * MILLIS_PER_MINUTE }
        .maxByOrNull { it.millisPerDay - it.millisPerDay * 100 / (100 + it.change!!) }
        ?.let { add(Highlight.Rising(it.packageName, it.change!!)) }
    val nightMinutes = NIGHT_HOURS.sumOf { hours[it] } / 60
    if (nightMinutes >= NOTABLE_MINUTES_PER_DAY) add(Highlight.AtNight(nightMinutes))
}

private fun List<UsageReport>.averageHours(hours: (UsageReport) -> List<Int>?): List<Int> =
    List(24) { hour -> average { (hours(it)?.getOrNull(hour) ?: 0).toLong() }.toInt() }

private inline fun List<UsageReport>.average(value: (UsageReport) -> Long): Long =
    if (isEmpty()) 0 else (sumOf(value).toDouble() / size).let(Math::round)
