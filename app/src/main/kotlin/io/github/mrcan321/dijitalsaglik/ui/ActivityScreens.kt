package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.core.ActivityPeriod
import io.github.mrcan321.dijitalsaglik.core.ActivitySummary
import io.github.mrcan321.dijitalsaglik.core.AppActivity
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.Highlight
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_MINUTE
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.UsageDay
import io.github.mrcan321.dijitalsaglik.core.UsageReport
import io.github.mrcan321.dijitalsaglik.core.WeekLimit
import io.github.mrcan321.dijitalsaglik.core.formatLimit
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.formatOpeningLimit
import io.github.mrcan321.dijitalsaglik.core.formatUsed
import io.github.mrcan321.dijitalsaglik.core.shortDayName
import io.github.mrcan321.dijitalsaglik.core.summarizeActivity
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue

/** Hangi dönemin gösterildiği. [back], kaç dönem geriye gidildiğidir. */
@Serializable
data class ActivityView(
    val period: ActivityPeriod = ActivityPeriod.WEEK,
    val back: Int = 0,
    /** Kişinin tek bir cihazı; `null` ise hepsi birlikte. */
    val device: String? = null,
) {
    fun lastDay(today: LocalDate): LocalDate = today.minusDays(back.toLong() * period.days)

    /** Karşılaştırma için önceki dönem de gerekir; gün ve hafta arasında geçerken yeniden yüklenmesin diye en az iki ay. */
    val daysNeeded: Long get() = maxOf(62L, (back + 2L) * period.days + 2)

    companion object {
        val Saver = Saver<ActivityView, String>(
            save = { CoreJson.encodeToString(serializer(), it) },
            restore = { CoreJson.decodeFromString(serializer(), it) },
        )
    }
}

/** Raporlar ve bugünün tarihi. Sıfırlama saatinden önce gün hâlâ dündür. */
@Composable
private fun rememberSummary(reports: List<UsageReport>?, policy: Policy?, view: ActivityView): ActivitySummary? {
    val today = UsageDay.at(Instant.now(), policy?.resetMinute ?: 0, ZoneId.systemDefault()).date
    return remember(reports, view, today) { reports?.let { summarizeActivity(it, view.period, view.lastDay(today), today) } }
}

private val ActivityPeriod.title
    get() = when (this) {
        ActivityPeriod.DAY -> "Gün"
        ActivityPeriod.WEEK -> "Hafta"
        ActivityPeriod.MONTH -> "Ay"
    }

private fun formatDate(date: LocalDate, pattern: String = "d MMM"): String = date.format(DateTimeFormatter.ofPattern(pattern, TURKISH))

private fun rangeText(summary: ActivitySummary): String = when {
    summary.days.size == 1 -> formatDate(summary.to, "d MMMM EEEE")
    summary.from.month == summary.to.month -> "${summary.from.dayOfMonth}-${formatDate(summary.to, "d MMMM")}"
    else -> "${formatDate(summary.from)} - ${formatDate(summary.to)}"
}

private fun changeText(change: Int?, period: ActivityPeriod): String? {
    if (change == null) return null
    val compared = if (period == ActivityPeriod.DAY) "önceki 7 günün ortalamasına" else "önceki ${period.days} güne"
    return if (change == 0) "$compared göre aynı" else "$compared göre %${change.absoluteValue} ${if (change > 0) "fazla" else "az"}"
}

/** Kişinin birden çok cihazı varsa hangisinin gösterileceği. */
fun LazyListScope.deviceChoice(names: Map<String, String>, view: ActivityView, onView: (ActivityView) -> Unit) {
    if (names.size < 2) return
    item {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(view.device == null, { onView(view.copy(device = null)) }, { Text("Bütün cihazlar") })
            names.forEach { (id, name) -> FilterChip(view.device == id, { onView(view.copy(device = id)) }, { Text(name) }) }
        }
    }
}

/** Özet sekmesi. Yönetici de denetlenen kişi de aynı özeti görür. */
fun LazyListScope.activityOverview(
    reports: List<UsageReport>?,
    policy: Policy?,
    labels: Map<String, String>,
    view: ActivityView,
    onView: (ActivityView) -> Unit,
    onApp: (String) -> Unit,
) {
    item { PeriodPicker(reports, rememberSummary(reports, policy, view), view, onView) }
    item {
        val summary = rememberSummary(reports, policy, view)
        when {
            summary == null -> LoadingNote()
            !summary.hasData -> Note("Bu dönem için veri yok. Telefon, eşleştiği günden sonrasını gönderir.")
            else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TotalsSection(summary, view.period)
                HighlightsSection(summary, view.period, labels, onApp)
                HoursSection(summary.hourSeconds, view.period)
                AppsSection(summary, view.period, labels, onApp)
                EarnedSection(summary.days.flatMap { it.report?.earned.orEmpty() })
            }
        }
    }
}

@Composable
private fun PeriodPicker(reports: List<UsageReport>?, summary: ActivitySummary?, view: ActivityView, onView: (ActivityView) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ActivityPeriod.entries.forEachIndexed { index, period ->
                SegmentedButton(
                    selected = view.period == period,
                    onClick = { onView(view.copy(period = period, back = 0)) },
                    shape = SegmentedButtonDefaults.itemShape(index, ActivityPeriod.entries.size),
                ) { Text(period.title) }
            }
        }
        if (summary != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val hasOlder = reports.orEmpty().any { LocalDate.parse(it.day) < summary.from }
                IconButton(enabled = hasOlder, onClick = { onView(view.copy(back = view.back + 1)) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Önceki")
                }
                Text(rangeText(summary), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton(enabled = view.back > 0, onClick = { onView(view.copy(back = view.back - 1)) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Sonraki")
                }
            }
        }
    }
}

@Composable
private fun TotalsSection(summary: ActivitySummary, period: ActivityPeriod) = Section {
    if (period == ActivityPeriod.DAY) {
        Column {
            Text(formatUsed(summary.totalMillis), style = MaterialTheme.typography.displaySmall)
            val limit = summary.days.single().report?.totalLimitMillis
            Note(listOfNotNull("Ekran süresi", limit?.let { "sınır ${formatUsed(it)}" }, changeText(summary.change, period)).joinToString(", "))
        }
    } else {
        Column {
            Text(formatUsed(summary.millisPerDay), style = MaterialTheme.typography.displaySmall)
            Note(listOfNotNull("Günde ortalama ekran süresi", changeText(summary.change, period)).joinToString(", "))
        }
        DayColumns(summary, "Ekran süresi", ::minuteTicks, { formatUsed(it) }) { it.totalMillis }
        Note("Toplam ${formatUsed(summary.totalMillis)}")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Figure("Uygulama açma", summary.openings, null, Modifier.weight(1f))
        Figure("Kilit açma", summary.unlocks, summary.unlocksPerDay.takeIf { period != ActivityPeriod.DAY }, Modifier.weight(1f))
    }
}

@Composable
private fun Figure(label: String, value: Int, perDay: Int?, modifier: Modifier) = Column(modifier) {
    Text("$value kez", style = MaterialTheme.typography.titleLarge)
    Note(label + (perDay?.let { ", günde $it" } ?: ""))
}

@Composable
private fun HighlightsSection(summary: ActivitySummary, period: ActivityPeriod, labels: Map<String, String>, onApp: (String) -> Unit) {
    if (summary.highlights.isEmpty()) return
    val perDay = if (period == ActivityPeriod.DAY) "" else "günde ortalama "
    Section("Dikkat çekenler", highlight = true) {
        summary.highlights.forEach { highlight ->
            when (highlight) {
                is Highlight.OftenOpened -> UsageRow(
                    labels[highlight.packageName] ?: highlight.packageName, "", highlight.packageName,
                    detail = "En sık açılan: $perDay${highlight.perDay} kez",
                ) { onApp(highlight.packageName) }
                is Highlight.Rising -> UsageRow(
                    labels[highlight.packageName] ?: highlight.packageName, "", highlight.packageName,
                    detail = "En çok artan: ${changeText(highlight.change, period)}",
                ) { onApp(highlight.packageName) }
                is Highlight.AtNight -> UsageRow(
                    "Gece kullanımı", "", detail = "23.00-06.00 arası $perDay${formatMinutes(highlight.minutesPerDay)}",
                )
            }
        }
    }
}

@Composable
private fun HoursSection(hourSeconds: List<Int>, period: ActivityPeriod) {
    if (hourSeconds.all { it == 0 }) return
    Section(if (period == ActivityPeriod.DAY) "Günün saatleri" else "Günün saatleri, ortalama") {
        ColumnChart(
            values = hourSeconds.map { it * 1000L },
            axisLabels = List(24) { if (it % 6 == 0) "%02d".format(it) else null },
            names = List(24) { "%02d.00-%02d.00".format(it, (it + 1) % 24) },
            title = "Saatlere göre kullanım",
            ticks = ::minuteTicks,
            format = ::formatUsed,
        )
    }
}

private enum class Metric(val title: String) { TIME("Süre"), OPENINGS("Açma sayısı") }

@Composable
private fun AppsSection(summary: ActivitySummary, period: ActivityPeriod, labels: Map<String, String>, onApp: (String) -> Unit) {
    var metric by remember { mutableStateOf(Metric.TIME) }
    Section("Uygulamalar") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric.entries.forEach { FilterChip(metric == it, { metric = it }, { Text(it.title) }) }
        }
        fun valueOf(app: AppActivity) = if (metric == Metric.TIME) app.millis else app.openings.toLong()
        val sorted = summary.apps.filter { valueOf(it) >= if (metric == Metric.TIME) MILLIS_PER_MINUTE else 1 }.sortedByDescending(::valueOf)
        val most = sorted.firstOrNull()?.let(::valueOf) ?: 1
        if (sorted.isEmpty()) Note("Bu dönemde kayda değer kullanım yok.")
        sorted.forEach { app ->
            val average = when {
                period == ActivityPeriod.DAY -> null
                metric == Metric.TIME -> "günde ${formatUsed(app.millisPerDay)}"
                else -> "günde ${app.openingsPerDay} kez"
            }
            val other = if (metric == Metric.TIME) "${app.openings} kez açıldı" else formatUsed(app.millis)
            UsageRow(
                labels[app.packageName] ?: app.packageName,
                if (metric == Metric.TIME) formatUsed(app.millis) else "${app.openings} kez",
                app.packageName,
                detail = listOfNotNull(average, other).joinToString(" · ").replaceFirstChar { it.uppercase(TURKISH) },
                progress = valueOf(app).toFloat() / most,
            ) { onApp(app.packageName) }
        }
    }
}

/** Dönemin her günü için bir çubuk. */
@Composable
private fun DayColumns(
    summary: ActivitySummary,
    title: String,
    ticks: (Long) -> List<Long>,
    format: (Long) -> String,
    value: (UsageReport) -> Long,
) = ColumnChart(
    values = summary.days.map { day -> day.report?.let(value) },
    axisLabels = summary.days.mapIndexed { index, day ->
        when {
            summary.days.size <= 7 -> shortDayName(day.date.dayOfWeek.value)
            (summary.days.lastIndex - index) % 7 == 0 -> formatDate(day.date)
            else -> null
        }
    },
    names = summary.days.map { formatDate(it.date, "d MMMM EEEE") },
    title = title,
    ticks = ticks,
    format = format,
)

/** Tek uygulamanın ayrıntısı. Yönetici buradan doğrudan sınır koyar. */
@Composable
fun AppActivityScreen(app: App, nav: Navigator, deviceId: String?, packageName: String, initial: ActivityView) {
    var view by rememberSaveable(stateSaver = ActivityView.Saver) { mutableStateOf(initial) }
    val own by app.store.state.collectAsStateWithLifecycle()
    val device = deviceId?.let { visibleDevice(app, it) }
    val siblings = if (deviceId == null) own.siblings.keys.toList() else device?.rulesGroup.orEmpty()
    val reports = cloudState(app, "kullanım", siblings, view.device.orEmpty(), view.daysNeeded) { uid ->
        app.cloud.usage(view.device?.let(::listOf) ?: (listOf(deviceId ?: uid) + siblings).distinct(), view.daysNeeded)
    }
    val policy = if (deviceId == null) own.policy else cloudState(app, "kurallar", deviceId) { app.cloud.policy(deviceId) }
    val apps = if (deviceId == null) {
        ownApps(app, siblings)
    } else {
        cloudState(app, "uygulamalar", siblings) { app.cloud.apps((listOf(deviceId) + siblings).distinct()) }.orEmpty()
    }
    val summary = rememberSummary(reports, policy, view)
    val usage = summary?.apps?.firstOrNull { it.packageName == packageName }
    val label = apps.firstOrNull { it.packageName == packageName }?.label ?: packageName

    Page(label, onBack = nav::back) {
        item { PeriodPicker(reports, summary, view) { view = it } }
        when {
            summary == null -> item { LoadingNote() }
            usage == null -> item { Note("Bu dönemde $label kullanılmamış.") }
            else -> {
                item { AppTime(summary, usage, view.period) }
                item { AppOpenings(summary, usage, view.period) }
                item { HoursSection(summary.hourSecondsOf(packageName), view.period) }
            }
        }
        if (policy != null) item { AppLimitCard(app, device, packageName, label, policy, usage, view.period) }
    }
}

@Composable
private fun AppTime(summary: ActivitySummary, usage: AppActivity, period: ActivityPeriod) = Section("Süre") {
    Column {
        Text(formatUsed(if (period == ActivityPeriod.DAY) usage.millis else usage.millisPerDay), style = MaterialTheme.typography.displaySmall)
        val name = if (period == ActivityPeriod.DAY) "Gün boyunca" else "Günde ortalama, toplam ${formatUsed(usage.millis)}"
        Note(listOfNotNull(name, changeText(usage.change, period)).joinToString(", "))
    }
    if (period != ActivityPeriod.DAY) {
        DayColumns(summary, "Süre", ::minuteTicks, { formatUsed(it) }) { it.byPackage[usage.packageName] ?: 0 }
    }
}

private fun formatShort(millis: Long): String =
    if (millis < MILLIS_PER_MINUTE) "${millis / 1000} sn" else formatUsed(millis)

@Composable
private fun AppOpenings(summary: ActivitySummary, usage: AppActivity, period: ActivityPeriod) = Section("Açma sayısı") {
    Column {
        val day = period == ActivityPeriod.DAY
        Text("${if (day) usage.openings else usage.openingsPerDay} kez", style = MaterialTheme.typography.displaySmall)
        Note(if (day) "Gün boyunca" else "Günde ortalama, toplam ${usage.openings} kez")
    }
    if (period != ActivityPeriod.DAY) {
        DayColumns(summary, "Açma sayısı", ::countTicks, { "$it kez" }) { (it.openings[usage.packageName] ?: 0).toLong() }
    }
    if (usage.openings > 0) Note("Bir açılış ortalama ${formatShort(usage.millis / usage.openings)} sürüyor. 30 saniye içinde geri dönmek yeni açma sayılmaz.")
}

@Composable
private fun AppLimitCard(
    app: App,
    device: DeviceDoc?,
    packageName: String,
    label: String,
    policy: Policy,
    usage: AppActivity?,
    period: ActivityPeriod,
) {
    val time = policy.appLimits[packageName]
    val openings = policy.openingLimits[packageName]
    if (device == null || !device.can(Power.RULES)) {
        if (time != null || openings != null) {
            Section("Sınırlar") {
                UsageRow("Günlük süre", "", detail = formatLimit(time))
                UsageRow("Günlük açma sayısı", "", detail = formatOpeningLimit(openings))
            }
        }
        return
    }
    val action = rememberAction()
    var editing by remember { mutableStateOf<LimitUnit?>(null) }
    Section("Sınır koy") {
        SettingRow("Günlük süre", formatLimit(time)) { if (!action.busy) editing = LimitUnit.MINUTES }
        SettingRow("Günlük açma sayısı", formatOpeningLimit(openings)) { if (!action.busy) editing = LimitUnit.OPENINGS }
        Note("Hemen geçerli olur, kişi sınırı kendi telefonunda görür.")
        ErrorText(action.error)
        action.done?.let { Note(it) }
    }
    editing?.let { unit ->
        val average = usage?.let { if (unit == LimitUnit.MINUTES) (it.millisPerDay / MILLIS_PER_MINUTE).toInt() else it.openingsPerDay }
        WeekLimitDialog(
            label,
            (if (unit == LimitUnit.MINUTES) time else openings) ?: WeekLimit.everyDay(unit.near(average ?: unit.usual)),
            { editing = null },
            unit = unit,
            hint = average?.takeIf { it > 0 && period != ActivityPeriod.DAY }?.let { "Şu an günde ortalama ${unit.format(it)}." },
        ) { limit ->
            action.run("Sınır kaydedildi.") {
                app.cloud.changePolicy(device, { if (it == packageName) label else it }) { current ->
                    if (unit == LimitUnit.MINUTES) current.withAppLimit(packageName, limit) else current.withOpeningLimit(packageName, limit)
                }
            }
        }
    }
}

fun Policy.withAppLimit(packageName: String, limit: WeekLimit): Policy =
    copy(appLimits = if (limit.isUnlimited) appLimits - packageName else appLimits + (packageName to limit))

fun Policy.withOpeningLimit(packageName: String, limit: WeekLimit): Policy =
    copy(openingLimits = if (limit.isUnlimited) openingLimits - packageName else openingLimits + (packageName to limit))

/** Denetlenen kişinin kendi özeti: yöneticisinin gördüğünün aynısı. */
/** Bu telefonun ve aynı kişinin diğer cihazlarının uygulamaları. */
@Composable
private fun ownApps(app: App, siblings: List<String>): List<InstalledApp> {
    val here by app.supervisor.apps.collectAsStateWithLifecycle()
    return here + cloudState(app, "uygulamalar", siblings) { app.cloud.apps(siblings) }.orEmpty()
}

@Composable
fun MyActivityScreen(app: App, nav: Navigator) {
    val state by app.store.state.collectAsStateWithLifecycle()
    var view by rememberSaveable(stateSaver = ActivityView.Saver) { mutableStateOf(ActivityView()) }
    val siblings = state.siblings.keys.toList()
    val apps = ownApps(app, siblings)
    val reports = cloudState(app, "kullanım", siblings, view.device.orEmpty(), view.daysNeeded) { uid ->
        app.cloud.usage(view.device?.let(::listOf) ?: (listOf(uid) + siblings), view.daysNeeded)
    }
    Page("Kullanım özetim", onBack = nav::back) {
        app.cloud.uid?.let { uid -> deviceChoice(mapOf(uid to "Bu cihaz") + state.siblings, view) { view = it } }
        activityOverview(reports, state.policy, apps.associate { it.packageName to it.label }, view, { view = it }) {
            nav.open(Screen.AppActivity(null, it, view))
        }
        item { Note("${state.managerName ?: "Yöneticin"} de bu özeti görür.") }
    }
}
