package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import java.time.ZoneId

/** Değişiklik geçmişine yazılacak kayıt. [before]: kurallar değiştiyse eski hâli ([Policy.toJson]). */
data class ChangeNote(val title: String, val lines: List<String> = emptyList(), val before: String? = null)

/** Değişiklik geçmişinin bir satırı: kim, neyi, ne zaman değiştirdi. */
data class Change(
    val id: String,
    val byName: String,
    val title: String,
    val lines: List<String>,
    /** Kural değişikliklerinde kuralların önceki hâli. */
    val before: String?,
    val atMillis: Long,
)

/** Kurallar aynıysa `null`: geçmişe yazılacak bir şey yok. */
fun rulesNote(old: Policy, new: Policy, title: String = "Kurallar değişti", appLabel: (String) -> String): ChangeNote? =
    if (old == new) null else ChangeNote(title, describePolicyChanges(old, new, appLabel), old.toJson())

fun lockNote(lock: InstantLock?, zone: ZoneId): ChangeNote {
    if (lock == null) return ChangeNote("Kilit açıldı")
    val delay = (lock.startsAtMillis - lock.sentAtMillis) / MILLIS_PER_MINUTE
    return ChangeNote(
        "Telefon kilitlendi",
        listOfNotNull(
            if (delay > 0) "$delay dakika geri sayımla" else null,
            untilLine(lock.untilMillis, zone),
            lock.note.ifEmpty { null }?.let { "“$it”" },
        ),
    )
}

/** Eklenen ve kaldırılan anlık kapatmalar. Aynı uygulama için süre değiştiyse yeni kapatma yazılır. */
fun blocksNote(before: List<InstantBlock>, after: List<InstantBlock>, zone: ZoneId): ChangeNote? {
    val closed = after.filter { new -> before.none { it.id == new.id } }
    val opened = before.filter { old -> after.none { it.target == old.target } }
    return when {
        closed.isNotEmpty() -> ChangeNote("${closed.joinToString(", ") { it.label }} kapatıldı", closed.map { untilLine(it.untilMillis, zone) }.distinct())
        opened.isNotEmpty() -> ChangeNote("${opened.joinToString(", ") { it.label }} açıldı")
        else -> null
    }
}

fun internetNote(cut: InternetCut?, zone: ZoneId): ChangeNote =
    if (cut == null) ChangeNote("İnternet açıldı") else ChangeNote("İnternet durduruldu", listOf(untilLine(cut.untilMillis, zone)))

fun bonusNote(bonus: Bonus): ChangeNote = ChangeNote(
    "Ek süre verildi",
    listOfNotNull("${bonus.label}: ${formatMinutes(bonus.minutes)}", bonus.note.ifEmpty { null }?.let { "“$it”" }),
)

/** Kuralları değiştirmeyen kararlar. Değiştirenler ([rulesNote]) ne değiştiğiyle yazılır. */
fun decisionNote(request: SupervisionRequest, approved: Boolean, minutes: Int?, openings: Int?): ChangeNote {
    val answer = when {
        !approved -> "reddedildi"
        minutes != null -> "${formatMinutes(minutes)} verildi"
        openings != null -> "$openings açma verildi"
        else -> "onaylandı"
    }
    val title = when (request.kind) {
        RequestKind.EXTRA_TIME, RequestKind.EXTRA_OPENINGS -> "Ek süre isteği"
        RequestKind.RULE_PROPOSAL -> "Kural önerisi"
        RequestKind.APP_APPROVAL -> "Yeni uygulama"
        RequestKind.TASK -> "Görev"
    }
    return ChangeNote("$title $answer", listOfNotNull(request.label.ifEmpty { null }))
}

/**
 * Geçmişteki bir hâle dönülecek kurallar. O zamandan beri verilen uygulama onayları kalır;
 * yoksa çoktan kullanılan uygulamalar yeniden onaya düşerdi.
 */
fun Policy.restoredTo(before: Policy): Policy = before.copy(
    approvedApps = before.approvedApps + approvedApps,
    trialApps = before.trialApps.filterKeys { it !in approvedApps } + trialApps,
)

private fun untilLine(untilMillis: Long?, zone: ZoneId): String {
    if (untilMillis == null) return "Yeniden açılana kadar"
    val until = Instant.ofEpochMilli(untilMillis).atZone(zone)
    return "Bitiş: ${formatDate(until.toLocalDate())} ${formatClock(until.hour * 60 + until.minute)}"
}
