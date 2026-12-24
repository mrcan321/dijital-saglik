package io.github.mrcan321.dijitalsaglik.core

/**
 * Telefonun sunucuya ne sıklıkta yazacağı. Firebase'in ücretsiz planı bütün telefonlara birlikte günde 20.000 yazma
 * verir; bu yüzden değişmeyen bilgi seyrek gönderilir. Bir telefonun günlük toplamını `TrafficTest` hesaplar.
 *
 * Telefonun saati geri alınırsa beklenmez, hemen gönderilir.
 */
object Traffic {
    /** Değişen bilgi en çok bu sıklıkta gider. */
    const val ACTIVE_MILLIS = 5 * MILLIS_PER_MINUTE

    /** Değişmeyen bilgi, telefonun hâlâ ulaşılabildiğini göstermek için bu sıklıkta yinelenir. */
    const val IDLE_MILLIS = 15 * MILLIS_PER_MINUTE

    /** Aynı kişinin diğer cihazı, bu cihazda geçen süreyi buradan öğrenir. */
    const val SHARED_MILLIS = MILLIS_PER_MINUTE

    const val LOCATION_MILLIS = 2 * MILLIS_PER_MINUTE

    fun isDue(sinceLast: Long, every: Long): Boolean = sinceLast !in 0 until every

    /** "Buradayım" bilgisi. @param changed telefonun kullanıldığı biliniyor */
    fun isStatusDue(changed: Boolean, sinceLast: Long): Boolean = isDue(sinceLast, if (changed) ACTIVE_MILLIS else IDLE_MILLIS)

    /** @param sent son gönderilen konum */
    fun isLocationDue(fix: LocationFix?, sent: LocationFix?, sinceLast: Long): Boolean =
        isDue(sinceLast, if (fix != null && fix.isNewsAfter(sent)) LOCATION_MILLIS else IDLE_MILLIS)

    private fun LocationFix.isNewsAfter(sent: LocationFix?): Boolean =
        sent == null || !isSameSpot(sent.point, sent.accuracyMeters) || accuracyMeters * 2 < sent.accuracyMeters
}
