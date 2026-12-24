package io.github.mrcan321.dijitalsaglik

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.mrcan321.dijitalsaglik.core.AppCategory
import io.github.mrcan321.dijitalsaglik.core.BatteryWatch
import io.github.mrcan321.dijitalsaglik.core.Bonus
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.Deputy
import io.github.mrcan321.dijitalsaglik.core.EarnPolicy
import io.github.mrcan321.dijitalsaglik.core.Earned
import io.github.mrcan321.dijitalsaglik.core.LocationFix
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Presence
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RoutePoint
import io.github.mrcan321.dijitalsaglik.core.Sos
import io.github.mrcan321.dijitalsaglik.core.StepCount
import io.github.mrcan321.dijitalsaglik.core.ClockWatch
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.UsageDay
import io.github.mrcan321.dijitalsaglik.core.UsageInterval
import io.github.mrcan321.dijitalsaglik.core.UsageReport
import io.github.mrcan321.dijitalsaglik.core.commandIds
import io.github.mrcan321.dijitalsaglik.core.earnedTasks
import io.github.mrcan321.dijitalsaglik.core.within
import io.github.mrcan321.dijitalsaglik.core.without
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** Telefon kimin? */
enum class PhoneRole { PARENT, CHILD }

/** Telefonda saklanan her şey. İnternet yokken kurallar buradan uygulanır. */
@Serializable
data class LocalState(
    /** Play sürümünde kurulumda seçilir. Aile sürümünde telefon iki rolü birden taşıyabildiği için kullanılmaz. */
    val role: PhoneRole? = null,
    /** Doğum yılı yetişkin olmadığını gösterdi; ebeveyn rolü bu ana kadar seçilemez. Yılın kendisi saklanmaz. */
    val parentBlockedUntil: Long = 0,

    // Denetlenen telefon
    val deviceName: String? = null,
    val managerUid: String? = null,
    val managerName: String? = null,
    /** ADB veya yönetici koruma kaldırdı. Yeniden başlatılana kadar hiçbir kural uygulanmaz. */
    val released: Boolean = false,
    /** Sunucuda duran son eşleşme kodu. */
    val pairingCode: String? = null,
    val policy: Policy = Policy(),
    /** Koruma başladığında telefonda olan uygulamalar; bunlar ayrıca onay istemez. */
    val baseline: Set<String> = emptySet(),
    /** Görülmüş uygulamaların türleri. Gün içinde kaldırılan oyunun süresi oyun grubunda kalsın diye saklanır. */
    val categories: Map<String, AppCategory> = emptyMap(),
    val requests: List<SupervisionRequest> = emptyList(),
    val consumedByGrant: Map<String, Long> = emptyMap(),
    val lastAutoGrantDay: String? = null,
    /** Yöneticinin son komutları. Telefon internetsiz yeniden başlasa da kilit sürer. */
    val control: RemoteControl = RemoteControl(),
    val deputies: List<Deputy> = emptyList(),
    /** Aynı kişinin diğer cihazları: kimlik ve ad. */
    val siblings: Map<String, String> = emptyMap(),
    /** Diğer cihazların son raporları. İnternetsizken de bilinen kadarı süreye sayılır. */
    val siblingReports: Map<String, List<UsageReport>> = emptyMap(),
    /** Kodla açılmış kilit ve denetim kalkarken geçerli olan komutlar; sunucuda dursalar da artık uygulanmazlar. */
    val openedIds: Set<String> = emptySet(),
    val lastRingId: String? = null,
    val bonuses: List<Bonus> = emptyList(),
    /** İnternetsiz açma koduyla açılan süreler. */
    val codeBonuses: List<Bonus> = emptyList(),
    val codeSecret: String? = null,
    val usedCodes: Set<String> = emptySet(),
    val wrongCodes: Int = 0,
    val codesBlockedUntil: Long = 0,
    /** Kilitli ayarlar açma koduyla bu ana kadar açıldı. */
    val settingsOpenUntil: Long = 0,
    /** Soru turları ve adımlarla kazanılan süreler. Görevler [requests] içindedir. */
    val earned: List<Earned> = emptyList(),
    val steps: StepCount = StepCount(),
    /** Kişinin okuyup kabul ettiği metnin sürümü; bkz. [CONSENT_LOCATION]. */
    val consent: Int = 0,
    /** İnternette güvende kalma hatırlatmasını okudu. */
    val safetyRead: Boolean = false,
    val presence: Presence = Presence(),
    val lastFix: LocationFix? = null,
    /** Sunucuya konum yazıldı ve henüz silinmedi. */
    val locationStored: Boolean = false,
    val answeredLocateId: String? = null,
    val sos: Sos? = null,
    /** Sunucuya ulaşmış çağrı. */
    val sosReached: String? = null,
    /** SMS'i gönderilmiş çağrı. */
    val sosSmsSent: String? = null,
    val battery: BatteryWatch = BatteryWatch(),
    /** Play sürümünde telefonun saatine güvenilebilir mi? */
    val clock: ClockWatch = ClockWatch(),
    /** Telefonda ikinci bir alan olduğu yöneticiye bildirildi. */
    val otherProfile: Boolean = false,
    /** Son bilinen SIM kartlar. `null`: henüz okunmadı. */
    val sims: Set<String>? = null,

    // Yönetici telefonu
    val isManager: Boolean = false,
    /** Geçici vekili olunan telefonlar. */
    val deputyOf: Set<String> = emptySet(),
    val ownName: String? = null,
    /** Kapalıysa istekler yaklaşık 15 dakikada bir kontrol edilir. */
    val instantNotifications: Boolean = true,
    /** Bir telefondan bu kadar saat haber gelmezse uyarı çıkar. */
    val silentAfterHours: Int = 12,
    /** Acil durum çağrısında bu telefon sessizde olsa da çalar. */
    val sosSound: Boolean = true,
    /** Bildirimi gösterilmiş istek ve olaylar. */
    val notified: Set<String> = emptySet(),
) {
    val isSupervised: Boolean get() = managerUid != null && !released

    /** Bu telefonda kurallar işleyebilir mi? */
    val canBeSupervised: Boolean get() = BuildConfig.CAN_BE_SUPERVISED && (!BuildConfig.PLAY || role == PhoneRole.CHILD)
    val activeControl: RemoteControl get() = control.without(openedIds)

    /** Konum yalnızca yönetici açtıysa ve kişi bunu kabul ettiyse okunur. */
    val sharesLocation: Boolean get() = isSupervised && policy.locationOn && consent >= CONSENT_LOCATION

    /** Çocuk kendi cümleleriyle yazabilir mi? Kapalıyken istek sebebini hazır cümlelerden seçer. */
    val writesFreely: Boolean get() = !BuildConfig.PLAY || policy.messaging

    /** Google'ın Aile politikası, çocuk ilk yazısını veya fotoğrafını göndermeden önce bu hatırlatmayı ister. */
    val mustReadSafety: Boolean get() = BuildConfig.PLAY && !safetyRead

    /** Konum artık paylaşılmıyor ama telefonda veya sunucuda eskisi duruyor. */
    val mustEraseLocation: Boolean get() = !sharesLocation && (locationStored || lastFix != null)

    /** [day] içinde kazanılan ve tavana sığan süreler. */
    fun earnedOn(day: UsageDay): List<Earned> = (earned + requests.earnedTasks()).within(day, earnRules(day).dailyCapMinutes)

    /** Kazanma kuralları. Günlük tavan kişi içindir; diğer cihazlarda kazanılan ondan düşer. */
    fun earnRules(day: UsageDay): EarnPolicy {
        val elsewhere = siblingReports.values.flatten().filter { it.day == day.key }.sumOf { report -> report.earned.sumOf { it.minutes } }
        return policy.earn.copy(dailyCapMinutes = (policy.earn.dailyCapMinutes - elsewhere).coerceAtLeast(0))
    }

    /** Telefonun şu an bulunduğu yerler. */
    val placeIds: Set<String> get() = if (sharesLocation) presence.placeIds else emptySet()

    /** Koruma kalktı. O sırada süren kilit, internet kesintisi ve kapatmalar da bitmiştir, yeniden eşleşince geri gelmemeli. */
    fun afterRelease(): LocalState = copy(
        released = true, openedIds = control.commandIds(), presence = Presence(), lastFix = null, sos = null,
        deputies = emptyList(), siblings = emptyMap(), siblingReports = emptyMap(),
    )

    companion object {
        /** Eşleşme metninin konumu da anlatan sürümü. Eski sürümü kabul edenlerde konum yeni bir onay bekler. */
        const val CONSENT_LOCATION = 2
    }
}

@Serializable
data class DayRoute(val day: String, val points: List<RoutePoint>)

class LocalStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "durum.json"))
    private val _state = MutableStateFlow(read())
    val state: StateFlow<LocalState> = _state.asStateFlow()
    val value: LocalState get() = _state.value

    /** Bugünkü kullanımın kopyası. Neden gerektiği: restoreLostUsage. */
    private val usageFile = AtomicFile(File(context.filesDir, "kullanim.json"))
    private val usageSerializer = ListSerializer(UsageInterval.serializer())

    fun readUsage(): List<UsageInterval> = try {
        CoreJson.decodeFromString(usageSerializer, usageFile.readFully().decodeToString())
    } catch (_: java.io.FileNotFoundException) {
        emptyList()
    } catch (e: Exception) {
        Log.e(TAG, "Kullanım kaydı okunamadı", e)
        emptyList()
    }

    fun writeUsage(usage: List<UsageInterval>) = write(usageFile, CoreJson.encodeToString(usageSerializer, usage))

    private val routeFile = AtomicFile(File(context.filesDir, "rota.json"))

    /** Bugünkü rota. */
    fun readRoute(): DayRoute? = try {
        CoreJson.decodeFromString(DayRoute.serializer(), routeFile.readFully().decodeToString())
    } catch (_: java.io.FileNotFoundException) {
        null
    } catch (e: Exception) {
        Log.e(TAG, "Rota okunamadı", e)
        null
    }

    fun writeRoute(route: DayRoute?) =
        if (route == null) routeFile.delete() else write(routeFile, CoreJson.encodeToString(DayRoute.serializer(), route))

    @Synchronized
    fun update(change: (LocalState) -> LocalState) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        write(file, CoreJson.encodeToString(LocalState.serializer(), next))
    }

    /** Aynı bildirimi iki kez göstermemek için: [id] ilk kez geliyorsa [action] çalışır. */
    fun once(id: String, action: () -> Unit) {
        if (id in value.notified) return
        action()
        update { it.copy(notified = (it.notified + id).toList().takeLast(NOTIFIED_MEMORY).toSet()) }
    }

    private fun write(target: AtomicFile, text: String) {
        val stream = target.startWrite()
        try {
            stream.write(text.toByteArray())
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            Log.e(TAG, "${target.baseFile.name} yazılamadı", e)
        }
    }

    private fun read(): LocalState = try {
        CoreJson.decodeFromString(LocalState.serializer(), file.readFully().decodeToString())
    } catch (_: java.io.FileNotFoundException) {
        LocalState()
    } catch (e: Exception) {
        Log.e(TAG, "Durum okunamadı, baştan başlanıyor", e)
        LocalState()
    }

    private companion object {
        const val NOTIFIED_MEMORY = 500
    }
}
