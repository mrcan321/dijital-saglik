package io.github.mrcan321.dijitalsaglik.device

import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.ClockReading
import io.github.mrcan321.dijitalsaglik.core.Evaluation

/**
 * Kuralların telefona uygulandığı katman. Kuralları [Supervisor] hesaplar, burada yalnızca uygulanırlar.
 * Aile sürümündeki karşılığı src/aile'dedir ve Device Owner yetkisini kullanır. Play sürümündeki src/play'dedir
 * ve erişilebilirlik iznini kullanır.
 */
interface Protection {
    /** Denetimin başlaması için telefonda gereken her şey hazır mı? */
    val isReady: Boolean

    /** Yetki geri gelmeyecek biçimde kalktı mı? Kurallar o zaman biter ve yöneticiye haber gider. */
    val isLost: Boolean

    /** Kapalı uygulamaları kilitleme izni açık mı? `null`: kişinin kapatabileceği bir izin değil. */
    val lockWorks: Boolean?

    /** Konum izni açık mı? `null`: kişinin kapatabileceği bir izin değil. */
    val locationWorks: Boolean?

    /** Saatin o anki hali. `null`: kişi saati değiştiremez, izlemeye gerek yok. */
    fun readClock(): ClockReading?

    /** Telefonda kuralların işlemediği ikinci bir alan var mı? `null`: kişi böyle bir alan açamaz. */
    val hasOtherProfile: Boolean?

    /** Bildirim sessizliği ve renksiz ekran. */
    val modes: QuietModes

    /** Yöneticinin istediği internet kesintisi gerçekten uygulanıyor mu? */
    val internetCut: Boolean

    /** Yetişkin filtresi gerçekten uygulanıyor mu? `null`: istenmiyor. */
    val filterWorks: Boolean?

    /** Denetim başladı veya uygulama güncellendi. */
    fun start()

    /**
     * Hesabın sonucunu telefona uygular.
     * @return ekrandaysa yerine kilit ekranı gösterilecek uygulamalar
     */
    fun enforce(evaluation: Evaluation, entries: List<AppEntry>, appsChanged: Boolean, nowMillis: Long): Set<String>

    /** Kapalı uygulamanın yerine kilit ekranını gösterir. Paket adı boşsa telefonun tamamı kilitlidir. */
    fun showLockScreen(packageName: String)

    /** Denetim yok veya bitti: bir sonraki [enforce] sıfırdan başlar. */
    fun forget()

    /** Bütün kısıtlamaları ve yetkiyi kaldırır. */
    fun release()

    /** Bizim gizlediklerimiz. Android bunları listelemez ama telefondadırlar. */
    fun hiddenPackages(): Set<String>

    // --- Uygulamanın kendi izinleri. Play sürümünde bunları kişi verir, o yüzden orada bir şey yapmazlar. ---

    /** Konum açıkken kişi telefonun konumunu kapatamaz. */
    fun setLocationForced(on: Boolean)

    /** Artık gerekmeyen konum iznini bırakır. */
    fun dropLocationPermission()

    /** Denetim bitti: hiçbir izne gerek kalmadı. */
    fun dropAllPermissions()

    /** Acil durum SMS'i ve SIM uyarısı için. */
    fun setPhonePermissions(sms: Boolean, sim: Boolean)

    /** Yürüyerek süre kazanma için adım sayacı. */
    fun setStepPermission(on: Boolean)
}
