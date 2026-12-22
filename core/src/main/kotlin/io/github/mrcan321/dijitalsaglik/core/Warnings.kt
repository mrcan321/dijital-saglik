package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import java.time.ZoneId

sealed interface TimeWarning {
    val key: String

    /** Yöneticinin seçtiği en küçük dakika; daha dikkat çekici gösterilir. */
    val isLast: Boolean

    data class AppEnding(val packageName: String, val remainingMillis: Long, override val isLast: Boolean) : TimeWarning {
        override val key get() = "app:$packageName"
    }

    data class WindowStarting(val window: TimeWindow, val startsAt: Instant, override val isLast: Boolean) : TimeWarning {
        override val key get() = "window:${window.id}"
    }

    /** Uygulama bugünkü son açma hakkıyla açıldı; çıkınca kapanır. */
    data class LastOpening(val packageName: String) : TimeWarning {
        override val key get() = "openings:$packageName"
        override val isLast get() = false
    }
}

data class WarningResult(val warnings: List<TimeWarning>, val shown: Map<String, Int>)

/**
 * Süre bitmeden gösterilecek uyarılar. Yalnızca ekrandaki uygulamalara bakar.
 *
 * [shown], her anahtar için en son hangi dakikanın uyarısının gösterildiğini tutar. Süre uzarsa kayıt
 * silinir ve uyarı yeniden verilir.
 */
fun dueWarnings(
    now: Instant,
    zone: ZoneId,
    policy: Policy,
    evaluation: Evaluation,
    foreground: Set<String>,
    shown: Map<String, Int>,
): WarningResult {
    val next = HashMap(shown)
    val warnings = ArrayList<TimeWarning>()
    // Açma hakkı dakikayla ilgili değildir, süre uyarıları kapalıyken de söylenir.
    foreground.forEach { pkg ->
        val count = evaluation.openings[pkg] ?: return@forEach
        val warning = TimeWarning.LastOpening(pkg)
        val last = !count.exhausted && count.used == count.allowed
        if (last && shown[warning.key] != count.allowed) warnings += warning
        if (last) next[warning.key] = count.allowed else next -= warning.key
    }
    val thresholds = policy.warnMinutes.filter { it > 0 }.sorted()
    if (thresholds.isEmpty()) return WarningResult(warnings, next.filterKeys { it.startsWith("openings:") })

    fun check(key: String, remaining: Long?, create: (isLast: Boolean) -> TimeWarning) {
        val due = remaining?.takeIf { it > 0 }?.let { left -> thresholds.firstOrNull { left <= it * MILLIS_PER_MINUTE } }
        val before = shown[key]
        when {
            due == null -> next -= key
            before == null || due < before -> {
                next[key] = due
                warnings += create(due == thresholds.first())
            }
            // Ek süre geldi: 1 dakikadan yeniden 4 dakikaya çıktıysa 1 dakika uyarısı tekrar verilebilsin.
            due > before -> next[key] = due
        }
    }

    // Ekrandan çıkan uygulamanın kaydı durur; geri dönünce aynı uyarı tekrarlanmaz.
    foreground.forEach { pkg ->
        val decision = evaluation.decisions[pkg]?.takeIf { !it.blocked }
        if (decision != null) {
            check("app:$pkg", decision.remainingMillis) { TimeWarning.AppEnding(pkg, decision.remainingMillis!!, it) }
        }
    }
    if (!evaluation.limitsOff) policy.windows.forEach { window ->
        val affected = foreground.any { pkg ->
            if (window.wholePhone) {
                evaluation.decisions[pkg] != null && pkg !in evaluation.alwaysOpenPackages
            } else {
                window.groupIds.any { pkg in policy.group(it)?.packages.orEmpty() }
            }
        }
        if (!affected || evaluation.activeWindows.any { it.window.id == window.id }) return@forEach
        val start = window.nextStart(now, zone) ?: return@forEach
        check("window:${window.id}", start.toEpochMilli() - now.toEpochMilli()) { TimeWarning.WindowStarting(window, start, it) }
    }
    return WarningResult(warnings, next)
}
