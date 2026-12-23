package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.cloud.Cloud
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.core.Change
import io.github.mrcan321.dijitalsaglik.core.DeputyTerm
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.describePolicyChanges
import io.github.mrcan321.dijitalsaglik.core.restoredTo
import java.time.ZonedDateTime

/** İki tarafın da gördüğü değişiklik geçmişi. @param deviceId yoksa kişinin kendi telefonu */
@Composable
fun HistoryScreen(app: App, nav: Navigator, deviceId: String?) {
    val own by app.store.state.collectAsStateWithLifecycle()
    val device = deviceId?.let { visibleDevice(app, it) }
    val managerUid = if (deviceId == null) own.managerUid else device?.managerUid
    val changes = managerUid?.let { manager -> cloudState(app, "geçmiş", deviceId.orEmpty(), manager) { app.cloud.changes(deviceId ?: it, manager) } }
    val canRestore = device?.can(Power.RULES) == true
    val policy = if (deviceId != null && canRestore) cloudState(app, "kurallar", deviceId) { app.cloud.policy(deviceId) } else null
    val apps = device?.let { cloudState(app, "uygulamalar", it.rulesGroup) { _ -> app.cloud.apps(it.rulesGroup) } }.orEmpty()
    val label = { pkg: String -> apps.firstOrNull { it.packageName == pkg }?.label ?: pkg }
    val action = rememberAction()
    var restoring by remember { mutableStateOf<Change?>(null) }

    Page("Değişiklik geçmişi", onBack = nav::back) {
        item { ActionResult(action) }
        when {
            changes == null -> item { LoadingNote() }
            changes.isEmpty() -> item { Note("Henüz değişiklik yok.") }
            else -> changes.forEach { change ->
                item(key = change.id) { ChangeCard(change, { restoring = change }.takeIf { canRestore && policy != null }) }
            }
        }
        item { Note("Son ${Cloud.HISTORY_DAYS} günün değişiklikleri. İki taraf da görür, kimse değiştiremez.") }
    }
    val before = restoring?.before?.let { json -> remember(json) { runCatching { Policy.fromJson(json) }.getOrNull() } }
    if (before != null && policy != null && device != null) {
        val target = policy.restoredTo(before)
        val lines = describePolicyChanges(policy, target, label)
        ConfirmDialog(
            "Önceki kurallara dönülsün mü?",
            if (lines.isEmpty()) "Kurallar zaten böyle." else "Şunlar değişecek:\n" + lines.joinToString("\n") { "• $it" },
            if (lines.isEmpty()) "Tamam" else "Dön",
            { restoring = null },
        ) {
            if (lines.isNotEmpty()) {
                action.run("Önceki kurallara dönüldü.") {
                    app.cloud.changePolicy(device, label, "Önceki kurallara dönüldü") { it.restoredTo(before) }
                }
            }
        }
    }
}

private const val SHOWN_LINES = 5

/** @param onRestore `null` ise eski kurallara dönülemez */
@Composable
private fun ChangeCard(change: Change, onRestore: (() -> Unit)?) = Section(change.title) {
    var all by rememberSaveable { mutableStateOf(false) }
    (if (all) change.lines else change.lines.take(SHOWN_LINES)).forEach { Text(it) }
    if (!all && change.lines.size > SHOWN_LINES) {
        TextButton(onClick = { all = true }) { Text("${change.lines.size - SHOWN_LINES} değişiklik daha") }
    }
    Note("${change.byName}, ${dateTime(change.atMillis)}")
    if (change.before != null && onRestore != null) OutlinedButton(onClick = onRestore) { Text("Bundan öncesine dön") }
}

/** Yönetici, bir süreliğine başkasına yetki verir. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeputiesScreen(app: App, nav: Navigator, deviceId: String) {
    val device = visibleDevice(app, deviceId)
    var powers by rememberSaveable { mutableStateOf(setOf(Power.REQUESTS, Power.LOCK)) }
    var term by rememberSaveable { mutableStateOf(DeputyTerm.TWO_DAYS) }
    var code by rememberSaveable { mutableStateOf<String?>(null) }
    // Kod oluşturulduğu sıradaki vekiller; biri katılınca kod ekrandan kalkar.
    var codeFor by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val action = rememberAction()

    Page("Geçici vekil", onBack = nav::back) {
        if (device == null) {
            item { LoadingNote() }
            return@Page
        }
        val deputies = device.deputies.filter { it.isActive(System.currentTimeMillis()) }
        deputies.forEach { deputy ->
            item(key = deputy.uid) {
                Section(deputy.name) {
                    Text("Yetkileri: ${deputy.powers.joinToString(", ") { it.title.lowercase(TURKISH) }}.")
                    Note("Bitiş: ${dateTime(deputy.untilMillis)}")
                    OutlinedButton(enabled = !action.busy, onClick = {
                        code = null
                        action.run { app.cloud.endDeputy(device, deputy) }
                    }) { Text("Vekilliği bitir") }
                }
            }
        }
        item {
            Section("Yeni vekil") {
                Text("Büyükanne gibi birine bir süreliğine yetki ver. Süre bitince yetkisi kendiliğinden kalkar. ${device.name} kimin vekil olduğunu görür.")
                Power.entries.forEach { power ->
                    SwitchRow(power.title, power in powers, detail = power.hint) {
                        powers = if (it) powers + power else powers - power
                        code = null
                    }
                }
                Text("Ne zamana kadar?")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DeputyTerm.entries.forEach { option ->
                        FilterChip(term == option, {
                            term = option
                            code = null
                        }, { Text(option.title) })
                    }
                }
                Button(enabled = powers.isNotEmpty() && !action.busy, onClick = {
                    action.run {
                        code = app.cloud.createInvite(device, powers, term.endsAt(ZonedDateTime.now()).toInstant().toEpochMilli())
                        codeFor = deputies.map { it.uid }
                    }
                }) { Text("Vekil kodu oluştur") }
                code?.takeIf { codeFor == deputies.map { deputy -> deputy.uid } }?.let {
                    Text(it.chunked(4).joinToString(" "), fontSize = 34.sp, fontFamily = FontFamily.Monospace)
                    Note("Vekil bu kodu kendi telefonunda Yönettiklerim > Telefon ekle ekranına yazsın. ${Cloud.CODE_VALID_MINUTES} dakika geçerli.")
                }
                ActionResult(action)
            }
        }
        item { Note("Vekil mesajları, uyarıları ve açma kodunu görmez, denetimi bitiremez.") }
    }
}

/** Aynı kişinin telefonu ve tableti birbirine bağlanır. */
@Composable
fun LinkedDevicesScreen(app: App, nav: Navigator, deviceId: String) {
    val devices = visibleDevices(app)
    val device = devices?.firstOrNull { it.id == deviceId }
    val action = rememberAction()
    var linking by remember { mutableStateOf<DeviceDoc?>(null) }

    Page("Aynı kişinin cihazları", onBack = nav::back) {
        if (device == null) {
            item { LoadingNote() }
            return@Page
        }
        val others = devices.filter { it.access.isOwner && it.id != device.id }
        val (linked, free) = others.partition { it.id in device.siblings }
        item {
            Section {
                Text("Bağlanan cihazlarda süreler birlikte sayılır: telefonda biten süre tablette de biter. Kurallar, kilit, uygulama kapatma ve interneti durdurma hepsine birden uygulanır.")
                Note("Açma sayısı, mola ve ek süreler her cihazda ayrı sayılır. Diğer cihazdaki süre internet varken yaklaşık bir dakikada yansır.")
            }
        }
        if (linked.isNotEmpty()) {
            item {
                Section("Bağlı") {
                    linked.forEach { UsageRow(it.name, "") }
                    OutlinedButton(enabled = !action.busy, onClick = { action.run { app.cloud.unlinkDevice(device) } }) { Text("${device.name} cihazını ayır") }
                }
            }
        }
        if (free.isNotEmpty()) {
            item {
                Section("Bağlanabilir") {
                    free.forEach { other -> SettingRow(other.name, "Bağla") { if (!action.busy) linking = other } }
                }
            }
        }
        item { ActionResult(action) }
    }
    val other = linking
    if (other != null && device != null) {
        ConfirmDialog(
            "${other.name} bağlansın mı?",
            "İkisinde de “${device.name}” için yazdığın kurallar geçerli olur. “${other.name}” için şimdiki kurallar geçmişte kalır, istersen oradan geri dönersin. İki cihazı da aynı kişi kullanıyor olmalı.",
            "Bağla",
            { linking = null },
        ) {
            val family = devices.filter { it.id != device.id && (it.id in device.rulesGroup || it.id in other.rulesGroup) }
            action.run("Cihazlar bağlandı.") {
                val labels = app.cloud.fetchApps((family + device).map { it.id }).associate { it.packageName to it.label }
                app.cloud.linkDevices(device, family) { labels[it] ?: it }
            }
        }
    }
}
