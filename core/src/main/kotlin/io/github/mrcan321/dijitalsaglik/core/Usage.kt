package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable

enum class UsageEventType {
    RESUMED,
    PAUSED,
    STOPPED,
    SCREEN_OFF,
    SHUTDOWN,
    STARTUP,
    UNLOCKED,
}

data class UsageEvent(
    val timeMillis: Long,
    val type: UsageEventType,
    val packageName: String? = null,
    val activity: String? = null,
)

@Serializable
data class UsageInterval(val packageName: String, val startMillis: Long, val endMillis: Long)

/**
 * Android'in ham olaylarından "hangi uygulama ne zaman ekrandaydı" bilgisini çıkarır.
 *
 * Aynı anda birden çok uygulama ekranda olabilir (bölünmüş ekran). Uygulama ve grup süreleri ayrı ayrı,
 * toplam süre ise [unionMillis] ile, aynı dakikayı iki kez saymadan hesaplanır.
 */
class UsageTracker(private val homePackages: Set<String> = emptySet()) {
    private class ActivityState(var resumed: Int = 0, var pausedNotStopped: Int = 0)

    private val activities = HashMap<String, HashMap<String, ActivityState>>()
    private val openSince = LinkedHashMap<String, Long>()
    private val closed = ArrayList<UsageInterval>()
    private val unlocks = ArrayList<Long>()

    var lastEventMillis: Long = Long.MIN_VALUE
        private set

    val foreground: Set<String> get() = openSince.keys.toSet()

    fun add(event: UsageEvent) {
        val pkg = event.packageName
        when (event.type) {
            UsageEventType.RESUMED -> if (pkg != null) {
                // Ana ekrana dönüldüyse başka uygulama ekranda kalamaz. Çöken bir uygulama PAUSED
                // göndermeyebilir; bu satır onun süresinin sonsuza dek işlemesini önler.
                if (pkg in homePackages) (openSince.keys - pkg).toList().forEach { close(it, event.timeMillis) }
                state(pkg, event.activity).resumed = 1
                openSince.putIfAbsent(pkg, event.timeMillis)
            }

            UsageEventType.PAUSED -> if (pkg != null) {
                val state = state(pkg, event.activity)
                if (state.resumed > 0) {
                    state.resumed = 0
                    state.pausedNotStopped++
                }
                closeIfIdle(pkg, event.timeMillis)
            }

            UsageEventType.STOPPED -> if (pkg != null) {
                // Aynı ekranın ikinci kopyası açılırken sıra "PAUSED(1) RESUMED(2) STOPPED(1)" olur.
                // STOPPED birinciye aittir, ikinciyi kapatmamalı. PAUSED'sız STOPPED ise çökmedir.
                val state = state(pkg, event.activity)
                if (state.pausedNotStopped > 0) state.pausedNotStopped-- else state.resumed = 0
                closeIfIdle(pkg, event.timeMillis)
            }

            UsageEventType.SCREEN_OFF, UsageEventType.SHUTDOWN -> closeAll(event.timeMillis)

            UsageEventType.UNLOCKED -> unlocks += event.timeMillis

            // Pil bitmesi gibi ani kapanmada SHUTDOWN gelmez; telefonun kapalı olduğu süre sayılmamalı.
            UsageEventType.STARTUP -> closeAll(lastEventMillis.coerceAtMost(event.timeMillis))
        }
        lastEventMillis = maxOf(lastEventMillis, event.timeMillis)
    }

    /** [from] ile [to] arasına kırpılmış aralıklar. Hâlâ ekranda olanlar [to] anında bitmiş sayılır. */
    fun intervals(from: Long, to: Long): List<UsageInterval> =
        (closed.asSequence() + openSince.asSequence().map { (pkg, since) -> UsageInterval(pkg, since, to) })
            .mapNotNull { it.clip(from, to) }
            .toList()

    /** Telefonun kilidi [from] anından beri kaç kez açıldı. */
    fun unlocksSince(from: Long): Int = unlocks.count { it >= from }

    /** Artık gerekmeyen eski kayıtları bellekten atar. */
    fun forgetBefore(millis: Long) {
        closed.removeAll { it.endMillis <= millis }
        unlocks.removeAll { it < millis }
    }

    private fun state(pkg: String, activity: String?) =
        activities.getOrPut(pkg) { HashMap() }.getOrPut(activity.orEmpty()) { ActivityState() }

    private fun closeIfIdle(pkg: String, at: Long) {
        if (activities[pkg].orEmpty().values.none { it.resumed > 0 }) finishInterval(pkg, at)
    }

    private fun close(pkg: String, at: Long) {
        activities.remove(pkg)
        finishInterval(pkg, at)
    }

    private fun closeAll(at: Long) {
        openSince.keys.toList().forEach { finishInterval(it, at) }
        activities.clear()
    }

    private fun finishInterval(pkg: String, at: Long) {
        val since = openSince.remove(pkg) ?: return
        if (at > since) closed += UsageInterval(pkg, since, at)
    }
}

fun UsageInterval.clip(from: Long, to: Long): UsageInterval? {
    val start = maxOf(startMillis, from)
    val end = minOf(endMillis, to)
    return if (end > start) copy(startMillis = start, endMillis = end) else null
}

/** Üst üste binen aralıkları bir kez sayarak toplam süre. */
fun Iterable<UsageInterval>.unionMillis(): Long {
    var total = 0L
    var coveredUntil = Long.MIN_VALUE
    for (interval in sortedBy { it.startMillis }) {
        val start = maxOf(interval.startMillis, coveredUntil)
        if (interval.endMillis > start) {
            total += interval.endMillis - start
            coveredUntil = interval.endMillis
        }
    }
    return total
}

fun Iterable<UsageInterval>.millisByPackage(): Map<String, Long> =
    groupBy { it.packageName }.mapValues { (_, intervals) -> intervals.unionMillis() }
