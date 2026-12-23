package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.core.BreakRule
import io.github.mrcan321.dijitalsaglik.core.EVERY_DAY
import io.github.mrcan321.dijitalsaglik.core.Holiday
import io.github.mrcan321.dijitalsaglik.core.Hours
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Template
import io.github.mrcan321.dijitalsaglik.core.describePolicyChanges
import io.github.mrcan321.dijitalsaglik.core.formatAppHours
import io.github.mrcan321.dijitalsaglik.core.formatClock
import io.github.mrcan321.dijitalsaglik.core.formatHoliday
import io.github.mrcan321.dijitalsaglik.core.formatHours
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.shortDayName
import io.github.mrcan321.dijitalsaglik.core.with
import io.github.mrcan321.dijitalsaglik.core.withoutOwnerRules
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// Kural düzenleyicinin mola, şablon, uygulama saati, tatil ve telefon ayarı bölümleri.

@Composable
internal fun TemplateSection(policy: Policy, label: (String) -> String, onChange: (Policy) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Template?>(null) }
    Section { SettingRow("Hazır şablondan başla", "", detail = "12 yaş altı, ergen veya sınav haftası") { picking = true } }
    if (picking) {
        ChoiceDialog("Hangi şablon?", { picking = false }) {
            Note("Uygulamadan önce neyin değişeceğini görürsün. Eklediğin gruplar, yerler ve uygulama seçimleri kalır.")
            Template.entries.forEach {
                SettingRow(it.title, "", detail = it.hint) {
                    chosen = it
                    picking = false
                }
            }
        }
    }
    chosen?.let { template ->
        val result = policy.with(template).let { if (BuildConfig.PLAY) it.withoutOwnerRules() else it }
        val changes = describePolicyChanges(policy, result, label)
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(template.title) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (changes.isEmpty()) Text("Kuralların zaten bu şablondaki gibi.") else Text("Şunlar değişecek:")
                    changes.forEach { Text("• $it") }
                }
            },
            confirmButton = {
                if (changes.isNotEmpty()) TextButton(onClick = { onChange(result); chosen = null }) { Text("Uygula") }
            },
            dismissButton = { TextButton(onClick = { chosen = null }) { Text(if (changes.isEmpty()) "Kapat" else "Vazgeç") } },
        )
    }
}

@Composable
internal fun BreakSection(policy: Policy, onChange: (Policy) -> Unit) {
    var editing by remember { mutableStateOf<BreakPart?>(null) }
    val rule = policy.breaks
    Section("Zorunlu mola") {
        SwitchRow("Uzun kullanımda mola", rule != null, detail = "Arama, SMS, harita ve banka molaya sayılmaz, molada da açık kalır.") {
            onChange(policy.copy(breaks = if (it) BreakRule() else null))
        }
        if (rule != null) {
            SettingRow("Şu kadar kullanınca", formatMinutes(rule.afterMinutes)) { editing = BreakPart.AFTER }
            SettingRow("Mola süresi", formatMinutes(rule.minutes)) { editing = BreakPart.LENGTH }
            Note("Ek süre molayı kaldırmaz.")
        }
    }
    val part = editing
    if (part != null && rule != null) {
        ChoiceDialog(part.title, { editing = null }) {
            MinuteChoice(if (part == BreakPart.AFTER) rule.afterMinutes else rule.minutes, part.options) {
                onChange(policy.copy(breaks = if (part == BreakPart.AFTER) rule.copy(afterMinutes = it) else rule.copy(minutes = it)))
                editing = null
            }
        }
    }
}

private enum class BreakPart(val title: String, val options: List<Int>) {
    AFTER("Ne kadar kullanınca?", listOf(15, 20, 30, 45, 60, 90)),
    LENGTH("Mola ne kadar sürsün?", listOf(3, 5, 10, 15, 20, 30)),
}

@Composable
internal fun AppHoursSection(policy: Policy, apps: List<InstalledApp>, label: (String) -> String, onChange: (Policy) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    Section("Uygulamaya özel saat") {
        if (policy.appHours.isEmpty()) Note("Bir uygulama yalnızca seçtiğin saatlerde açılsın. Örneğin YouTube 17.00-19.00 arası.")
        policy.appHours.entries.sortedBy { label(it.key) }.forEach { (pkg, hours) ->
            RemovableRow(label(pkg), formatAppHours(hours), pkg, { editing = pkg }) {
                onChange(policy.copy(appHours = policy.appHours - pkg))
            }
        }
        AddButton("Uygulama ekle") { picking = true }
    }
    if (picking) {
        AppPicker("Uygulama seç", apps.filter { it.packageName !in policy.appHours }, emptySet(), single = true, { picking = false }) {
            picking = false
            editing = it.first()
        }
    }
    editing?.let { pkg ->
        AppHoursDialog(label(pkg), policy.appHours[pkg] ?: listOf(Hours(17 * 60, 19 * 60)), { editing = null }) {
            onChange(policy.copy(appHours = policy.appHours + (pkg to it)))
        }
    }
}

@Composable
private fun AppHoursDialog(title: String, initial: List<Hours>, onDismiss: () -> Unit, onDone: (List<Hours>) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var editing by remember { mutableStateOf<Int?>(null) }
    val index = editing
    if (index != null) {
        HoursDialog("Açık olduğu saatler", draft.getOrNull(index) ?: Hours(10 * 60, 12 * 60), { editing = null }) { hours ->
            draft = if (index < draft.size) draft.mapIndexed { i, old -> if (i == index) hours else old } else draft + hours
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Yalnızca bu saatlerde açılır.")
                draft.forEachIndexed { i, hours ->
                    RemovableRow(formatHours(hours), "", null, { editing = i }) { draft = draft.filterIndexed { other, _ -> other != i } }
                }
                AddButton("Saat ekle") { editing = draft.size }
            }
        },
        confirmButton = { TextButton(enabled = draft.isNotEmpty(), onClick = { onDone(draft); onDismiss() }) { Text("Tamam") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
internal fun GraySection(policy: Policy, onChange: (Policy) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val hours = policy.grayHours
    Section("Renksiz ekran") {
        SwitchRow("Yatmadan önce siyah-beyaz", hours != null, detail = "Ekran renksizleşir, telefon çalışmaya devam eder.") {
            onChange(policy.copy(grayHours = if (it) Hours(21 * 60, 23 * 60) else null))
        }
        if (hours != null) SettingRow("Saatler", formatHours(hours)) { editing = true }
    }
    if (editing && hours != null) {
        HoursDialog("Renksiz ekran", hours, { editing = false }) { onChange(policy.copy(grayHours = it)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HolidaySection(policy: Policy, onChange: (Policy) -> Unit) {
    var pickingDates by remember { mutableStateOf(false) }
    val holiday = policy.holiday
    Section("Tatil") {
        if (holiday == null) {
            Note("Seçtiğin günlerde kurallar gevşer, tatil bitince kendiliğinden geri gelir. Anlık kilit ve kapalı uygulamalar tatilde de geçerlidir.")
            AddButton("Tatil ekle") { pickingDates = true }
        } else {
            RemovableRow(formatHoliday(holiday), "", null, { pickingDates = true }) { onChange(policy.copy(holiday = null)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(holiday.limitsOff, { onChange(policy.copy(holiday = holiday.copy(limitsOff = true, extraMinutes = 0))) }, { Text("Kurallar dursun") })
                listOf(30, 60, 120).forEach { minutes ->
                    FilterChip(
                        !holiday.limitsOff && holiday.extraMinutes == minutes,
                        { onChange(policy.copy(holiday = holiday.copy(limitsOff = false, extraMinutes = minutes))) },
                        { Text("+${formatMinutes(minutes)}") },
                    )
                }
            }
            if (!holiday.limitsOff) Note("Günlük süreler bu kadar uzar, saat kilitleri sürer.")
        }
    }
    if (pickingDates) {
        val state = rememberDateRangePickerState(holiday?.from?.toUtcMillis(), holiday?.to?.toUtcMillis())
        DatePickerDialog(
            onDismissRequest = { pickingDates = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedStartDateMillis != null,
                    onClick = {
                        val from = state.selectedStartDateMillis!!.toDateText()
                        val to = state.selectedEndDateMillis?.toDateText() ?: from
                        onChange(policy.copy(holiday = holiday?.copy(from = from, to = to) ?: Holiday(from, to)))
                        pickingDates = false
                    },
                ) { Text("Tamam") }
            },
            dismissButton = { TextButton(onClick = { pickingDates = false }) { Text("Vazgeç") } },
        ) {
            DateRangePicker(
                state,
                Modifier.weight(1f),
                title = { Text("Tatilin ilk ve son günü", Modifier.padding(start = 64.dp, top = 16.dp)) },
                showModeToggle = false,
            )
        }
    }
}

/** Tarih seçici günü UTC gece yarısı olarak verir. */
private fun String.toUtcMillis(): Long = LocalDate.parse(this).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toDateText(): String = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate().toString()

@Composable
internal fun PhoneSettingsSection(policy: Policy, onChange: (Policy) -> Unit) = Section("Telefon ayarları") {
    if (BuildConfig.PLAY) {
        SwitchRow(
            "Ayarları ve uygulama silmeyi kilitle",
            policy.settingsLocked,
            detail = "Kişi izinleri kapatamaz, uygulama kaldıramaz. Wi-Fi gibi ayarlara da giremez; gerekince açma koduyla 10 dakika açılır.",
        ) { onChange(policy.copy(settingsLocked = it)) }
        Note("Play Store'dan uygulama kaldırmayı ve telefonu güvenli modda açmayı engellemez. Koruma kapanırsa haber alırsın.")
        return@Section
    }
    SwitchRow("Kamerayı kapat", policy.cameraOff, detail = "Hiçbir uygulama kamerayı kullanamaz. Yalnızca belirli saatler için saat kilidine ekle.") {
        onChange(policy.copy(cameraOff = it))
    }
    SwitchRow("Uygulama yüklemeyi kapat", policy.installsBlocked, detail = "Yeni uygulama yüklenemez, yüklü olanlar da güncellenmez.") {
        onChange(policy.copy(installsBlocked = it))
    }
    SwitchRow("Uygulama silmeyi kapat", policy.uninstallsBlocked, detail = "Denetlenen kişi hiçbir uygulamayı kaldıramaz.") {
        onChange(policy.copy(uninstallsBlocked = it))
    }
}

// --- Ortak ---

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayChips(days: Set<Int>, onChange: (Set<Int>) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    EVERY_DAY.forEach { day ->
        val on = day in days
        FilterChip(on, { onChange(if (on) days - day else days + day) }, { Text(shortDayName(day)) })
    }
}

/** Günler, başlangıç ve bitiş saati. */
@Composable
private fun HoursDialog(title: String, initial: Hours, onDismiss: () -> Unit, onDone: (Hours) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var pickingStart by remember { mutableStateOf<Boolean?>(null) }
    val start = pickingStart
    if (start != null) {
        TimeDialog(if (start) "Başlangıç" else "Bitiş", if (start) draft.startMinute else draft.endMinute, { pickingStart = null }) {
            draft = if (start) draft.copy(startMinute = it) else draft.copy(endMinute = it)
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DayChips(draft.days) { draft = draft.copy(days = it) }
                SettingRow("Başlangıç", formatClock(draft.startMinute)) { pickingStart = true }
                SettingRow("Bitiş", formatClock(draft.endMinute)) { pickingStart = false }
                if (draft.endMinute <= draft.startMinute) Note("Ertesi gün biter.")
            }
        },
        confirmButton = { TextButton(enabled = draft.days.isNotEmpty(), onClick = { onDone(draft); onDismiss() }) { Text("Tamam") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
internal fun ChoiceDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat") } },
)
