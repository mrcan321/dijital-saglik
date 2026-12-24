package io.github.mrcan321.dijitalsaglik.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.GuardService
import io.github.mrcan321.dijitalsaglik.cloud.CodeUse
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.cloud.ManagerWatcher
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_DAY
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.approve
import io.github.mrcan321.dijitalsaglik.core.describe
import io.github.mrcan321.dijitalsaglik.core.describeEarnRule
import io.github.mrcan321.dijitalsaglik.core.describePhoneRules
import io.github.mrcan321.dijitalsaglik.core.describePlace
import io.github.mrcan321.dijitalsaglik.core.describePolicyChanges
import io.github.mrcan321.dijitalsaglik.core.describeWindowEffect
import io.github.mrcan321.dijitalsaglik.core.formatAppHours
import io.github.mrcan321.dijitalsaglik.core.formatHours
import io.github.mrcan321.dijitalsaglik.core.formatLimit
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.formatOpeningLimit
import io.github.mrcan321.dijitalsaglik.core.isActive
import io.github.mrcan321.dijitalsaglik.core.isExtra
import io.github.mrcan321.dijitalsaglik.core.power
import io.github.mrcan321.dijitalsaglik.core.tryUntil
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Geri yığınındaki ekranların son verileri; ekran kapanınca silinir. */
internal val LocalScreenMemory = staticCompositionLocalOf<MutableMap<Any, Any?>> { error("KeepingState dışında") }

/**
 * Firestore dinleyicisini ekran açıkken tutar. İlk cevap gelene kadar `null` döner, [keys] değişince yeniden `null` olur.
 * Ekrana geri dönülünce son veriyle başlar; yoksa liste kısa bir an boş kalır ve kaydırma başa dönerdi.
 * @param name verinin adı; aynı ekranda iki farklı veri aynı adı kullanmamalı
 */
@Composable
internal fun <T> cloudState(app: App, name: String, vararg keys: Any, source: (uid: String) -> Flow<T>): T? {
    val memory = LocalScreenMemory.current
    val slot = listOf(name, *keys)
    @Suppress("UNCHECKED_CAST")
    val known = memory[slot] as T?
    val value by produceState(known, *keys) {
        // Önceki seçimin verisi yeni seçimin altında görünmesin.
        value = known
        while (app.cloud.available) {
            try {
                source(app.cloud.signIn()).collect {
                    memory[slot] = it
                    value = it
                }
                // Dinleyiciler kendiliğinden bitmez. Boş bir akış bitince yeniden başlatmak ana iş parçacığını kilitlerdi.
                return@produceState
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                kotlinx.coroutines.delay(5_000)
            }
        }
    }
    return value
}

/** Kişinin yönettiği ve geçici vekili olduğu telefonlar. Süresi dolan vekillik sunucudan haber beklemeden düşer. */
@Composable
internal fun visibleDevices(app: App): List<DeviceDoc>? {
    val devices = cloudState(app, "telefonlar") { app.managerWatcher.devices(it) }
    val now by produceState(System.currentTimeMillis(), devices) {
        while (true) {
            value = System.currentTimeMillis()
            val next = devices.orEmpty().mapNotNull { it.access.untilMillis }.filter { it > value }.minOrNull() ?: break
            kotlinx.coroutines.delay(next - value + 500)
        }
    }
    return devices?.filter { device -> device.access.untilMillis.let { it == null || it > now } }
}

@Composable
internal fun visibleDevice(app: App, id: String): DeviceDoc? = visibleDevices(app)?.firstOrNull { it.id == id }

@Composable
fun ManagedScreen(app: App, nav: Navigator) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val devices = if (state.isManager) visibleDevices(app) else emptyList()
    val ids = devices.orEmpty().map { it.id }
    val controls = cloudState(app, "komutlar", ids) {
        combine(ids.map { id -> app.cloud.control(id) }) { all -> ids.zip(all).toMap() }
    }.orEmpty()

    Page(
        "Yönettiklerim",
        actions = { IconButton(onClick = { nav.open(Screen.AddDevice) }) { Icon(Icons.Default.Add, "Telefon ekle") } },
        bottomBar = { RoleBar(nav) },
    ) {
        if (!app.cloud.available) item { ErrorText("Firebase ayarı yok. google-services.json eklenip uygulama yeniden derlenmeli.") }
        if (state.isManager) item { DeliveryCard("İstekleri göremezsin.") }
        when {
            devices == null -> item { LoadingNote() }
            devices.isEmpty() -> item {
                Section("Henüz telefon yok") {
                    Text("Kurallarını belirleyeceğin telefonda Dijital Sağlık'ı aç, orada çıkan kodu buraya ekle.")
                    Button(onClick = { nav.open(Screen.AddDevice) }) { Text("Telefon ekle") }
                    if (!state.isManager) ChangeRoleLink("Bu, denetlenecek telefon", app)
                }
            }
            else -> {
                // Aynı kişinin cihazları tek kartta durur, kilit hepsine birden gider.
                val people = devices.groupBy { it.rulesGroup.min() }
                val lockable = people.values.mapNotNull { own -> own.filter { it.protection == "active" && it.can(Power.LOCK) }.ifEmpty { null } }
                if (lockable.size > 1) item { EveryoneSection(app, lockable, controls) }
                people.forEach { (id, own) ->
                    item(key = id) {
                        // Acil durum kartı da bu öğede durur, araları sayfadaki kartlar kadar açılır.
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { PersonCard(app, nav, own, controls, state.silentAfterHours) }
                    }
                }
            }
        }
        if (BuildConfig.PLAY) item { PrivacyLink() }
        if (state.isManager) {
            item {
                Section("Bildirimler") {
                    SwitchRow(
                        "İstekler hemen gelsin",
                        state.instantNotifications,
                        detail = "Açıkken kalıcı bir bildirim durur. Kapalıyken yaklaşık 15 dakikada bir bakılır.",
                    ) { on ->
                        app.store.update { it.copy(instantNotifications = on) }
                        GuardService.startIfNeeded(app)
                    }
                    SwitchRow(
                        "Acil durumda yüksek sesle çal",
                        state.sosSound,
                        detail = "Bu telefon sessizdeyken de çalar. İstekler hemen gelmiyorsa çağrı 15 dakika gecikebilir.",
                    ) { on -> app.store.update { it.copy(sosSound = on) } }
                    Text("Telefondan bu kadar süre haber gelmezse uyar:")
                    MinuteChoice(state.silentAfterHours * 60, listOf(6, 12, 24, 48).map { it * 60 }) { minutes ->
                        app.store.update { it.copy(silentAfterHours = minutes / 60) }
                    }
                }
            }
        }
    }
}

/** Aynı kişinin cihazları. */
@Composable
private fun PersonCard(app: App, nav: Navigator, devices: List<DeviceDoc>, controls: Map<String, RemoteControl>, silentAfterHours: Int) {
    val action = rememberAction()
    val now = rememberNow()
    var erasing by remember { mutableStateOf<DeviceDoc?>(null) }
    val locks = devices.associate { it.id to currentLock(it, controls[it.id], now) }
    devices.filter { openSos(it, controls[it.id]) }.forEach { device ->
        SosSection(app, device, controls[device.id], onMap = { nav.open(Screen.Map(device.id)) }.takeIf { device.can(Power.LOCATION) })
    }
    Section(highlight = locks.values.any { it != null }) {
        devices.forEach { device ->
            UsageRow(device.name, "", detail = locks[device.id]?.let { lockStatus(device, it, now) } ?: statusOf(device, silentAfterHours)) {
                nav.open(Screen.Device(device.id))
            }
            if (device.access.isOwner && device.hasEnded(now)) {
                OutlinedButton(enabled = !action.busy, onClick = { erasing = device }) { Text("Kayıtları sil ve listeden çıkar") }
            }
        }
        devices.first().access.takeIf { !it.isOwner }?.let { Note("Geçici vekilsin. Bitiş: ${dateTime(it.untilMillis!!)}") }
        val target = devices.firstOrNull { it.protection == "active" && controls[it.id] != null && it.can(Power.LOCK) }
        val lock = locks.values.firstNotNullOfOrNull { it }
        when {
            target == null -> Unit
            lock == null -> LockButtons(!action.busy) { action.run { app.cloud.setLock(target, it) } }
            else -> Button(enabled = !action.busy, onClick = { action.run { app.cloud.setLock(target, null) } }) {
                Text(if (lock.isActive(now)) "Kilidi aç" else "Kilitlemekten vazgeç")
            }
        }
        ErrorText(action.error)
    }
    erasing?.let { device ->
        ConfirmDialog(
            "${device.name} silinsin mi?",
            "Kurallar, süreler, istekler, mesajlar ve konumlar sunucudan kalıcı olarak silinir. Geri alınamaz.",
            "Sil",
            { erasing = null },
        ) { action.run { app.cloud.erase(device) } }
    }
}

/**
 * Bildirimlerin gelmesini engelleyen telefon ayarları.
 * @param withoutNotifications bildirim izni kapalıyken ne olacağı
 */
@SuppressLint("BatteryLife")
@Composable
internal fun DeliveryCard(withoutNotifications: String) {
    val context = LocalContext.current
    var notifications by remember { mutableStateOf(true) }
    var battery by remember { mutableStateOf(true) }
    fun refresh() {
        notifications = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose {}
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    if (notifications && battery) return
    Section("Bildirimler gecikebilir", highlight = true) {
        if (!notifications) {
            Text("Bildirim izni kapalı. $withoutNotifications")
            Button(onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }) { Text("Bildirimlere izin ver") }
        }
        if (!battery) {
            Text("Android pil tasarrufu için uygulamayı durdurabilir.")
            if (BuildConfig.PLAY) Text("Açılan listede “Tüm uygulamalar”ı seç, Dijital Sağlık'ı bul ve pil optimizasyonunu kapat.")
            Button(onClick = {
                context.startActivity(
                    if (BuildConfig.PLAY) {
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    } else {
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
                    },
                )
            }) { Text("Arka planda çalışmasına izin ver") }
        }
    }
}

private fun statusOf(device: DeviceDoc, silentAfterHours: Int): String = when {
    device.protection == "released" -> "Koruma kaldırıldı, kurallar uygulanmıyor"
    device.protection == "setup" -> "Eşleşti, telefonun kuralları alması bekleniyor"
    ManagerWatcher.isSilent(device, silentAfterHours) -> "Haber alınamıyor. Son görülme ${device.lastSeenMillis?.let(::dateTime)}"
    device.ack.lockWorks == false -> "Erişilebilirlik izni kapatılmış, kurallar uygulanamıyor"
    !device.usageAccess -> "Kullanım erişimi kapatılmış, uygulamalar kilitli"
    device.ack.clockWorks == false -> "Telefonun saati elle ayarlanmış, uygulamalar kapalı"
    else -> "Koruma açık. Son görülme ${device.lastSeenMillis?.let(::dateTime) ?: "bilinmiyor"}"
}

@Composable
fun AddDeviceScreen(app: App, nav: Navigator) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(app.store.value.ownName.orEmpty()) }
    var code by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Page("Telefon ekle", onBack = nav::back) {
        item {
            Section {
                Text("Yöneteceğin telefonda Dijital Sağlık > Benim sürelerim ekranında çıkan kodu yaz. Geçici vekil olacaksan yöneticinin verdiği kodu yaz.")
                OutlinedTextField(
                    code,
                    { code = it.uppercase().take(9) },
                    label = { Text("Kod") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    name,
                    { name = it },
                    label = { Text("Karşı tarafta görünecek adın") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ErrorText(error)
                if (BuildConfig.PLAY) {
                    Text("Eşleş'e basınca, ebeveyni veya yasal velisi olarak, çocuğunun kullanım sürelerinin ve yüklü uygulamalarının toplanıp sana gösterilmesine izin verirsin. Konum ve mesajlaşma, sen ayrıca açana kadar kapalıdır.")
                    PrivacyLink()
                }
                Button(
                    enabled = !busy && code.isNotBlank() && name.isNotBlank(),
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                val used = app.cloud.useCode(code, name.trim())
                                val joined = (used as? CodeUse.Deputized)?.deviceIds.orEmpty()
                                app.store.update { it.copy(isManager = true, ownName = name.trim(), deputyOf = it.deputyOf + joined) }
                                GuardService.startIfNeeded(app)
                                nav.root(Screen.Managed)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = userMessage(e)
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text("Eşleş") }
            }
        }
    }
}

enum class DeviceTab(val title: String, vararg val powers: Power) {
    CONTROL("Kontrol"),
    USAGE("Özet", Power.REPORTS),
    REQUESTS("İstekler", Power.REQUESTS, Power.RULES),
    RULES("Kurallar", Power.RULES),
}

private fun DeviceDoc.shows(tab: DeviceTab) = tab.powers.isEmpty() || tab.powers.any(::can)

@Composable
fun DeviceScreen(app: App, nav: Navigator, deviceId: String, initialTab: DeviceTab) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val devices = visibleDevices(app)
    val device = devices?.firstOrNull { it.id == deviceId }
    if (devices != null && device == null) {
        Page("Telefon", onBack = nav::back) {
            item { Section("Bu telefona erişimin yok") { Text("Listeden çıkarılmış ya da geçici vekilliğin bitmiş olabilir.") } }
        }
        return
    }
    val group = device?.rulesGroup ?: listOf(deviceId)
    val tabs = DeviceTab.entries.filter { device == null || device.shows(it) }
    val apps = cloudState(app, "uygulamalar", group) { app.cloud.apps(group) }.orEmpty()
    val requests = if (device?.shows(DeviceTab.REQUESTS) == true) cloudState(app, "istekler", deviceId) { app.cloud.requests(deviceId) }.orEmpty() else emptyList()
    val policy = cloudState(app, "kurallar", deviceId) { app.cloud.policy(deviceId) }
    val control = cloudState(app, "komutlar", deviceId) { app.cloud.control(deviceId) }
    val labels = apps.associate { it.packageName to it.label }
    val pending = requests.filter { it.status == RequestStatus.PENDING && device?.can(it.kind.power) == true }
    var chosenTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    val tab = chosenTab.takeIf { it in tabs } ?: DeviceTab.CONTROL
    var confirmRelease by remember { mutableStateOf(false) }
    var view by rememberSaveable(stateSaver = ActivityView.Saver) { mutableStateOf(ActivityView()) }
    // Yalnızca sekme açılınca okunur; iki aylık rapor her girişte indirilmesin.
    val measured = view.device?.let(::listOf) ?: group
    val usage = if (tab == DeviceTab.USAGE && device != null) {
        cloudState(app, "kullanım", measured, view.daysNeeded) { app.cloud.usage(measured, view.daysNeeded) }
    } else {
        null
    }

    Page(device?.name ?: "Telefon", onBack = nav::back) {
        item {
            PrimaryScrollableTabRow(selectedTabIndex = tabs.indexOf(tab), edgePadding = 0.dp) {
                tabs.forEach {
                    val title = if (it == DeviceTab.REQUESTS && pending.isNotEmpty()) "${it.title} (${pending.size})" else it.title
                    Tab(tab == it, { chosenTab = it }, text = { Text(title) })
                }
            }
        }
        if (device == null) {
            item { LoadingNote() }
            return@Page
        }
        item { Note(statusOf(device, state.silentAfterHours)) }
        if (!device.access.isOwner) {
            item { Note("${device.managerName ?: "Yönetici"} adına geçici vekilsin. Bitiş: ${dateTime(device.access.untilMillis!!)}") }
        }
        when (tab) {
            DeviceTab.CONTROL -> controlTab(app, nav, device, control, policy, apps, hasOthers = devices.count { it.access.isOwner } > 1)
            DeviceTab.USAGE -> {
                deviceChoice(devices.filter { it.id in group }.associate { it.id to it.name }, view) { view = it }
                activityOverview(usage, policy, labels, view, { view = it }) { nav.open(Screen.AppActivity(deviceId, it, view)) }
            }
            DeviceTab.REQUESTS -> requestsTab(app, device, requests, policy, labels)
            DeviceTab.RULES -> {
                item { RulesSummary(policy, labels) { nav.open(Screen.EditRules(deviceId)) } }
                item { Section { SettingRow("Değişiklik geçmişi", "", detail = "Kim neyi ne zaman değiştirdi. Eski kurallara buradan dönebilirsin.") { nav.open(Screen.History(deviceId)) } } }
                if (device.protection == "active" && device.access.isOwner) {
                    item { TextButton(onClick = { confirmRelease = true }) { Text("Denetimi bitir") } }
                }
            }
        }
    }
    if (confirmRelease) {
        ConfirmDialog(
            "Denetim bitsin mi?",
            "Bu telefondaki bütün kurallar ve kısıtlamalar kalkar. Yeniden başlatmak için " +
                (if (BuildConfig.PLAY) "telefonda iznin yeniden açılıp eşleşilmesi gerekir." else "telefonun bilgisayara bağlanması gerekir."),
            "Denetimi bitir",
            { confirmRelease = false },
        ) { app.launchQuietly { requestRelease(deviceId) } }
    }
}

private fun LazyListScope.requestsTab(
    app: App,
    device: DeviceDoc,
    requests: List<SupervisionRequest>,
    policy: Policy?,
    labels: Map<String, String>,
) {
    if (requests.isEmpty()) item { Note("Henüz istek yok.") }
    val (pending, past) = requests.partition { it.status == RequestStatus.PENDING }
    pending.filter { device.can(it.kind.power) }.forEach { request ->
        item(key = request.id) { PendingRequest(app, device, request, policy, labels) }
    }
    if (past.isNotEmpty()) item { Section("Geçmiş") { past.take(20).forEach { RequestSummary(it) } } }
}

@Composable
private fun PendingRequest(app: App, device: DeviceDoc, request: SupervisionRequest, policy: Policy?, labels: Map<String, String>) {
    val scope = rememberCoroutineScope()
    var minutes by rememberSaveable(request.id) { mutableIntStateOf(request.requestedMinutes ?: 15) }
    var openings by rememberSaveable(request.id) { mutableIntStateOf(request.requestedOpenings ?: 3) }
    var trialDays by rememberSaveable(request.id) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun decide(approved: Boolean, granted: Int? = null, grantedOpenings: Int? = null, newPolicy: Policy? = null) {
        busy = true
        error = null
        scope.launch {
            try {
                app.cloud.decide(device, request, approved, granted, grantedOpenings, before = policy, newPolicy = newPolicy) { labels[it] ?: it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = userMessage(e)
            } finally {
                busy = false
            }
        }
    }

    val proposed = remember(request.proposedPolicy, policy) {
        // Öneri hazırlanırken verilmiş uygulama onayları geri alınmasın.
        request.proposedPolicy?.let { runCatching { Policy.fromJson(it) }.getOrNull() }
            ?.let { it.copy(approvedApps = policy?.approvedApps ?: it.approvedApps, trialApps = policy?.trialApps ?: it.trialApps) }
    }
    val title = when (request.kind) {
        RequestKind.EXTRA_TIME -> "${request.label} için ${formatMinutes(request.requestedMinutes ?: 0)} istiyor"
        RequestKind.EXTRA_OPENINGS -> "${request.label} için ${request.requestedOpenings ?: 0} açma daha istiyor"
        RequestKind.RULE_PROPOSAL -> "Kural değişikliği öneriyor"
        RequestKind.APP_APPROVAL -> if (request.reason.isEmpty()) "${request.label} yüklendi" else "${request.label} yeniden onay bekliyor"
        RequestKind.TASK -> "${request.label} yapıldı"
    }
    Section(title, highlight = true) {
        if (request.reason.isNotEmpty()) Text("“${request.reason}”")
        Note(
            dateTime(request.createdAtMillis) +
                if (request.autoGrantedAtMillis != null) ". Cevap gelmediği için 5 dakika açıldı." else "",
        )
        when (request.kind) {
            RequestKind.EXTRA_TIME -> {
                Text("Kaç dakika verilsin?")
                MinuteChoice(minutes) { minutes = it }
            }
            RequestKind.EXTRA_OPENINGS -> {
                Text("Kaç açma verilsin?")
                CountChoice(openings) { openings = it }
            }
            RequestKind.RULE_PROPOSAL -> {
                val changes = if (policy != null && proposed != null) describePolicyChanges(policy, proposed) { labels[it] ?: it } else emptyList()
                if (changes.isEmpty()) Note("Şu anki kurallarla arasında fark yok.")
                changes.forEach { Text("• $it") }
            }
            RequestKind.APP_APPROVAL -> {
                Text("Sen onaylayana kadar kilitli. Denemede süre bitince yeniden sorulur.")
                TrialChoice(trialDays) { trialDays = it }
            }
            RequestKind.TASK -> {
                TaskPhoto(app, device.id, request.id)
                Text("Kaç dakika kazansın?")
                MinuteChoice(minutes, (listOf(5, 10, 15, 20, 30, 45, 60) + (request.requestedMinutes ?: 10)).distinct().sorted()) { minutes = it }
                if (policy != null) Note("Günlük tavan ${formatMinutes(policy.earn.dailyCapMinutes)}. Aşan kısım eklenmez.")
            }
        }
        ErrorText(error)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = !busy && (request.kind.isExtra || request.kind == RequestKind.TASK || policy != null),
                onClick = {
                    when (request.kind) {
                        RequestKind.EXTRA_TIME, RequestKind.TASK -> decide(true, granted = minutes)
                        RequestKind.EXTRA_OPENINGS -> decide(true, grantedOpenings = openings)
                        RequestKind.RULE_PROPOSAL -> decide(true, newPolicy = proposed)
                        RequestKind.APP_APPROVAL -> decide(
                            true,
                            newPolicy = if (trialDays == 0) {
                                policy!!.approve(request.packageName!!)
                            } else {
                                policy!!.tryUntil(request.packageName!!, System.currentTimeMillis() + trialDays * MILLIS_PER_DAY)
                            },
                        )
                    }
                },
            ) {
                Text(
                    when (request.kind) {
                        RequestKind.EXTRA_TIME, RequestKind.TASK -> "${formatMinutes(minutes)} ver"
                        RequestKind.EXTRA_OPENINGS -> "$openings açma ver"
                        RequestKind.APP_APPROVAL -> if (trialDays == 0) "Onayla" else "$trialDays gün denesin"
                        else -> "Onayla"
                    },
                )
            }
            OutlinedButton(enabled = !busy, onClick = { decide(false) }) { Text("Reddet") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrialChoice(selected: Int, onSelect: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    listOf(0, 1, 3, 7).forEach { days ->
        FilterChip(days == selected, { onSelect(days) }, { Text(if (days == 0) "Süresiz" else "$days gün") })
    }
}

@Composable
private fun RulesSummary(policy: Policy?, labels: Map<String, String>, onEdit: () -> Unit) = Section("Kurallar") {
    if (policy == null) {
        LoadingNote()
        return@Section
    }
    UsageRow("Toplam", "", detail = formatLimit(policy.totalLimit))
    policy.groups.forEach { UsageRow(it.name, "", detail = formatLimit(it.limit)) }
    policy.appLimits.forEach { (pkg, limit) -> UsageRow(labels[pkg] ?: pkg, "", pkg, detail = formatLimit(limit)) }
    policy.openingLimits.forEach { (pkg, limit) -> UsageRow("${labels[pkg] ?: pkg}, açma sayısı", "", pkg, detail = formatOpeningLimit(limit)) }
    policy.appHours.forEach { (pkg, hours) -> UsageRow("${labels[pkg] ?: pkg}, açık olduğu saatler", "", pkg, detail = formatAppHours(hours)) }
    policy.windows.filter { it.enabled }.forEach {
        UsageRow("${it.name} kilidi", "", detail = "${formatHours(it)}, ${describeWindowEffect(it, policy)}")
    }
    policy.describePhoneRules().forEach { (title, detail) -> UsageRow(title, "", detail = detail) }
    policy.places.filter { it.hasRules }.forEach { place ->
        UsageRow("${place.name} bölgesinde", "", detail = describePlace(place, policy) { labels[it] ?: it })
    }
    policy.earn.rules.forEach { rule -> UsageRow("Kazanma: ${rule.name}", "", detail = describeEarnRule(rule, policy) { labels[it] ?: it }) }
    val web = policy.web.describe { labels[it] ?: it }
    if (web.isNotEmpty()) UsageRow("İnternet", "", detail = web.joinToString("\n"))
    Button(onClick = onEdit) { Text("Kuralları düzenle") }
}

@Composable
fun EditRulesScreen(app: App, nav: Navigator, deviceId: String) {
    val scope = rememberCoroutineScope()
    val device = visibleDevice(app, deviceId)
    val group = device?.rulesGroup ?: listOf(deviceId)
    val saved = cloudState(app, "kurallar", deviceId) { app.cloud.policy(deviceId) }
    val apps: List<InstalledApp> = cloudState(app, "uygulamalar", group) { app.cloud.apps(group) }.orEmpty()
    var draftJson by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var topic by rememberSaveable { mutableStateOf(RuleTopic.TIME) }
    val draft = remember(draftJson, saved) { draftJson?.let(Policy::fromJson) ?: saved }
    val changed = draft != null && draft != saved

    Page(
        "Kuralları düzenle",
        onBack = nav::back,
        actions = {
            TextButton(
                enabled = changed && !busy && device != null,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            app.cloud.changePolicy(device!!, { pkg -> apps.firstOrNull { it.packageName == pkg }?.label ?: pkg }) { draft!! }
                            nav.back()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = userMessage(e)
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text("Kaydet") }
        },
    ) {
        if (error != null) item { ErrorText(error) }
        if (device != null && device.siblings.isNotEmpty()) {
            item { Note("Bu kurallar ${device.siblings.values.joinToString(", ")} cihazında da geçerli olur.") }
        }
        if (draft == null) item { LoadingNote() } else policyEditor(draft, apps, topic, { topic = it }) { draftJson = it.toJson() }
    }
}

/** Ekrandan bağımsız tamamlanması gereken kısa yazımlar. */
private fun App.launchQuietly(action: suspend io.github.mrcan321.dijitalsaglik.cloud.Cloud.() -> Unit) {
    scope.launch {
        try {
            cloud.action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(io.github.mrcan321.dijitalsaglik.TAG, "Yazım başarısız", e)
        }
    }
}
