package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable
import java.time.Instant

/** Yöneticinin tek dokunuşla gönderdiği kilit. [startsAtMillis] geri sayımın bittiği andır. */
@Serializable
data class InstantLock(
    val id: String,
    val sentAtMillis: Long,
    val startsAtMillis: Long,
    /** `null`: yönetici açana kadar. */
    val untilMillis: Long? = null,
    val note: String = "",
    /** Kilitleyenin adı; yönetici veya geçici vekili. */
    val by: String = "",
)

/** Tek bir uygulamanın veya grubun o anda kapatılması. */
@Serializable
data class InstantBlock(
    val id: String,
    val target: TimeTarget,
    val label: String,
    val sentAtMillis: Long,
    val untilMillis: Long? = null,
    val by: String = "",
)

@Serializable
data class RingCommand(val id: String, val sentAtMillis: Long)

/** Yöneticinin o an geçerli olan komutları. Kurallardan ([Policy]) ayrıdır ve günlük süreleri değiştirmez. */
@Serializable
data class RemoteControl(
    val lock: InstantLock? = null,
    val blocks: List<InstantBlock> = emptyList(),
    val ring: RingCommand? = null,
    /** "Şimdi nerede?" Telefon o anki yerini gönderir. */
    val locate: RingCommand? = null,
    /** Yöneticinin gördüğünü söylediği acil durum çağrısı. */
    val sosSeen: String? = null,
    val internetCut: InternetCut? = null,
)

/** Yönetici kaldırana kadar süren komutların kimlikleri. */
fun RemoteControl.commandIds(): Set<String> = setOfNotNull(lock?.id, internetCut?.id) + blocks.map { it.id }

/** Telefonda açılmış komutlar çıkarılmış hâli; bunlar sunucuda dursa da uygulanmaz. */
fun RemoteControl.without(opened: Set<String>): RemoteControl = copy(
    lock = lock?.takeIf { it.id !in opened },
    blocks = blocks.filter { it.id !in opened },
    internetCut = internetCut?.takeIf { it.id !in opened },
)

/** Kişi istemeden verilen süre. İnternetsiz açma koduyla açılan süre de böyle kaydedilir. */
@Serializable
data class Bonus(
    val id: String,
    val target: TimeTarget,
    val minutes: Int,
    val givenAtMillis: Long,
    val label: String = "",
    val note: String = "",
    val by: String = "",
)

/** Süresi geçmemiş kilit; geri sayımdaki de sayılır. */
fun InstantLock.isInForce(nowMillis: Long): Boolean = untilMillis == null || nowMillis < untilMillis

/** Hemen kilitlenen telefon, saati yöneticininkinden geri olsa bile beklemez. */
fun InstantLock.isActive(nowMillis: Long): Boolean =
    (startsAtMillis <= sentAtMillis || nowMillis >= startsAtMillis) && isInForce(nowMillis)

fun InstantBlock.isActive(nowMillis: Long): Boolean = untilMillis == null || nowMillis < untilMillis

fun List<Bonus>.bonusGrantsFor(day: UsageDay): List<Grant> =
    filter { it.minutes > 0 && Instant.ofEpochMilli(it.givenAtMillis) in day }
        .map { Grant("bonus-${it.id}", it.target, it.minutes, it.givenAtMillis, GrantSource.MANAGER) }

/** Anlık kilitte açık kalacaklar, süre dolunca açık kalanlardan ayrı bir listedir. */
fun Policy.isOpenInLock(app: AppEntry): Boolean = when (app.kind) {
    AppKind.CORE -> true
    AppKind.PHONE -> app.packageName !in lockNotOpen
    AppKind.MAPS, AppKind.BANK, AppKind.NORMAL -> app.packageName in lockOpen
}

/** Çalma komutu geç ulaştıysa telefon saatler sonra durup dururken çalmasın. */
const val RING_VALID_MILLIS = 5 * MILLIS_PER_MINUTE

/** Sıradaki "sabah" anı: gece 02.00'de basılırsa aynı günün, akşam basılırsa ertesi günün sabahı. */
fun nextClockTime(now: Instant, minuteOfDay: Int, zone: java.time.ZoneId): Instant {
    val today = now.atZone(zone).toLocalDate()
    fun at(date: java.time.LocalDate) = date.atTime(minuteOfDay / 60, minuteOfDay % 60).atZone(zone).toInstant()
    return at(today).takeIf { it > now } ?: at(today.plusDays(1))
}
