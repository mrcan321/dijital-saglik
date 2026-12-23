package io.github.mrcan321.dijitalsaglik.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import kotlin.math.absoluteValue

/** Özet pazar akşamı gider: hafta bitmiştir, bildirim de geceye kalmaz. */
private val DIGEST_TIME = LocalTime.of(19, 0)

/** Telefon pazar akşamı kapalıysa özet en geç çarşambaya kadar gider, sonrakine bu kadar yaklaşınca gönderilmez. */
private const val DIGEST_LATE_DAYS = 3L

private const val DIGEST_APPS = 3

/** Haftalık özetin zamanı geldiyse anlattığı haftanın son günü (pazar). Gönderilip gönderilmediğine çağıran bakar. */
fun dueDigest(now: ZonedDateTime): LocalDate? {
    val sunday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        .let { if (it == now.toLocalDate() && now.toLocalTime() < DIGEST_TIME) it.minusWeeks(1) else it }
    return sunday.takeIf { !now.toLocalDate().isAfter(it.plusDays(DIGEST_LATE_DAYS)) }
}

/** @return bildirimin metni; o hafta hiç kayıt yoksa `null` */
fun digestText(reports: List<UsageReport>, sunday: LocalDate, appLabel: (String) -> String): String? {
    // Pazar akşamı gün henüz bitmediği için, pazar "bugün" sayılıp ortalamadan çıkarılır.
    val week = summarizeActivity(reports, ActivityPeriod.WEEK, last = sunday, today = sunday)
    if (!week.hasData || week.millisPerDay == 0L) return null
    val change = week.change?.let {
        when {
            it.absoluteValue < SMALL_CHANGE -> ", geçen haftayla aynı"
            it > 0 -> ", geçen haftadan %$it fazla"
            else -> ", geçen haftadan %${-it} az"
        }
    }.orEmpty()
    val apps = week.apps.filter { it.millisPerDay >= MILLIS_PER_MINUTE }.sortedByDescending { it.millisPerDay }.take(DIGEST_APPS)
        .joinToString(", ") { "${appLabel(it.packageName)} ${formatUsed(it.millisPerDay)}" }
    return "Günde ortalama ${formatUsed(week.millisPerDay)}$change." + if (apps.isEmpty()) "" else " En çok: $apps."
}

private const val SMALL_CHANGE = 5
