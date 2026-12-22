package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant

/**
 * Uygulamadan çıkıp bu süre içinde dönmek yeni açma sayılmaz. Yoksa izin penceresi, paylaşma ekranı veya
 * bir bildirime bakıp dönmek sayıyı şişirirdi.
 */
const val SAME_OPENING_MILLIS = 30_000L

/** Uygulamaların ekrana geldiği anlar, eskiden yeniye. */
fun Iterable<UsageInterval>.openings(): Map<String, List<Long>> =
    groupBy { it.packageName }.mapValues { (_, intervals) ->
        var lastEnd: Long? = null
        buildList {
            for (interval in intervals.sortedBy { it.startMillis }) {
                if (lastEnd.let { it == null || interval.startMillis - it > SAME_OPENING_MILLIS }) add(interval.startMillis)
                lastEnd = maxOf(lastEnd ?: Long.MIN_VALUE, interval.endMillis)
            }
        }
    }

/** Yöneticinin verdiği ek açma hakkı. */
data class ExtraOpenings(val packageName: String, val count: Int, val grantedAtMillis: Long)

fun List<SupervisionRequest>.extraOpeningsFor(day: UsageDay): List<ExtraOpenings> = mapNotNull { request ->
    val at = request.decidedAtMillis
    val count = request.grantedOpenings
    val pkg = request.target?.takeIf { it.type == TargetType.APP }?.id
    if (request.kind != RequestKind.EXTRA_OPENINGS || request.status != RequestStatus.APPROVED) return@mapNotNull null
    if (pkg == null || at == null || count == null || count <= 0 || Instant.ofEpochMilli(at) !in day) return@mapNotNull null
    ExtraOpenings(pkg, count, at)
}

/** Bir uygulamanın bugünkü açma sayısı ve hakkı. */
data class OpeningCount(
    val used: Int,
    val allowed: Int,
    /** Şu anki açmanın bittiği an. Uygulama ekrandaysa veya yeni çıkıldıysa doludur, yoksa `null`. */
    val currentUntilMillis: Long?,
) {
    /** Son açma hakkıyla girilen uygulama, çıkılana kadar açık kalır. */
    val exhausted: Boolean
        get() = allowed == 0 || used > allowed || (used == allowed && currentUntilMillis == null)
}

internal fun countOpenings(
    packageName: String,
    limit: Int,
    today: List<UsageInterval>,
    dayStartMillis: Long,
    nowMillis: Long,
    extras: List<ExtraOpenings>,
): OpeningCount {
    val own = today.filter { it.packageName == packageName }
    // Gün değişirken zaten açık olan uygulama yeni günün hakkından düşmez.
    val opened = own.openings()[packageName].orEmpty().filter { it > dayStartMillis }
    val allowed = extras.filter { it.packageName == packageName }.sortedBy { it.grantedAtMillis }
        // Sınır sonradan düşürülmüş olabilir; verilen hak her durumda o andan sonrası için geçerlidir.
        .fold(limit) { allowed, extra -> maxOf(allowed, opened.count { it <= extra.grantedAtMillis }) + extra.count }
    val until = own.maxOfOrNull { it.endMillis }?.plus(SAME_OPENING_MILLIS)?.takeIf { nowMillis <= it }
    return OpeningCount(opened.size, allowed, until)
}
