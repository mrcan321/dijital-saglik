package io.github.mrcan321.dijitalsaglik.core

import java.time.LocalDate

/** 95 -> "1 sa 35 dk" */
fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m dk"
        m == 0 -> "$h sa"
        else -> "$h sa $m dk"
    }
}

/** Kullanılan süre için: tamamlanmamış dakikayı saymaz. */
fun formatUsed(millis: Long): String =
    if (millis in 1 until MILLIS_PER_MINUTE) "1 dk'dan az" else formatMinutes((millis / MILLIS_PER_MINUTE).toInt())

/** Kalan süre için: son dakikayı "0 dk" diye göstermez. */
fun formatRemaining(millis: Long): String = when {
    millis <= 0 -> "doldu"
    millis < MILLIS_PER_MINUTE -> "1 dk'dan az"
    else -> formatMinutes((millis / MILLIS_PER_MINUTE).toInt())
}

/** [5, 1] -> "5 ve 1 dk kala" */
fun formatWarnings(minutes: List<Int>): String {
    val sorted = minutes.distinct().sortedDescending()
    return when (sorted.size) {
        0 -> "yok"
        1 -> "${sorted[0]} dk kala"
        else -> "${sorted.dropLast(1).joinToString(", ")} ve ${sorted.last()} dk kala"
    }
}

/** 1380 -> "23.00" */
fun formatClock(minuteOfDay: Int): String = "%02d.%02d".format(minuteOfDay / 60, minuteOfDay % 60)

private val SHORT_DAYS = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")

fun shortDayName(isoDay: Int): String = SHORT_DAYS[isoDay - 1]

fun formatDays(days: Set<Int>): String = when (days) {
    (1..7).toSet() -> "her gün"
    (1..5).toSet() -> "hafta içi"
    setOf(6, 7) -> "hafta sonu"
    emptySet<Int>() -> "hiçbir gün"
    else -> days.sorted().joinToString(" ") { shortDayName(it) }
}

fun formatLimit(limit: WeekLimit?): String = formatWeek(limit, ::formatMinutes)

/** "her gün 10 kez" */
fun formatOpeningLimit(limit: WeekLimit?): String = formatWeek(limit) { "$it kez" }

private fun formatWeek(limit: WeekLimit?, format: (Int) -> String): String {
    if (limit == null || limit.isUnlimited) return "sınırsız"
    fun one(v: Int?) = if (v == null) "sınırsız" else if (v == 0) "kapalı" else format(v)
    val byValue = limit.values.withIndex().groupBy({ it.value }, { it.index + 1 })
    if (byValue.size == 1) return "her gün ${one(limit.values.first())}"
    return byValue.entries.joinToString(", ") { (value, days) -> "${formatDays(days.toSet())} ${one(value)}" }
}

/** "hafta içi 17.00-19.00" */
fun formatHours(hours: Schedule): String =
    "${formatDays(hours.days)} ${formatClock(hours.startMinute)}-${formatClock(hours.endMinute)}"

fun formatAppHours(hours: List<Hours>?): String = if (hours.isNullOrEmpty()) "her zaman" else hours.joinToString(", ", transform = ::formatHours)

/** "45 dk kullanınca 5 dk" */
fun formatBreak(rule: BreakRule?): String =
    if (rule == null) "yok" else "${formatMinutes(rule.afterMinutes)} kullanınca ${formatMinutes(rule.minutes)}"

private val MONTHS = listOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")

/** "25 Ocak" */
fun formatDate(date: LocalDate): String = "${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}"

/** "25 Ocak - 5 Şubat, sınırlar durur" */
fun formatHoliday(holiday: Holiday?): String {
    if (holiday == null) return "yok"
    val from = LocalDate.parse(holiday.from)
    val to = LocalDate.parse(holiday.to)
    val dates = if (from == to) formatDate(from) else "${formatDate(from)} - ${formatDate(to)}"
    return "$dates, ${if (holiday.limitsOff) "süre ve saat kuralları durur" else "süreler ${formatMinutes(holiday.extraMinutes)} uzar"}"
}
