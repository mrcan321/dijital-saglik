package io.github.mrcan321.dijitalsaglik.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.cloud.Cloud
import io.github.mrcan321.dijitalsaglik.cloud.CloudException
import io.github.mrcan321.dijitalsaglik.core.AUTO_GRANT_MINUTES
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.BlockReason
import io.github.mrcan321.dijitalsaglik.core.Evaluation
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_MINUTE
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.ROUTE_DAYS
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.core.describe
import io.github.mrcan321.dijitalsaglik.core.describePhoneRules
import io.github.mrcan321.dijitalsaglik.core.describePlace
import io.github.mrcan321.dijitalsaglik.core.describePolicyChanges
import io.github.mrcan321.dijitalsaglik.core.describeWindowEffect
import io.github.mrcan321.dijitalsaglik.core.formatAppHours
import io.github.mrcan321.dijitalsaglik.core.formatHours
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.formatRemaining
import io.github.mrcan321.dijitalsaglik.core.formatUsed
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun MyTimeScreen(app: App, nav: Navigator) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val evaluation by app.supervisor.evaluation.collectAsStateWithLifecycle()
    val apps by app.supervisor.apps.collectAsStateWithLifecycle()
    val ready by rememberLive { app.protection.isReady }
    val usageAccess by rememberLive { app.usage.hasAccess }
    val modesAccess by rememberLive { app.protection.modes.hasAccess }
    val clockAutomatic by rememberLive { app.protection.readClock()?.automatic != false }

    Page("Benim sürelerim", bottomBar = { RoleBar(nav) }) {
        when {
            !ready && !(BuildConfig.PLAY && state.isSupervised) -> {
                item { SetupCard(state) }
                if (BuildConfig.PLAY) item { ChangeRoleLink("Bu, yöneten kişinin telefonu", app) }
            }
            !state.isSupervised -> {
                if (!usageAccess) item { UsageAccessCard() }
                if (!clockAutomatic) item { ClockCard(automatic = false) }
                item { PairingCard(app, state, enabled = usageAccess && clockAutomatic) }
            }
            else -> {
                if (!ready) item { SetupCard(state) }
                if (!usageAccess) item { UsageAccessCard() }
                if (!state.clock.isTrusted) item { ClockCard(clockAutomatic) }
                item { MissingPermissions(state) }
                if (state.policy.usesModes && app.protection.modes.isSupported && !modesAccess) item { ModesAccessCard() }
                if (state.policy.locationOn && state.consent < LocalState.CONSENT_LOCATION) item { LocationConsentCard(app, state) }
                evaluation?.let { supervised(app, it, state, apps, nav) } ?: item { LoadingNote(fromServer = false) }
            }
        }
        if (BuildConfig.PLAY) item { PrivacyLink() }
    }
}

@Composable
private fun UsageAccessCard() {
    val context = LocalContext.current
    Section("Kullanım erişimi gerekli", highlight = true) {
        if (BuildConfig.PLAY) {
            Text("Dijital Sağlık, uygulama kapalıyken de hangi uygulamayı ne zaman ve ne kadar kullandığını, yüklü uygulamalarını toplar. Bunlar süreleri saymak için kullanılır ve yöneticinin telefonuna gönderilir.")
            Text("Kapalıyken yalnızca açık kalması gereken uygulamalar çalışır.")
        } else {
            Text("Süreler bu izinle ölçülür. Kapalıyken, koruma açıksa yalnızca açık kalması gereken uygulamalar çalışır.")
        }
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text(if (BuildConfig.PLAY) "Kabul ediyorum, erişimi aç" else "Erişimi aç") }
    }
}

@Composable
private fun ClockCard(automatic: Boolean) {
    val context = LocalContext.current
    Section(if (automatic) "Saat denetleniyor" else "Otomatik saat kapalı", highlight = true) {
        if (automatic) {
            Text("İnternete bağlan. Telefon saatini düzeltince, en geç birkaç dakika içinde uygulamalar açılır.")
        } else {
            Text("Süreler ve saat kilitleri telefonun saatine göre işler. Tarihin, saatin ve saat diliminin kendiliğinden ayarlanmasını aç. O zamana kadar yalnızca açık kalması gereken uygulamalar çalışır.")
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_DATE_SETTINGS)) }) { Text("Saat ayarını aç") }
        }
    }
}

@Composable
private fun ModesAccessCard() {
    val context = LocalContext.current
    Section("Rahatsız Etme erişimi gerekli", highlight = true) {
        Text("Bildirimleri susturmak ve ekranı renksizleştirmek için gerekiyor. Yöneticin bunun kapalı olduğunu görüyor.")
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }) { Text("Erişimi aç") }
    }
}

@Composable
private fun PairingCard(app: App, state: LocalState, enabled: Boolean) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(state.deviceName ?: Build.MODEL) }
    var code by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Section("Yöneticinle eşleş") {
        Text("Bu telefonun kurallarını başka biri kendi telefonundan belirleyecek. Eşleşince:")
        Text("• Hangi uygulamayı ne kadar, kaç kez ve hangi saatlerde kullandığını, yüklü uygulamalarını görür.\n• İstediği an telefonunu kilitleyebilir, ${if (BuildConfig.PLAY) "bir uygulamayı" else "bir uygulamayı veya interneti"} kapatabilir ve telefonunu çaldırabilir.\n• Konumu açarsa son yerini ve $ROUTE_DAYS günlük rotanı görür. ${if (BuildConfig.PLAY) "Konumunu kapatırsan bunu da görür" else "O zaman konumunu kapatamazsın"}.${if (BuildConfig.PLAY) "\n• Telefonun saatini elle ayarlarsan, Gizli Alan açarsan veya başka kullanıcıya geçersen haberi olur." else ""}\n• Birden çok cihazın varsa sürelerini birlikte sayabilir.\n• Yetkisini bir süreliğine başka birine verebilir. Kim olduğunu ve ne zaman biteceğini burada görürsün.\n• Yaptığı her değişikliği geçmişte görürsün.\n• Başkalarıyla mesajlarını, ekranını veya girdiğin siteleri görmez.\n• Kuralları tek başına değiştiremezsin, ama değişiklik önerebilirsin.")
        if (!app.cloud.available) {
            ErrorText("Firebase ayarı yok. google-services.json eklenip uygulama yeniden derlenmeli.")
            return@Section
        }
        OutlinedTextField(
            name,
            { name = it },
            label = { Text("Yöneticinin göreceği ad") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        code?.let {
            Text(it.chunked(4).joinToString(" "), fontSize = 34.sp, fontFamily = FontFamily.Monospace)
            Note("Bu kodu yöneticinin telefonunda Yönettiklerim > Telefon ekle ekranına yazın. ${Cloud.CODE_VALID_MINUTES} dakika geçerli.")
        }
        ErrorText(error)
        Button(
            enabled = enabled && !busy && name.isNotBlank(),
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        app.store.update { it.copy(deviceName = name.trim(), consent = LocalState.CONSENT_LOCATION) }
                        val new = app.cloud.createPairingCode(name.trim(), LocalState.CONSENT_LOCATION, app.store.value.pairingCode)
                        app.store.update { it.copy(pairingCode = new) }
                        code = new
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = userMessage(e)
                    } finally {
                        busy = false
                    }
                }
            },
        ) { Text(if (code == null) "Kabul ediyorum, kod oluştur" else "Yeni kod oluştur") }
        if (state.released && state.managerUid != null) {
            OutlinedButton(enabled = enabled && !busy, onClick = {
                busy = true
                app.scope.launch { app.supervisor.resumeProtection() }
            }) {
                Text("${state.managerName ?: "Eski yönetici"} ile devam et")
            }
        }
    }
}

@Composable
private fun LocationConsentCard(app: App, state: LocalState) = Section("Konum için onayın gerekiyor", highlight = true) {
    Text("${state.managerName ?: "Yöneticin"} konumu açtı. Kabul edersen son yerini ve $ROUTE_DAYS günlük rotanı görür${if (BuildConfig.PLAY) "" else ", konumunu kapatamazsın"}. Kabul edene kadar konumun alınmaz.")
    Button(onClick = { app.supervisor.acceptLocation() }) { Text("Kabul ediyorum") }
}

/** Acil durum düğmesi. Yönetici açmadıysa görünmez. */
@Composable
fun SosCard(app: App, state: LocalState) {
    if (!state.policy.sosButton) return
    var asking by remember { mutableStateOf(false) }
    val sos = state.sos
    val manager = state.managerName ?: "Yöneticin"
    if (sos == null) {
        Button(
            onClick = { asking = true },
            colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
        ) { Text("Acil durum") }
    } else {
        Section("Yardım istendi", highlight = true) {
            Text(
                when {
                    state.control.sosSeen == sos.id -> "$manager çağrını gördü."
                    state.sosSmsSent == sos.id -> "$manager için SMS gönderildi, henüz görmedi."
                    state.sosReached == sos.id -> "Çağrı gitti, $manager henüz görmedi."
                    BuildConfig.PLAY -> "Çağrı gönderiliyor. İnternet yoksa bağlantı gelince gider."
                    else -> "Çağrı gönderiliyor. İnternet yoksa SMS denenecek."
                },
            )
            Text("Hayati tehlike varsa 112'yi ara.")
            OutlinedButton(onClick = { app.supervisor.safety.endSos() }) { Text("Güvendeyim, bitir") }
        }
    }
    if (asking) {
        ConfirmDialog(
            "Yardım istensin mi?",
            "$manager hemen haber alır ve konumunu 15 dakika boyunca izler. Hayati tehlike varsa önce 112'yi ara.",
            "Yardım iste",
            { asking = false },
        ) { app.supervisor.safety.startSos() }
    }
}

private fun LazyListScope.supervised(app: App, evaluation: Evaluation, state: LocalState, apps: List<InstalledApp>, nav: Navigator) {
    val policy = state.policy
    val labels = apps.associate { it.packageName to it.label }

    evaluation.lock?.let { lock ->
        item {
            Section(if (evaluation.lockActive) "Telefonun kilitli" else "Telefonun birazdan kilitlenecek", highlight = true) {
                if (lock.note.isNotEmpty()) Text("“${lock.note}”")
                if (!evaluation.lockActive) Text("Saat ${clock(Instant.ofEpochMilli(lock.startsAtMillis))} olunca kilitlenir.")
                Text(untilText(lock.untilMillis))
            }
        }
    }
    if (state.policy.sosButton) item { SosCard(app, state) }
    evaluation.activePlaces.forEach { place ->
        item(key = "yer-${place.id}") {
            Section("${place.name} bölgesindesin", highlight = place.lockPhone) {
                Text(describePlace(place.copy(notify = false), policy) { labels[it] ?: it }.replaceFirstChar { it.uppercase(TURKISH) } + ".")
            }
        }
    }
    evaluation.internetCut?.let { cut -> item { InternetCutCard(cut, state, labels) } }
    val now = System.currentTimeMillis()
    state.deputies.filter { it.isActive(now) }.forEach { deputy ->
        item(key = "vekil-${deputy.uid}") {
            Section("${deputy.name} geçici olarak yönetiyor") {
                Text("Yetkileri: ${deputy.powers.joinToString(", ") { it.title.lowercase(TURKISH) }}.")
                Note("Bitiş: ${dateTime(deputy.untilMillis)}")
            }
        }
    }
    item { TotalCard(evaluation, state.siblings.values) }
    evaluation.breakUntil?.let { until ->
        item { Section("Mola zamanı", highlight = true) { Text("Saat ${clockUp(until)} olunca açılır. Arama, SMS, harita ve banka açık.") } }
    }
    evaluation.activeWindows.forEach { (window, until) ->
        item(key = "etkin-${window.id}") {
            Section("${window.name} kilidi sürüyor", highlight = true) { Text("Saat ${clock(until)} olunca açılır.") }
        }
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Ek süre anlık kilidi açmaz.
            Button(enabled = !evaluation.lockActive, onClick = { nav.open(Screen.AskTime()) }) { Text("Ek süre iste") }
            OutlinedButton(onClick = { nav.open(Screen.ProposeRules) }) { Text("Kural öner") }
        }
    }
    item {
        Section {
            if (policy.earn.rules.isNotEmpty()) {
                val earned = state.earnedOn(evaluation.day).sumOf { it.minutes }
                SettingRow("Süre kazan", "", detail = "Bugün ${formatMinutes(earned)} kazandın, en çok ${formatMinutes(policy.earn.dailyCapMinutes)}.") { nav.open(Screen.Earn) }
            }
            SettingRow("Mesajlar", "", detail = "Kısa mesaj yaz veya gelenleri oku.") { nav.open(Screen.Messages()) }
            SettingRow("Kullanım özetim", "", detail = "Günlük, haftalık ve aylık süreler, açma sayıları.") { nav.open(Screen.MyActivity) }
            SettingRow("Değişiklik geçmişi", "", detail = "Kurallarını kim, ne zaman değiştirdi.") { nav.open(Screen.History()) }
            SettingRow("Açma kodu gir", "", detail = "İnternetin yoksa yöneticini ara, söylediği kodu yaz.") { nav.open(Screen.EnterCode) }
        }
    }
    if (policy.groups.any { !it.limit.isUnlimited }) {
        item {
            Section("Gruplar") {
                policy.groups.forEach { group ->
                    val used = evaluation.usedByGroup[group.id] ?: 0
                    LimitRow(group.name, null, used, evaluation.groupLimitMillis[group.id])
                }
            }
        }
    }
    val today = evaluation.decisions.keys
        .filter { pkg ->
            val app = apps.firstOrNull { it.packageName == pkg }
            app != null && app.kind != AppKind.CORE &&
                ((evaluation.usedByPackage[pkg] ?: 0) >= MILLIS_PER_MINUTE || pkg in policy.appLimits || pkg in policy.appHours || pkg in evaluation.openings || evaluation.isNotable(pkg))
        }
        .sortedByDescending { evaluation.usedByPackage[it] ?: 0 }
    item {
        Section("Uygulamalar") {
            if (today.isEmpty()) Note("Bugün henüz bir dakikadan uzun kullanım yok.")
            today.forEach { pkg ->
                val decision = evaluation.decisions.getValue(pkg)
                val used = evaluation.usedByPackage[pkg] ?: 0
                UsageRow(
                    label = labels[pkg] ?: pkg,
                    value = when {
                        decision.blocked -> "kapalı"
                        else -> decision.remainingMillis?.let { "${formatRemaining(it)} kaldı" } ?: "sınırsız"
                    },
                    packageName = pkg,
                    detail = listOfNotNull(
                        "Bugün ${formatUsed(used)}",
                        evaluation.openings[pkg]?.let { "${it.used}/${it.allowed} açma" },
                        policy.appHours[pkg]?.takeIf { !decision.blocked }?.let(::formatAppHours),
                        decision.reasons.firstOrNull()?.takeIf { decision.blocked }?.let(::reasonText),
                        "ek süre kullanılıyor".takeIf { decision.coveredBy.isNotEmpty() },
                    ).joinToString(" · "),
                    warning = decision.blocked,
                )
            }
        }
    }
    if (policy.windows.any { it.enabled }) {
        item {
            Section("Saat kilitleri") {
                policy.windows.filter { it.enabled }.forEach { window ->
                    UsageRow(window.name, "", detail = "${formatHours(window)} · ${describeWindowEffect(window, policy)}")
                }
            }
        }
    }
    val phoneRules = policy.describePhoneRules()
    if (phoneRules.isNotEmpty()) {
        item { Section("Diğer kurallar") { phoneRules.forEach { (title, detail) -> UsageRow(title, "", detail = detail) } } }
    }
    if (policy.web.describe { it }.isNotEmpty()) item { MyInternetSection(app, state, labels) }
    if (state.requests.isNotEmpty()) {
        item { Section("İsteklerim") { state.requests.take(8).forEach { RequestSummary(it) } } }
    }
    item {
        val sees = if (state.sharesLocation) "Kullanım özetini, yüklü uygulamalarını, son yerini ve $ROUTE_DAYS günlük rotanı görür" else "Kullanım özetini ve yüklü uygulamalarını görür, konumunu görmez"
        Note("Kurallarını ${state.managerName ?: "yöneticin"} belirliyor. $sees. Başkalarıyla mesajlarını ve ekranını görmez.")
    }
}

/** Kullanılmamış olsa bile gösterilmesi gerekenler: onay bekleyen veya tümüyle kapatılmış uygulamalar. */
private fun Evaluation.isNotable(pkg: String): Boolean =
    decisions[pkg]?.reasons.orEmpty().any { it is BlockReason.NotApproved || it is BlockReason.BlockedByManager || it is BlockReason.OtherBrowser }

@Composable
private fun TotalCard(evaluation: Evaluation, otherDevices: Collection<String>) {
    val limit = evaluation.totalLimitMillis
    val used = evaluation.totalUsedMillis
    Section {
        if (limit == null) {
            Text(formatUsed(used), style = MaterialTheme.typography.displaySmall)
            Text("bugünkü ekran süren. Toplam sınır yok.")
        } else {
            val left = limit - used
            val extra = evaluation.grantMillisLeft[TimeTarget(TargetType.DEVICE)]?.takeIf { it > 0 }
            val sum = "Bugün ${formatUsed(used)} kullandın, sınır ${formatUsed(limit)}."
            val (headline, detail) = when {
                left > 0 -> formatRemaining(left) to "kaldı. $sum"
                extra != null -> formatRemaining(extra) to "ek süren kaldı. Günlük süren doldu. $sum"
                else -> "Süre doldu" to sum
            }
            Text(headline, style = MaterialTheme.typography.displaySmall)
            Bar(if (limit == 0L) 1f else used.toFloat() / limit, warning = left <= 0 && extra == null)
            Text(detail)
            if (left > 0 && extra != null) Text("Ayrıca ${formatRemaining(extra)} ek süren var.")
        }
        val elsewhere = used - evaluation.here.totalMillis
        if (elsewhere >= MILLIS_PER_MINUTE) Note("Bunun ${formatUsed(elsewhere)} kadarı diğer cihazında geçti: ${otherDevices.joinToString(", ")}.")
    }
}

@Composable
private fun LimitRow(label: String, packageName: String?, used: Long, limit: Long?) {
    UsageRow(
        label = label,
        value = if (limit == null) "sınırsız" else if (limit > used) "${formatRemaining(limit - used)} kaldı" else "doldu",
        packageName = packageName,
        detail = "Bugün ${formatUsed(used)}",
        progress = limit?.let { if (it == 0L) 1f else used.toFloat() / it },
        warning = limit != null && used >= limit,
    )
}

@Composable
fun RequestSummary(request: SupervisionRequest) {
    val title = when (request.kind) {
        RequestKind.EXTRA_TIME -> "${request.label}, ${formatMinutes(request.requestedMinutes ?: 0)}"
        RequestKind.EXTRA_OPENINGS -> "${request.label}, ${request.requestedOpenings ?: 0} açma"
        RequestKind.RULE_PROPOSAL -> "Kural önerisi"
        RequestKind.APP_APPROVAL -> "${request.label}, yeni uygulama"
        RequestKind.TASK -> "${request.label}, görev"
    }
    val status = when (request.status) {
        RequestStatus.PENDING -> "bekliyor"
        RequestStatus.DENIED -> "reddedildi"
        RequestStatus.EXPIRED -> if (request.kind == RequestKind.TASK) "geri çekildi" else "gün geçti"
        RequestStatus.APPROVED -> request.grantedMinutes?.let { "${formatMinutes(it)} verildi" }
            ?: request.grantedOpenings?.let { "$it açma verildi" } ?: "onaylandı"
    }
    val auto = if (request.autoGrantedAtMillis != null) " · cevap gelmeyince $AUTO_GRANT_MINUTES dk açıldı" else ""
    UsageRow(title, status, detail = dateTime(request.createdAtMillis) + auto)
}

@Composable
fun AskTimeScreen(app: App, nav: Navigator, initial: TimeTarget?) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val evaluation by app.supervisor.evaluation.collectAsStateWithLifecycle()
    val apps by app.supervisor.apps.collectAsStateWithLifecycle()
    var target by remember { mutableStateOf(initial ?: TimeTarget(TargetType.DEVICE)) }
    var minutes by rememberSaveable { mutableIntStateOf(15) }
    var reason by rememberSaveable { mutableStateOf("") }

    val choices = buildList {
        add(TimeTarget(TargetType.DEVICE) to "Telefonun tamamı")
        state.policy.groups.forEach { add(TimeTarget(TargetType.GROUP, it.id) to it.name) }
        val limited = evaluation?.decisions.orEmpty()
            .filterValues { decision ->
                (decision.remainingMillis != null || decision.reasons.any { it is BlockReason.OutsideHours }) &&
                    decision.reasons.none { it is BlockReason.NotApproved }
            }
            .keys + listOfNotNull(initial?.takeIf { it.type == TargetType.APP }?.id)
        apps.filter { it.packageName in limited }.forEach { add(TimeTarget(TargetType.APP, it.packageName) to it.label) }
    }.sortedByDescending { it.first == initial } // Kilit ekranından gelinen uygulama uzun listenin altında kalmasın.

    Page("Ek süre iste", onBack = nav::back) {
        item {
            Section("Ne kadar?") { MinuteChoice(minutes) { minutes = it } }
        }
        item {
            Section("Neden?") {
                OutlinedTextField(
                    reason,
                    { reason = it },
                    label = { Text("Yöneticine yazacağın sebep") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = reason.isNotBlank(),
                    onClick = {
                        val at = System.currentTimeMillis()
                        app.supervisor.submit(
                            SupervisionRequest(
                                id = "sure-$at",
                                kind = RequestKind.EXTRA_TIME,
                                createdAtMillis = at,
                                reason = reason.trim(),
                                label = choices.firstOrNull { it.first == target }?.second ?: "Telefon",
                                target = target,
                                requestedMinutes = minutes,
                            ),
                        )
                        nav.root(Screen.MyTime)
                    },
                ) { Text("Gönder") }
                Note("Ne kadar verileceğine yöneticin karar verir. ${formatMinutes(state.policy.noAnswerWaitMinutes)} içinde cevap gelmezse günde bir kez $AUTO_GRANT_MINUTES dakika açılır, saat veya yer kilidi varken açılmaz.")
            }
        }
        item {
            Section("Ne için?") {
                choices.forEach { (choice, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(choice == target, onClick = { target = choice })
                        Text(label)
                    }
                }
            }
        }
    }
}

@Composable
fun AskOpeningsScreen(app: App, nav: Navigator, packageName: String) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val apps by app.supervisor.apps.collectAsStateWithLifecycle()
    val label = apps.firstOrNull { it.packageName == packageName }?.label ?: packageName
    var count by rememberSaveable { mutableIntStateOf(3) }
    var reason by rememberSaveable { mutableStateOf("") }
    Page("Ek açma iste", onBack = nav::back) {
        item { Section("$label kaç kez daha açılsın?") { CountChoice(count) { count = it } } }
        item {
            Section("Neden?") {
                OutlinedTextField(
                    reason,
                    { reason = it },
                    label = { Text("Yöneticine yazacağın sebep") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = reason.isNotBlank(),
                    onClick = {
                        val at = System.currentTimeMillis()
                        app.supervisor.submit(
                            SupervisionRequest(
                                id = "acma-$at",
                                kind = RequestKind.EXTRA_OPENINGS,
                                createdAtMillis = at,
                                reason = reason.trim(),
                                label = label,
                                target = TimeTarget(TargetType.APP, packageName),
                                requestedOpenings = count,
                            ),
                        )
                        nav.root(Screen.MyTime)
                    },
                ) { Text("Gönder") }
                Note("Kaç açma verileceğine yöneticin karar verir. ${formatMinutes(state.policy.noAnswerWaitMinutes)} içinde cevap gelmezse günde bir kez $AUTO_GRANT_MINUTES dakika açılır, saat veya yer kilidi varken açılmaz.")
            }
        }
    }
}

@Composable
fun ProposeRulesScreen(app: App, nav: Navigator) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val apps by app.supervisor.apps.collectAsStateWithLifecycle()
    var draftJson by rememberSaveable { mutableStateOf(state.policy.toJson()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf(RuleTopic.TIME) }
    val draft = remember(draftJson) { Policy.fromJson(draftJson) }
    val labels = apps.associate { it.packageName to it.label }
    val changes = describePolicyChanges(state.policy, draft) { labels[it] ?: it }

    Page("Kural öner", onBack = nav::back) {
        item { Note("Kuralları istediğin gibi düzenle. Yöneticin kabul edene kadar hiçbir şey değişmez.") }
        item {
            Section("Önerin") {
                if (changes.isEmpty()) Note("Henüz bir değişiklik yapmadın.")
                changes.forEach { Text("• $it") }
                OutlinedTextField(
                    reason,
                    { reason = it },
                    label = { Text("Neden böyle olsun?") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = changes.isNotEmpty() && reason.isNotBlank(),
                    onClick = {
                        val at = System.currentTimeMillis()
                        app.supervisor.submit(
                            SupervisionRequest(
                                id = "oneri-$at",
                                kind = RequestKind.RULE_PROPOSAL,
                                createdAtMillis = at,
                                reason = reason.trim(),
                                proposedPolicy = draft.toJson(),
                            ),
                        )
                        nav.root(Screen.MyTime)
                    },
                ) { Text("Yöneticime gönder") }
            }
        }
        policyEditor(draft, apps, topic, { topic = it }) { draftJson = it.toJson() }
    }
}

fun reasonText(reason: BlockReason): String = when (reason) {
    BlockReason.NotApproved -> "Yeni yüklendi, yöneticin henüz onaylamadı."
    BlockReason.BlockedByManager -> "Yöneticin bu uygulamayı kapattı."
    BlockReason.OtherBrowser -> "Site listesi bu tarayıcıda uygulanamadığı için kapalı. Chrome'u kullan."
    is BlockReason.Locked -> "Yöneticin telefonu kilitledi. ${untilText(reason.until?.toEpochMilli())}"
    is BlockReason.ClosedNow -> "Yöneticin şimdilik kapattı. ${untilText(reason.until?.toEpochMilli())}"
    BlockReason.SettingsLocked -> "Yöneticin ayarları kilitledi. Gerekirse ondan açma kodu iste."
    BlockReason.UsageAccessLost -> "Kullanım erişimi kapalı. Erişim açılınca uygulamalar da açılır."
    BlockReason.ClockNotTrusted -> "Telefonun saati elle ayarlanmış. Otomatik saat açılınca uygulamalar da açılır."
    is BlockReason.AppLimit ->
        if (reason.limitMinutes == 0) "Bugün kapalı." else "Bugünkü ${formatMinutes(reason.limitMinutes)} süresi doldu."
    is BlockReason.OpeningLimit -> if (reason.allowed == 0) "Bugün kapalı." else "Bugünkü ${reason.allowed} açma hakkı doldu."
    is BlockReason.GroupLimit -> "${reason.name} grubunun bugünkü ${formatMinutes(reason.limitMinutes)} süresi doldu."
    is BlockReason.TotalLimit -> "Bugünkü toplam ${formatMinutes(reason.limitMinutes)} ekran süresi doldu."
    is BlockReason.AtPlace -> "${reason.name} bölgesinde kapalı."
    is BlockReason.Window -> "${reason.name} kilidi saat ${clock(reason.until)} olunca biter."
    is BlockReason.OutsideHours ->
        "Yalnızca belirli saatlerde açılıyor." + reason.until?.let { " ${dateTime(it.toEpochMilli())} olunca açılır." }.orEmpty()
    is BlockReason.Break -> "Mola saat ${clockUp(reason.until)} olunca biter."
}

/** Yeni kurulan Firebase projesindeki eksikler internet sorunu gibi görünmesin. */
fun userMessage(e: Exception): String = when {
    e is CloudException -> e.message.orEmpty()
    e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
        "Firebase bu işlemi reddetti. Proje yeniyse güvenlik kuralları yüklenmemiş olabilir (README, 1. bölüm)."
    e is FirebaseException && e !is FirebaseFirestoreException && e !is FirebaseNetworkException ->
        "Firebase girişi kabul etmedi. Proje yeniyse Anonymous girişi açılmamış olabilir (README, 1. bölüm). Ayrıntı: ${e.message}"
    else -> "Bağlanılamadı. İnternet bağlantısını kontrol edip yeniden dene."
}
