package io.github.mrcan321.dijitalsaglik.core

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * İnternetsiz telefonu açan kod. İki telefon aynı gizli anahtarı bilir; yönetici kodu okur, kişi yazar.
 * Kod hem zamana hem ne yapacağına bağlıdır, yani "30 dakika ver" kodu kilidi açmaz.
 */
object OfflineCode {
    /** 0: anlık kilidi açar. Diğerleri o kadar dakika verir. */
    val ACTIONS = listOf(0, 15, 30, 60, 120)

    const val LENGTH = 6

    data class Match(val action: Int, val useKey: String)

    fun newSecret(): String = Base64.getEncoder().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

    fun create(secret: String, action: Int, nowMillis: Long): String = code(secret, action, nowMillis / STEP_MILLIS)

    /** [create] ile üretilen kodun en az geçerli kalacağı süre bu kadardır. */
    const val VALID_MINUTES = 5

    /** Saat farkına ve konuşma süresine karşı bir önceki ve bir sonraki dilim de kabul edilir. Her kod bir kez geçer. */
    fun verify(secret: String, typed: String, nowMillis: Long, used: Set<String>): Match? {
        val digits = typed.filter { it.isDigit() }
        if (digits.length != LENGTH) return null
        val step = nowMillis / STEP_MILLIS
        for (s in listOf(step, step - 1, step + 1)) {
            for (action in ACTIONS) {
                if (code(secret, action, s) == digits) return Match(action, "$s:$action").takeIf { it.useKey !in used }
            }
        }
        return null
    }

    private fun code(secret: String, action: Int, step: Long): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(Base64.getDecoder().decode(secret), "HmacSHA256"))
        val hash = mac.doFinal("$step:$action".toByteArray())
        val offset = hash.last().toInt() and 0xf
        val number = (0..3).fold(0L) { acc, i -> (acc shl 8) or (hash[offset + i].toLong() and 0xff) } and 0x7fffffff
        return (number % 1_000_000).toString().padStart(LENGTH, '0')
    }

    private const val STEP_MILLIS = VALID_MINUTES * MILLIS_PER_MINUTE
}
