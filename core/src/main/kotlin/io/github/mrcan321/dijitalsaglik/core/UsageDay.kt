package io.github.mrcan321.dijitalsaglik.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Sıfırlama saatinden sıfırlama saatine süren gün. Sıfırlama 04.00 ise cumartesi 01.30,
 * cuma gününe sayılır ve cumanın süreleri geçerlidir.
 */
data class UsageDay(val date: LocalDate, val start: Instant, val end: Instant) {
    val key: String get() = date.toString()
    val dayOfWeek: DayOfWeek get() = date.dayOfWeek
    operator fun contains(instant: Instant) = instant >= start && instant < end

    companion object {
        fun at(now: Instant, resetMinute: Int, zone: ZoneId): UsageDay {
            val today = now.atZone(zone).toLocalDate()
            // Yaz saati geçişlerinde bir gün 23 veya 25 saat sürebilir; o yüzden sınırlar takvimden hesaplanır.
            val date = if (now < boundary(today, resetMinute, zone)) today.minusDays(1) else today
            return UsageDay(date, boundary(date, resetMinute, zone), boundary(date.plusDays(1), resetMinute, zone))
        }

        private fun boundary(date: LocalDate, resetMinute: Int, zone: ZoneId): Instant =
            date.atTime(resetMinute / 60, resetMinute % 60).atZone(zone).toInstant()
    }
}
