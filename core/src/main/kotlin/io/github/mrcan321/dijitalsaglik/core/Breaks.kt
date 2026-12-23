package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable

/** Aralıksız [afterMinutes] dakika kullanımdan sonra [minutes] dakika mola. */
@Serializable
data class BreakRule(val afterMinutes: Int = 45, val minutes: Int = 5) {
    init {
        require(afterMinutes in 1..MINUTES_PER_DAY && minutes in 1..MINUTES_PER_DAY)
    }
}

data class BreakState(
    /** Son moladan beri biriken kullanım. */
    val usedMillis: Long,
    /** Mola sürüyorsa biteceği an. */
    val untilMillis: Long?,
)

/**
 * Mola durumu saklanmaz, her seferinde bugünkü kullanımdan hesaplanır; uygulama yeniden başlasa da aynı sonuç çıkar.
 *
 * Mola kadar süren her ara molanın yerine geçer. Daha kısa aralar kullanıma sayılmaz ama birikeni de sıfırlamaz;
 * yoksa ekranı birkaç saniye kapatmak molayı ertelerdi.
 */
fun BreakRule.stateAt(usage: Iterable<UsageInterval>, nowMillis: Long): BreakState {
    val limit = afterMinutes * MILLIS_PER_MINUTE
    val rest = minutes * MILLIS_PER_MINUTE
    var streak = 0L
    var lastEnd = Long.MIN_VALUE
    for (interval in usage.sortedBy { it.startMillis }) {
        var start = maxOf(interval.startMillis, lastEnd)
        val end = minOf(interval.endMillis, nowMillis)
        if (lastEnd != Long.MIN_VALUE && start - lastEnd >= rest) streak = 0
        while (end > start) {
            val left = limit - streak
            if (end - start >= left) {
                // Mola sırasındaki kullanım (örneğin kilit gecikmesi) yeni birikime girmez.
                lastEnd = start + left + rest
                start = lastEnd
                streak = 0
            } else {
                streak += end - start
                lastEnd = end
                start = end
            }
        }
    }
    return when {
        lastEnd > nowMillis -> BreakState(0, lastEnd)
        lastEnd != Long.MIN_VALUE && nowMillis - lastEnd >= rest -> BreakState(0, null)
        else -> BreakState(streak, null)
    }
}
