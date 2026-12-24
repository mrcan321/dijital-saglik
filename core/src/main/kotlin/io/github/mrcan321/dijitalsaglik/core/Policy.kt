package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DayOfWeek

/** Haftanın her günü için ayrı sınır: dakika veya açma sayısı. `null` sınırsız, `0` o gün tamamen kapalı demektir. */
@Serializable
data class WeekLimit(@SerialName("minutes") val values: List<Int?>) {
    init {
        require(values.size == 7) { "Yedi gün bekleniyor, gelen: ${values.size}" }
        require(values.all { it == null || it in 0..MINUTES_PER_DAY }) { "Sınır 0-1440 arasında olmalı" }
    }

    fun forDay(day: DayOfWeek): Int? = values[day.value - 1]

    fun with(day: DayOfWeek, value: Int?): WeekLimit =
        WeekLimit(values.toMutableList().also { it[day.value - 1] = value })

    val isUnlimited: Boolean get() = values.all { it == null }

    companion object {
        val NONE = WeekLimit(List(7) { null })
        fun everyDay(value: Int?) = WeekLimit(List(7) { value })
    }
}

@Serializable
data class AppGroup(
    val id: String,
    val name: String,
    val packages: Set<String> = emptySet(),
    val limit: WeekLimit = WeekLimit.NONE,
    /** Doluysa bu türdeki uygulamalar gruba kendiliğinden girer; bkz. [withAutoGroups]. */
    val auto: AppCategory? = null,
    /** Kendiliğinden girmesin diye yöneticinin çıkardıkları. */
    val excluded: Set<String> = emptySet(),
)

/** Saat aralığı kilidi. */
@Serializable
data class TimeWindow(
    val id: String,
    val name: String,
    override val days: Set<Int>,
    override val startMinute: Int,
    override val endMinute: Int,
    /** true: her zaman açık olanlar dışında bütün telefon. false: yalnızca [groupIds]. */
    val wholePhone: Boolean = true,
    val groupIds: Set<String> = emptySet(),
    override val enabled: Boolean = true,
    /** Kilit sürerken açık kalan uygulamaların bildirimleri de susar. Aramalar ve alarmlar çalar. */
    val quiet: Boolean = false,
    val cameraOff: Boolean = false,
) : Schedule {
    init {
        require(startMinute in 0 until MINUTES_PER_DAY && endMinute in 0 until MINUTES_PER_DAY)
        require(days.all { it in 1..7 })
    }
}

/** Yöneticinin yazdığı kuralların tamamı. Tek parça halinde kaydedilir ve gönderilir. */
@Serializable
data class Policy(
    /** Günlük sürelerin sıfırlandığı an, gece yarısından itibaren dakika. */
    val resetMinute: Int = 0,
    val totalLimit: WeekLimit = WeekLimit.NONE,
    val appLimits: Map<String, WeekLimit> = emptyMap(),
    /** Uygulamanın günde kaç kez açılabileceği. */
    val openingLimits: Map<String, WeekLimit> = emptyMap(),
    val groups: List<AppGroup> = emptyList(),
    val windows: List<TimeWindow> = emptyList(),
    /** Yöneticinin "süre dolsa da açık kalsın" dedikleri. */
    val alwaysOpen: Set<String> = emptySet(),
    /** Harita ve banka varsayılan olarak açıktır; yöneticinin bundan çıkardıkları. */
    val notAlwaysOpen: Set<String> = emptySet(),
    /** Sonradan yüklenip yöneticinin onayladıkları. */
    val approvedApps: Set<String> = emptySet(),
    /** Yöneticinin tümüyle kapattıkları. */
    val blockedApps: Set<String> = emptySet(),
    /** İstek bu kadar dakika cevapsız kalırsa günde bir kez [AUTO_GRANT_MINUTES] dakika açılır. */
    val noAnswerWaitMinutes: Int = 20,
    /** Anlık kilitte de açık kalacak uygulamalar. */
    val lockOpen: Set<String> = emptySet(),
    /** Arama, SMS ve rehber anlık kilitte varsayılan olarak açıktır; yöneticinin bundan çıkardıkları. */
    val lockNotOpen: Set<String> = emptySet(),
    /** Süre bitmeden veya saat kilidi başlamadan kaç dakika kala uyarılacağı. Boşsa uyarı yok. */
    val warnMinutes: List<Int> = listOf(5, 1),
    /** Konum yalnızca yönetici açtığında okunur. Açıkken kişi telefonun konumunu kapatamaz. */
    val locationOn: Boolean = false,
    val places: List<Place> = emptyList(),
    /** Denetlenen kişide acil durum düğmesi görünsün mü. */
    val sosButton: Boolean = false,
    /** İnternet yokken acil durum SMS'inin gideceği numara. Boşsa SMS gitmez. */
    val sosNumber: String = "",
    /** Pil bitmek üzereyken, SIM değişince ve telefon kapanınca yöneticiye haber verilir. */
    val phoneAlerts: Boolean = true,
    val web: WebPolicy = WebPolicy(),
    val earn: EarnPolicy = EarnPolicy(),
    /** Aralıksız kullanımdan sonra zorunlu mola. */
    val breaks: BreakRule? = null,
    /** Yalnızca bu saatlerde açılabilen uygulamalar. */
    val appHours: Map<String, List<Hours>> = emptyMap(),
    /** Deneme onayı verilen yeni uygulamalar ve denemenin bittiği an. */
    val trialApps: Map<String, Long> = emptyMap(),
    /** Tümüyle kapatılan uygulamalar kilitli durmak yerine ana ekrandan kaybolur. */
    val hideBlocked: Boolean = false,
    val installsBlocked: Boolean = false,
    val uninstallsBlocked: Boolean = false,
    /** Kamera her zaman kapalı. Belirli saatler için [TimeWindow.cameraOff]. */
    val cameraOff: Boolean = false,
    /** Ayarlar ve uygulama silme kapalı. Yalnızca Play sürümünde: orada izinler ayarlardan kapatılabilir. */
    val settingsLocked: Boolean = false,
    /** Çocuk serbestçe yazabilir. Yalnızca Play sürümünde sorulur; aile sürümünde yazışma her zaman açıktır. */
    val messaging: Boolean = false,
    /** Ekranın renksizleştiği saatler. */
    val grayHours: Hours? = null,
    val holiday: Holiday? = null,
) {
    init {
        require(resetMinute in 0 until MINUTES_PER_DAY)
        require(noAnswerWaitMinutes in 1..MINUTES_PER_DAY)
        require(warnMinutes.all { it in 1..MINUTES_PER_DAY })
    }

    /** Bildirim sessizliği veya renksiz ekran istenmiş; telefonda "Rahatsız Etme" erişimi gerekir. */
    val usesModes: Boolean get() = grayHours != null || windows.any { it.enabled && it.quiet }

    fun group(id: String): AppGroup? = groups.firstOrNull { it.id == id }

    fun toJson(): String = CoreJson.encodeToString(serializer(), this)

    companion object {
        fun fromJson(text: String): Policy = CoreJson.decodeFromString(serializer(), text)
    }
}

const val MINUTES_PER_DAY = 24 * 60

/** Yönetici cevap vermediğinde günde bir kez açılan süre. */
const val AUTO_GRANT_MINUTES = 5

/** Eski sürüm yeni alanları görmezden gelir; böylece iki telefon aynı anda güncellenmek zorunda kalmaz. */
val CoreJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Play sürümünde koyulamayan kurallar olmadan: yalnızca Device Owner'ın uygulayabildikleri ve Wi-Fi'ya bağlı yerler.
 * Google, çocuğun telefonundan çevredeki ağların adının gönderilmesine izin vermez.
 */
fun Policy.forPlay(): Policy = copy(
    cameraOff = false, installsBlocked = false, uninstallsBlocked = false, hideBlocked = false, sosNumber = "", web = WebPolicy(),
    windows = windows.map { it.copy(cameraOff = false) },
    places = places.filter { it.area != null }.map { it.copy(cameraOff = false, wifiNames = emptySet()) },
    earn = earn.copy(rules = earn.rules.filter { it.kind != EarnKind.STEPS }),
)
