package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.AppGroup
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.MINUTES_PER_DAY
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.core.TimeWindow
import io.github.mrcan321.dijitalsaglik.core.WeekLimit
import io.github.mrcan321.dijitalsaglik.core.formatClock
import io.github.mrcan321.dijitalsaglik.core.formatLimit
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.formatOpeningLimit
import io.github.mrcan321.dijitalsaglik.core.formatWarnings
import io.github.mrcan321.dijitalsaglik.core.formatWindow
import io.github.mrcan321.dijitalsaglik.core.isAlwaysOpen
import io.github.mrcan321.dijitalsaglik.core.isOpenInLock
import io.github.mrcan321.dijitalsaglik.core.shortDayName
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import java.time.DayOfWeek
import java.util.UUID

enum class RuleTopic(val title: String) {
    TIME("Süreler"),
    HOURS("Saatler"),
    APPS("Uygulamalar"),
    EARN("Kazanma"),
    WEB("İnternet"),
    PHONE("Telefon"),
}

/** Kural düzenleyici. Yönetici kaydetmek, denetlenen kişi öneri hazırlamak için aynı ekranı kullanır. */
fun LazyListScope.policyEditor(
    policy: Policy,
    apps: List<InstalledApp>,
    topic: RuleTopic,
    onTopic: (RuleTopic) -> Unit,
    onChange: (Policy) -> Unit,
) {
    val labels = apps.associate { it.packageName to it.label }
    fun label(pkg: String) = labels[pkg] ?: pkg
    val limitable = apps.filter { it.kind != AppKind.CORE && it.kind != AppKind.PHONE }

    item { TopicChips(topic, onTopic) }
    when (topic) {
        RuleTopic.TIME -> {
            item { TotalSection(policy, onChange) }
            item { GroupsSection(policy, limitable, onChange) }
            item { AppLimitsSection(policy, limitable, ::label, onChange) }
            item { OpeningLimitsSection(policy, limitable, ::label, onChange) }
        }
        RuleTopic.HOURS -> item { WindowsSection(policy, onChange) }
        RuleTopic.APPS -> {
            if (apps.any { !it.preinstalled }) item { NewAppsSection(policy, apps.filter { !it.preinstalled }, onChange) }
            item { BlockedSection(policy, limitable, ::label, onChange) }
            item { AlwaysOpenSection(policy, limitable, onChange) }
            item { LockOpenSection(policy, apps.filter { it.kind != AppKind.CORE }, onChange) }
        }
        RuleTopic.EARN -> item { EarnSection(policy, limitable, ::label, onChange) }
        RuleTopic.WEB -> item { WebSection(policy, apps, ::label, onChange) }
        RuleTopic.PHONE -> item { AlertsSection(policy, onChange) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicChips(selected: RuleTopic, onSelect: (RuleTopic) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    RuleTopic.entries.forEach { FilterChip(it == selected, { onSelect(it) }, { Text(it.title) }) }
}

@Composable
private fun AlertsSection(policy: Policy, onChange: (Policy) -> Unit) = Section("Acil durum ve uyarılar") {
    SwitchRow(
        "Acil durum düğmesi",
        policy.sosButton,
        detail = "Denetlenen kişide görünür. Basınca yöneticiye haber gider ve konumu 15 dakika izlenir. Anlık kilidi açmaz.",
    ) { onChange(policy.copy(sosButton = it)) }
    if (policy.sosButton) {
        OutlinedTextField(
            policy.sosNumber,
            { text -> onChange(policy.copy(sosNumber = text.filter { it.isDigit() || it == '+' }.take(16))) },
            label = { Text("SMS gidecek numara") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        Note("İnternet yoksa veya çağrı 2 dakika içinde görülmezse konumlu SMS gider. Ücreti denetlenen telefonun tarifesinden işler. Boşsa SMS gitmez.")
    }
    SwitchRow(
        "Pil, SIM ve kapanma uyarısı",
        policy.phoneAlerts,
        detail = "Pil %10'a inince, SIM değişince ve telefon kapanınca yöneticiye haber verilir.",
    ) { onChange(policy.copy(phoneAlerts = it)) }
}

@Composable
private fun TotalSection(policy: Policy, onChange: (Policy) -> Unit) {
    var editLimit by remember { mutableStateOf(false) }
    var editReset by remember { mutableStateOf(false) }
    var editWait by remember { mutableStateOf(false) }
    var editWarnings by remember { mutableStateOf(false) }
    Section("Günlük toplam ekran süresi") {
        SettingRow("Süre", formatLimit(policy.totalLimit)) { editLimit = true }
        SettingRow("Süreler şu saatte sıfırlanır", formatClock(policy.resetMinute)) { editReset = true }
        SettingRow("İstek cevapsız sayılır", "${formatMinutes(policy.noAnswerWaitMinutes)} sonra") { editWait = true }
        SettingRow("Süre bitmeden uyarı", formatWarnings(policy.warnMinutes)) { editWarnings = true }
        Note("Arama, SMS, harita ve banka uygulamaları toplam süreye sayılmaz ve süre dolunca açık kalır.")
    }
    if (editLimit) {
        WeekLimitDialog("Toplam ekran süresi", policy.totalLimit, { editLimit = false }) { onChange(policy.copy(totalLimit = it)) }
    }
    if (editReset) {
        TimeDialog("Sıfırlanma saati", policy.resetMinute, { editReset = false }) { onChange(policy.copy(resetMinute = it)) }
    }
    if (editWarnings) WarningsDialog(policy.warnMinutes, { editWarnings = false }) { onChange(policy.copy(warnMinutes = it)) }
    if (editWait) {
        AlertDialog(
            onDismissRequest = { editWait = false },
            title = { Text("Ne kadar beklensin?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Bu süre içinde cevap gelmezse günde bir kez 5 dakika kendiliğinden açılır.")
                    MinuteChoice(policy.noAnswerWaitMinutes, listOf(10, 20, 30, 60, 120)) {
                        onChange(policy.copy(noAnswerWaitMinutes = it))
                        editWait = false
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editWait = false }) { Text("Kapat") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WarningsDialog(selected: List<Int>, onDismiss: () -> Unit, onChange: (List<Int>) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kaç dakika kala uyarılsın?") },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Birden çok seçebilirsin. En küçüğü titreşimle gelir. Hiçbiri seçili değilse uyarı olmaz.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(1, 2, 3, 5, 10, 15, 30) + selected).distinct().sorted().forEach { minutes ->
                    val on = minutes in selected
                    FilterChip(on, { onChange(if (on) selected - minutes else selected + minutes) }, { Text(formatMinutes(minutes)) })
                }
            }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Tamam") } },
)

@Composable
private fun GroupsSection(policy: Policy, apps: List<InstalledApp>, onChange: (Policy) -> Unit) {
    var editing by remember { mutableStateOf<AppGroup?>(null) }
    Section("Gruplar") {
        if (policy.groups.isEmpty()) Note("Birkaç uygulamaya ortak süre ver. Örneğin tüm sosyal medya için toplam 1 saat.")
        policy.groups.forEach { group ->
            SettingRow(group.name, formatLimit(group.limit), detail = "${group.packages.size} uygulama") { editing = group }
        }
        AddButton("Grup ekle") { editing = AppGroup(UUID.randomUUID().toString(), "", emptySet(), WeekLimit.everyDay(60)) }
    }
    editing?.let { group ->
        GroupDialog(
            group = group,
            apps = apps,
            isNew = policy.group(group.id) == null,
            onDismiss = { editing = null },
            onDelete = {
                onChange(
                    policy.copy(
                        groups = policy.groups.filter { it.id != group.id },
                        windows = policy.windows.map { it.copy(groupIds = it.groupIds - group.id) }
                            .filter { it.wholePhone || it.groupIds.isNotEmpty() },
                        places = policy.places.map { it.copy(closedGroups = it.closedGroups - group.id) },
                        earn = policy.earn.copy(
                            rules = policy.earn.rules.map {
                                if (it.target == TimeTarget(TargetType.GROUP, group.id)) it.copy(target = TimeTarget(TargetType.DEVICE)) else it
                            },
                        ),
                    ),
                )
            },
            onSave = { saved ->
                val exists = policy.group(saved.id) != null
                onChange(
                    policy.copy(groups = if (exists) policy.groups.map { if (it.id == saved.id) saved else it } else policy.groups + saved),
                )
            },
        )
    }
}

@Composable
private fun GroupDialog(
    group: AppGroup,
    apps: List<InstalledApp>,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (AppGroup) -> Unit,
) {
    var draft by remember { mutableStateOf(group) }
    var picking by remember { mutableStateOf(false) }
    var limiting by remember { mutableStateOf(false) }
    when {
        picking -> AppPicker("Gruptaki uygulamalar", apps, draft.packages, onDismiss = { picking = false }) {
            draft = draft.copy(packages = it)
            picking = false
        }
        limiting -> WeekLimitDialog("Grup süresi", draft.limit, { limiting = false }) { draft = draft.copy(limit = it) }
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (isNew) "Yeni grup" else "Grubu düzenle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        draft.name,
                        { draft = draft.copy(name = it) },
                        label = { Text("Grubun adı") },
                        singleLine = true,
                    )
                    SettingRow("Uygulamalar", "${draft.packages.size} seçili") { picking = true }
                    SettingRow("Süre", formatLimit(draft.limit)) { limiting = true }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = draft.name.isNotBlank() && draft.packages.isNotEmpty(),
                    onClick = { onSave(draft.copy(name = draft.name.trim())); onDismiss() },
                ) { Text("Tamam") }
            },
            dismissButton = {
                if (!isNew) TextButton(onClick = { onDelete(); onDismiss() }) { Text("Sil") }
                TextButton(onClick = onDismiss) { Text("Vazgeç") }
            },
        )
    }
}

@Composable
private fun AppLimitsSection(policy: Policy, apps: List<InstalledApp>, label: (String) -> String, onChange: (Policy) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    Section("Uygulama süreleri") {
        if (policy.appLimits.isEmpty()) Note("Tek bir uygulamaya günlük süre ver.")
        policy.appLimits.entries.sortedBy { label(it.key) }.forEach { (pkg, limit) ->
            RemovableRow(label(pkg), formatLimit(limit), pkg, { editing = pkg }) {
                onChange(policy.copy(appLimits = policy.appLimits - pkg))
            }
        }
        AddButton("Uygulama ekle") { picking = true }
    }
    if (picking) {
        AppPicker("Uygulama seç", apps.filter { it.packageName !in policy.appLimits }, emptySet(), single = true, { picking = false }) {
            picking = false
            editing = it.first()
        }
    }
    editing?.let { pkg ->
        WeekLimitDialog(label(pkg), policy.appLimits[pkg] ?: WeekLimit.everyDay(30), { editing = null }) {
            onChange(policy.withAppLimit(pkg, it))
        }
    }
}

@Composable
private fun OpeningLimitsSection(policy: Policy, apps: List<InstalledApp>, label: (String) -> String, onChange: (Policy) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    Section("Açma sayıları") {
        if (policy.openingLimits.isEmpty()) Note("Bir uygulamanın günde kaç kez açılabileceğini belirle.")
        policy.openingLimits.entries.sortedBy { label(it.key) }.forEach { (pkg, limit) ->
            RemovableRow(label(pkg), formatOpeningLimit(limit), pkg, { editing = pkg }) {
                onChange(policy.copy(openingLimits = policy.openingLimits - pkg))
            }
        }
        AddButton("Uygulama ekle") { picking = true }
    }
    if (picking) {
        AppPicker("Uygulama seç", apps.filter { it.packageName !in policy.openingLimits }, emptySet(), single = true, { picking = false }) {
            picking = false
            editing = it.first()
        }
    }
    editing?.let { pkg ->
        val unit = LimitUnit.OPENINGS
        WeekLimitDialog(label(pkg), policy.openingLimits[pkg] ?: WeekLimit.everyDay(unit.usual), { editing = null }, unit) {
            onChange(policy.withOpeningLimit(pkg, it))
        }
    }
}

@Composable
private fun WindowsSection(policy: Policy, onChange: (Policy) -> Unit) {
    var editing by remember { mutableStateOf<TimeWindow?>(null) }
    Section("Saat kilitleri") {
        if (policy.windows.isEmpty()) Note("Gece, ders veya iş saatinde uygulamaları kapat.")
        policy.windows.forEach { window ->
            val scope = if (window.wholePhone) "Tüm telefon" else window.groupIds.mapNotNull { policy.group(it)?.name }.joinToString(", ")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { editing = window }.padding(vertical = 4.dp)) {
                    Text(window.name, style = MaterialTheme.typography.bodyLarge)
                    Note("${formatWindow(window)}\n$scope")
                }
                Switch(window.enabled, onCheckedChange = { on -> onChange(policy.withWindow(window.copy(enabled = on))) })
            }
        }
        AddButton("Saat kilidi ekle") {
            editing = TimeWindow(UUID.randomUUID().toString(), "", (1..7).toSet(), 23 * 60, 7 * 60)
        }
    }
    editing?.let { window ->
        WindowDialog(
            window = window,
            groups = policy.groups,
            isNew = policy.windows.none { it.id == window.id },
            onDismiss = { editing = null },
            onDelete = { onChange(policy.copy(windows = policy.windows.filter { it.id != window.id })) },
            onSave = { onChange(policy.withWindow(it)) },
        )
    }
}

private fun Policy.withWindow(window: TimeWindow): Policy =
    if (windows.any { it.id == window.id }) {
        copy(windows = windows.map { if (it.id == window.id) window else it })
    } else {
        copy(windows = windows + window)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WindowDialog(
    window: TimeWindow,
    groups: List<AppGroup>,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (TimeWindow) -> Unit,
) {
    var draft by remember { mutableStateOf(window) }
    var picking by remember { mutableStateOf<String?>(null) }
    if (picking != null) {
        val start = picking == "start"
        TimeDialog(if (start) "Başlangıç" else "Bitiş", if (start) draft.startMinute else draft.endMinute, { picking = null }) {
            draft = if (start) draft.copy(startMinute = it) else draft.copy(endMinute = it)
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Yeni saat kilidi" else "Saat kilidini düzenle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    draft.name,
                    { draft = draft.copy(name = it) },
                    label = { Text("Adı, örneğin Gece veya Ders") },
                    singleLine = true,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..7).forEach { day ->
                        FilterChip(
                            selected = day in draft.days,
                            onClick = { draft = draft.copy(days = if (day in draft.days) draft.days - day else draft.days + day) },
                            label = { Text(shortDayName(day)) },
                        )
                    }
                }
                SettingRow("Başlangıç", formatClock(draft.startMinute)) { picking = "start" }
                SettingRow("Bitiş", formatClock(draft.endMinute)) { picking = "end" }
                if (draft.endMinute <= draft.startMinute) Note("Ertesi gün biter.")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(draft.wholePhone, { draft = draft.copy(wholePhone = true) }, { Text("Tüm telefon") })
                    FilterChip(!draft.wholePhone, { draft = draft.copy(wholePhone = false) }, { Text("Seçili gruplar") })
                }
                if (!draft.wholePhone) {
                    if (groups.isEmpty()) Note("Önce bir grup oluştur.")
                    groups.forEach { group ->
                        val on = group.id in draft.groupIds
                        CheckRow(group.name, on) {
                            draft = draft.copy(groupIds = if (on) draft.groupIds - group.id else draft.groupIds + group.id)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = draft.name.isNotBlank() && draft.days.isNotEmpty() && (draft.wholePhone || draft.groupIds.isNotEmpty()),
                onClick = { onSave(draft.copy(name = draft.name.trim())); onDismiss() },
            ) { Text("Tamam") }
        },
        dismissButton = {
            if (!isNew) TextButton(onClick = { onDelete(); onDismiss() }) { Text("Sil") }
            TextButton(onClick = onDismiss) { Text("Vazgeç") }
        },
    )
}

@Composable
private fun AlwaysOpenSection(policy: Policy, apps: List<InstalledApp>, onChange: (Policy) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val open = apps.filter { policy.isAlwaysOpen(AppEntry(it.packageName, it.kind)) }
    Section("Süre dolunca açık kalacaklar") {
        Note("Arama, SMS, rehber, saat ve ayarlar her zaman açıktır.")
        open.forEach { app -> UsageRow(app.label, "", app.packageName) }
        AddButton("Listeyi değiştir") { picking = true }
    }
    if (picking) {
        AppPicker("Açık kalacaklar", apps, open.mapTo(HashSet()) { it.packageName }, onDismiss = { picking = false }) { chosen ->
            val byDefault = apps.filter { it.kind == AppKind.MAPS || it.kind == AppKind.BANK }.mapTo(HashSet()) { it.packageName }
            onChange(policy.copy(alwaysOpen = chosen - byDefault, notAlwaysOpen = byDefault - chosen))
            picking = false
        }
    }
}

@Composable
private fun LockOpenSection(policy: Policy, apps: List<InstalledApp>, onChange: (Policy) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val open = apps.filter { policy.isOpenInLock(AppEntry(it.packageName, it.kind)) }
    Section("Anlık kilitte açık kalacaklar") {
        Note("Telefonu tek dokunuşla kilitlediğinde bunlar çalışır. Acil arama her zaman açıktır, Android arama uygulamasının kapatılmasına izin vermez.")
        open.forEach { app -> UsageRow(app.label, "", app.packageName) }
        AddButton("Listeyi değiştir") { picking = true }
    }
    if (picking) {
        AppPicker("Anlık kilitte açık", apps, open.mapTo(HashSet()) { it.packageName }, onDismiss = { picking = false }) { chosen ->
            val byDefault = apps.filter { it.kind == AppKind.PHONE }.mapTo(HashSet()) { it.packageName }
            onChange(policy.copy(lockOpen = chosen - byDefault, lockNotOpen = byDefault - chosen))
            picking = false
        }
    }
}

@Composable
private fun NewAppsSection(policy: Policy, apps: List<InstalledApp>, onChange: (Policy) -> Unit) {
    Section("Sonradan yüklenenler") {
        Note("Kapalı olanlar sen onaylayana kadar açılmaz.")
        apps.forEach { app ->
            val approved = app.packageName in policy.approvedApps
            SwitchRow(app.label, approved, app.packageName) { on ->
                onChange(policy.copy(approvedApps = if (on) policy.approvedApps + app.packageName else policy.approvedApps - app.packageName))
            }
        }
    }
}

@Composable
private fun BlockedSection(policy: Policy, apps: List<InstalledApp>, label: (String) -> String, onChange: (Policy) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Section("Tümüyle kapalı uygulamalar") {
        if (policy.blockedApps.isEmpty()) Note("Buraya eklenen uygulama hiçbir gün açılmaz.")
        policy.blockedApps.sortedBy(label).forEach { UsageRow(label(it), "", it) }
        AddButton("Listeyi değiştir") { picking = true }
    }
    if (picking) {
        AppPicker("Tümüyle kapalı", apps, policy.blockedApps, onDismiss = { picking = false }) {
            onChange(policy.copy(blockedApps = it))
            picking = false
        }
    }
}

// --- Ortak satırlar ve pencereler ---

@Composable
fun SettingRow(title: String, value: String, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Note(detail)
        }
        if (value.isNotEmpty()) Text(value, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End)
    }
}

@Composable
internal fun RemovableRow(title: String, value: String, packageName: String?, onClick: () -> Unit, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { UsageRow(title, "", packageName, detail = value.ifEmpty { null }, onClick = onClick) }
        IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, "$title satırını kaldır") }
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, packageName: String? = null, detail: String? = null, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (packageName != null) AppIcon(packageName, title)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Note(detail)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun CheckRow(title: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(title)
    }
}

@Composable
internal fun AddButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Default.Add, null)
        Text(text, Modifier.padding(start = 8.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(title: String, minuteOfDay: Int, onDismiss: () -> Unit, onDone: (Int) -> Unit) {
    val state = rememberTimePickerState(minuteOfDay / 60, minuteOfDay % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state) },
        confirmButton = {
            TextButton(onClick = { onDone(state.hour * 60 + state.minute); onDismiss() }) { Text("Tamam") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/** Sınırın birimi ve artı/eksi düğmelerinin adımı. En üstte "sınırsız" vardır. */
enum class LimitUnit(val usual: Int, val quick: List<Int>, private val max: Int, private val steps: List<Pair<Int, Int>>) {
    /** Kısa sürelerde 5, uzun sürelerde 15 dakika. */
    MINUTES(30, listOf(15, 30, 60, 120), MINUTES_PER_DAY / 3, listOf(30 to 5, Int.MAX_VALUE to 15)),
    OPENINGS(10, listOf(5, 10, 20, 30), 200, listOf(20 to 1, 100 to 5, Int.MAX_VALUE to 10)),
    ;

    fun format(value: Int): String = if (this == MINUTES) formatMinutes(value) else "$value kez"

    fun up(value: Int?): Int? = if (value == null || value >= max) null else value + steps.first { value < it.first }.second

    fun down(value: Int?): Int = if (value == null) max else (value - steps.first { value <= it.first }.second).coerceAtLeast(0)

    /** [value]'ya en yakın, düğmelerle ulaşılabilen değer. */
    fun near(value: Int): Int = generateSequence(steps.first().second) { up(it) }.takeWhile { it <= value }.lastOrNull() ?: steps.first().second
}

/** Haftanın her günü için ayrı sınır. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeekLimitDialog(
    title: String,
    initial: WeekLimit,
    onDismiss: () -> Unit,
    unit: LimitUnit = LimitUnit.MINUTES,
    hint: String? = null,
    onDone: (WeekLimit) -> Unit,
) {
    var limit by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Note(listOfNotNull(if (unit == LimitUnit.MINUTES) "Günlük süre." else "Günde en çok kaç kez açılabilir?", hint).joinToString(" "))
                Text("Her gün", Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    unit.quick.map { it to WeekLimit.everyDay(it) }.forEach { (value, week) ->
                        FilterChip(limit == week, onClick = { limit = week }, label = { Text(unit.format(value)) })
                    }
                }
                DayOfWeek.entries.forEach { day ->
                    DayLimitRow(shortDayName(day.value), limit.forDay(day), unit) { limit = limit.with(day, it) }
                }
                TextButton(onClick = { limit = WeekLimit.everyDay(limit.forDay(DayOfWeek.MONDAY)) }) {
                    Text("Pazartesiyi her güne uygula")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(limit); onDismiss() }) { Text("Tamam") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
private fun DayLimitRow(day: String, value: Int?, unit: LimitUnit, onChange: (Int?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(day, Modifier.width(36.dp))
        FilledTonalIconButton(onClick = { onChange(unit.down(value)) }) { Text("−") }
        Text(
            when (value) {
                null -> "sınırsız"
                0 -> "kapalı"
                else -> unit.format(value)
            },
            Modifier.weight(1f),
            textAlign = TextAlign.Center,
        )
        FilledTonalIconButton(onClick = { onChange(unit.up(value)) }) { Text("+") }
    }
}
