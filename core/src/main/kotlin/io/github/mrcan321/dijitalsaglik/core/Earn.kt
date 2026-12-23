package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
enum class EarnKind {
    /** Fotoğrafla gösterilen iş. Yönetici onaylar, gerisi kendiliğinden sayılır. */
    TASK,
    MATH,
    WORDS,
    OWN_QUESTIONS,
    STEPS,
}

/** Kelime ve anlamı veya soru ve cevabı. */
@Serializable
data class QuizItem(val question: String, val answer: String)

/** Süre kazandıran bir görev veya etkinlik. */
@Serializable
data class EarnRule(
    val id: String,
    val kind: EarnKind,
    val name: String,
    /** Bir görev, bir soru turu veya bir adım hedefi karşılığında açılan süre. */
    val minutes: Int,
    /** Kazanılan sürenin nerede geçeceği. */
    val target: TimeTarget = TimeTarget(TargetType.DEVICE),
    /** MATH ve WORDS: zorluk, 1'den başlar. WORDS için 0: yalnızca [items]. */
    val level: Int = 1,
    val stepsPerReward: Int = 2000,
    /** WORDS: yöneticinin eklediği kelimeler. OWN_QUESTIONS: sorular. */
    val items: List<QuizItem> = emptyList(),
    /** TASK: haftanın hangi günleri yapılabilir (1 = pazartesi). */
    val days: Set<Int> = ALL_DAYS,
) {
    companion object {
        val ALL_DAYS: Set<Int> = (1..7).toSet()
    }
}

@Serializable
data class EarnPolicy(
    /** Bir günde kazanılabilecek en çok süre. Kullanılmayan süre ertesi güne kalmaz. */
    val dailyCapMinutes: Int = 45,
    val rules: List<EarnRule> = emptyList(),
) {
    fun rule(id: String): EarnRule? = rules.firstOrNull { it.id == id }
}

/** Kazanılmış süre. Telefon kendisi yazar, görevlerde yöneticinin onayından üretilir. */
@Serializable
data class Earned(
    val id: String,
    val ruleId: String,
    val label: String,
    val target: TimeTarget,
    val minutes: Int,
    val atMillis: Long,
)

/** Onaylanmış görevler. Süre, görevin yapıldığı değil onaylandığı güne yazılır. */
fun List<SupervisionRequest>.earnedTasks(): List<Earned> = mapNotNull { request ->
    val minutes = request.grantedMinutes ?: return@mapNotNull null
    val decidedAt = request.decidedAtMillis ?: return@mapNotNull null
    if (request.kind != RequestKind.TASK || request.status != RequestStatus.APPROVED) return@mapNotNull null
    Earned("gorev-${request.id}", request.ruleId.orEmpty(), request.label, request.target ?: TimeTarget(TargetType.DEVICE), minutes, decidedAt)
}

/** [day] içinde kazanılan süre. Tavanı aşan kısım sayılmaz, tavana takılan kazanç kısalır. */
fun List<Earned>.within(day: UsageDay, capMinutes: Int): List<Earned> {
    var left = capMinutes
    return filter { Instant.ofEpochMilli(it.atMillis) in day }.sortedBy { it.atMillis }.mapNotNull {
        val minutes = it.minutes.coerceIn(0, left)
        left -= minutes
        if (minutes == 0) null else it.copy(minutes = minutes)
    }
}

/** Kazanılan süre, yöneticinin verdiğinden farklı olarak saat ve yer kilidini aşmaz. */
fun List<Earned>.earnedGrants(): List<Grant> = map { Grant("kazanc-${it.id}", it.target, it.minutes, it.atMillis, GrantSource.EARNED) }

/** Bir etkinliğin bugün neden yapılamadığı. */
enum class EarnBlock { CAP_REACHED, DONE_TODAY, WAITING_FOR_MANAGER, NOT_TODAY, NOT_ENOUGH_ITEMS }

/** @param earned bugün sayılan kazançlar ([within]) */
fun EarnPolicy.blockFor(rule: EarnRule, day: UsageDay, earned: List<Earned>, requests: List<SupervisionRequest>): EarnBlock? {
    if (rule.kind == EarnKind.TASK) {
        val own = requests.filter { it.kind == RequestKind.TASK && it.ruleId == rule.id }
        if (own.any { it.status == RequestStatus.PENDING }) return EarnBlock.WAITING_FOR_MANAGER
        if (own.any { it.status == RequestStatus.APPROVED && Instant.ofEpochMilli(it.createdAtMillis) in day }) return EarnBlock.DONE_TODAY
        if (day.dayOfWeek.value !in rule.days) return EarnBlock.NOT_TODAY
    } else {
        // Az sayıda sorusu olan liste ezberlenip tekrar tekrar çözülmesin.
        if (rule.kind == EarnKind.OWN_QUESTIONS && earned.count { it.ruleId == rule.id } >= (rule.items.size + QUIZ_LENGTH - 1) / QUIZ_LENGTH) {
            return if (rule.items.isEmpty()) EarnBlock.NOT_ENOUGH_ITEMS else EarnBlock.DONE_TODAY
        }
        if (rule.kind == EarnKind.WORDS && Quiz.wordsOf(rule).size < WORD_CHOICES) return EarnBlock.NOT_ENOUGH_ITEMS
    }
    return if (earned.sumOf { it.minutes } >= dailyCapMinutes) EarnBlock.CAP_REACHED else null
}

/** Telefonun adım sayacı açılıştan beri atılan adımı verir; günlük sayı farklardan toplanır. */
@Serializable
data class StepCount(val day: String = "", val steps: Int = 0, val counter: Long? = null)

fun StepCount.next(day: String, counter: Long): StepCount {
    val before = this.counter
    val added = when {
        before == null -> 0
        counter < before -> counter // telefon yeniden başlamış
        else -> counter - before
    }
    return StepCount(day, (if (day == this.day) steps else 0) + added.toInt(), counter)
}

/** Bugünkü adımlarla hak edilmiş ama henüz yazılmamış ödüller. */
fun EarnPolicy.stepRewards(count: StepCount, day: UsageDay, earned: List<Earned>, nowMillis: Long): List<Earned> {
    if (count.day != day.key) return emptyList()
    val known = earned.mapTo(HashSet()) { it.id }
    return rules.filter { it.kind == EarnKind.STEPS && it.stepsPerReward > 0 }.flatMap { rule ->
        // Tavanın ötesindeki ödülleri yazmaya gerek yok.
        val most = if (rule.minutes > 0) (dailyCapMinutes + rule.minutes - 1) / rule.minutes else 0
        (1..minOf(count.steps / rule.stepsPerReward, most))
            .map { Earned("adim-${rule.id}-${count.day}-$it", rule.id, rule.name, rule.target, rule.minutes, nowMillis) }
            .filter { it.id !in known }
    }
}
