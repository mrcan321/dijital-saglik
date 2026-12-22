package io.github.mrcan321.dijitalsaglik.core

/** Kayıt gecikmesinden doğan küçük farklar kayıp sayılmaz. */
private const val TOLERANCE_MILLIS = 30_000L

/**
 * Android'in unuttuğu kullanımı geri koyar.
 *
 * Bir uygulama kaldırılınca Android onun geçmişini en geç 20 dakika içinde siler (Android 15'te denendi).
 * Yalnızca sistem kaydına bakılsaydı, süresi dolan uygulamayı silip yeniden yükleyen kişi süresini geri alırdı.
 * [remembered] bir önceki hesabın sonucudur; bir uygulamanın bugünkü süresi orada belirgin biçimde fazlaysa
 * sistem kaydı eksilmiş demektir ve hatırlanan aralıklar eklenir.
 */
fun restoreLostUsage(
    remembered: List<UsageInterval>,
    recorded: List<UsageInterval>,
    dayStartMillis: Long,
): List<UsageInterval> {
    val knownUntil = remembered.maxOfOrNull { it.endMillis } ?: return recorded
    val recordedByPackage = recorded.groupBy { it.packageName }
    val lost = remembered.mapNotNull { it.clip(dayStartMillis, knownUntil) }
        .groupBy { it.packageName }
        .filter { (pkg, before) ->
            val still = recordedByPackage[pkg].orEmpty().mapNotNull { it.clip(dayStartMillis, knownUntil) }
            before.unionMillis() - still.unionMillis() > TOLERANCE_MILLIS
        }
    if (lost.isEmpty()) return recorded
    return recorded.filter { it.packageName !in lost } +
        lost.flatMap { (pkg, before) -> (before + recordedByPackage[pkg].orEmpty()).joinOverlapping() }
}

/** Aynı uygulamanın üst üste binen aralıklarını birleştirir; liste her hesapta büyümesin diye gerekir. */
private fun List<UsageInterval>.joinOverlapping(): List<UsageInterval> {
    val joined = ArrayList<UsageInterval>()
    for (interval in sortedBy { it.startMillis }) {
        val last = joined.lastOrNull()
        if (last != null && interval.startMillis <= last.endMillis) {
            joined[joined.lastIndex] = last.copy(endMillis = maxOf(last.endMillis, interval.endMillis))
        } else {
            joined += interval
        }
    }
    return joined
}
