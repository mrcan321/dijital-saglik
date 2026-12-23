package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable

val EVERY_DAY: Set<Int> = (1..7).toSet()

/**
 * Haftanın seçilen günlerinde yinelenen saat aralığı. [days] aralığın **başladığı** günlerdir (1 = Pazartesi).
 * Bitiş başlangıçtan küçük veya ona eşitse aralık ertesi güne sarkar.
 */
interface Schedule {
    val days: Set<Int>
    val startMinute: Int
    val endMinute: Int
    val enabled: Boolean get() = true
}

@Serializable
data class Hours(
    override val startMinute: Int,
    override val endMinute: Int,
    override val days: Set<Int> = EVERY_DAY,
) : Schedule {
    init {
        require(startMinute in 0 until MINUTES_PER_DAY && endMinute in 0 until MINUTES_PER_DAY)
        require(days.all { it in 1..7 })
    }
}

/** Aralığın tek bir yinelenişi. [date] başladığı gündür. */
data class Occurrence(val date: LocalDate, val start: Instant, val end: Instant)

/** Aralık şu an sürüyorsa o yineleniş, değilse `null`. */
fun Schedule.current(now: Instant, zone: ZoneId): Occurrence? {
    if (!enabled) return null
    val today = now.atZone(zone).toLocalDate()
    return listOf(today.minusDays(1), today)
        .mapNotNull { occurrence(it, zone) }
        .filter { now >= it.start && now < it.end }
        .maxByOrNull { it.end }
}

/** Şu andan sonraki ilk yineleniş. Hiç günü seçilmemişse `null`. */
fun Schedule.next(now: Instant, zone: ZoneId): Occurrence? {
    if (!enabled) return null
    val today = now.atZone(zone).toLocalDate()
    return (0L..7L).firstNotNullOfOrNull { offset -> occurrence(today.plusDays(offset), zone)?.takeIf { it.start > now } }
}

fun Schedule.activeUntil(now: Instant, zone: ZoneId): Instant? = current(now, zone)?.end

fun Schedule.nextStart(now: Instant, zone: ZoneId): Instant? = next(now, zone)?.start

private fun Schedule.occurrence(date: LocalDate, zone: ZoneId): Occurrence? {
    if (date.dayOfWeek.value !in days) return null
    fun at(day: LocalDate, minute: Int) = day.atTime(minute / 60, minute % 60).atZone(zone).toInstant()
    val endDate = if (endMinute <= startMinute) date.plusDays(1) else date
    return Occurrence(date, at(date, startMinute), at(endDate, endMinute))
}

/**
 * Tatil: seçilen günler arasında kurallar silinmeden gevşer, son günden sonra kendiliğinden geri gelir.
 * Günler takvim günüdür ve ikisi de dahildir.
 */
@Serializable
data class Holiday(
    /** "2027-01-25" */
    val from: String,
    val to: String,
    /** true: süre, açma sayısı, mola ve saat kuralları işlemez. false: süreler [extraMinutes] uzar. */
    val limitsOff: Boolean = true,
    val extraMinutes: Int = 0,
) {
    init {
        require(LocalDate.parse(from) <= LocalDate.parse(to)) { "Tatilin sonu başından önce" }
        require(extraMinutes in 0..MINUTES_PER_DAY)
    }

    operator fun contains(date: LocalDate): Boolean = date >= LocalDate.parse(from) && date <= LocalDate.parse(to)
}

/** Saat kilidi başladığı güne aittir: tatilin son gecesi başlayan kilit de uygulanmaz. */
fun Policy.windowsOffOn(date: LocalDate): Boolean = holiday?.let { it.limitsOff && date in it } == true
