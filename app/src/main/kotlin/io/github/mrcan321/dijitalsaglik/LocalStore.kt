package io.github.mrcan321.dijitalsaglik

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.UsageInterval
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Telefonda saklanan her şey. İnternet yokken kurallar buradan uygulanır. */
@Serializable
data class LocalState(
    // Denetlenen telefon
    val deviceName: String? = null,
    val managerUid: String? = null,
    val managerName: String? = null,
    /** ADB veya yönetici koruma kaldırdı. Yeniden başlatılana kadar hiçbir kural uygulanmaz. */
    val released: Boolean = false,
    val policy: Policy = Policy(),
    /** Koruma başladığında telefonda olan uygulamalar; bunlar ayrıca onay istemez. */
    val baseline: Set<String> = emptySet(),
    val requests: List<SupervisionRequest> = emptyList(),
    val consumedByGrant: Map<String, Long> = emptyMap(),
    val lastAutoGrantDay: String? = null,

    // Yönetici telefonu
    val isManager: Boolean = false,
    val ownName: String? = null,
    /** Kapalıysa istekler yaklaşık 15 dakikada bir kontrol edilir. */
    val instantNotifications: Boolean = true,
    /** Bir telefondan bu kadar saat haber gelmezse uyarı çıkar. */
    val silentAfterHours: Int = 12,
    /** Bildirimi gösterilmiş istek ve olaylar. */
    val notified: Set<String> = emptySet(),
) {
    val isSupervised: Boolean get() = managerUid != null && !released
}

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

    @Synchronized
    fun update(change: (LocalState) -> LocalState) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        write(file, CoreJson.encodeToString(LocalState.serializer(), next))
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
}
