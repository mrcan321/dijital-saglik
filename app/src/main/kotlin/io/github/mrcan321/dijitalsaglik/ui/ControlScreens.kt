package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.cloud.Cloud
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.cloud.Message
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.Bonus
import io.github.mrcan321.dijitalsaglik.core.InstantBlock
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_MINUTE
import io.github.mrcan321.dijitalsaglik.core.OfflineCode
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RingCommand
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.core.UsageDay
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.isActive
import io.github.mrcan321.dijitalsaglik.core.isInForce
import io.github.mrcan321.dijitalsaglik.core.nextClockTime
import io.github.mrcan321.dijitalsaglik.core.without
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import io.github.mrcan321.dijitalsaglik.device.Supervisor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Bir düğmenin başlattığı ve ekranda sonucu gösterilen iş. */
class Action(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var done by mutableStateOf<String?>(null)
        private set

    fun run(success: String? = null, action: suspend () -> Unit) {
        busy = true
        error = null
        done = null
        scope.launch {
            try {
                action()
                done = success
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = userMessage(e)
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberAction(): Action {
    val scope = rememberCoroutineScope()
    return remember { Action(scope) }
}

@Composable
internal fun ActionResult(action: Action) {
    ErrorText(action.error)
    action.done?.let { Note(it) }
}

/** Süreli kilitler ekran açıkken bitince görünüm yenilensin. */
@Composable
fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

internal fun clockOf(millis: Long): String {
    val at = Instant.ofEpochMilli(millis)
    val day = at.atZone(ZoneId.systemDefault()).toLocalDate()
    return (if (day == LocalDate.now().plusDays(1)) "Yarın saat " else "Saat ") + clock(at)
}

/** Denetlenen kişinin gördüğü cümle. */
fun untilText(untilMillis: Long?): String =
    if (untilMillis == null) "Yöneticin açınca açılır." else "${clockOf(untilMillis)} olunca açılır."

// --- Yönetici ---

/** Geçerli kilit. Telefonda kodla açılmış olan artık geçerli değildir. */
fun currentLock(device: DeviceDoc, control: RemoteControl?, now: Long): InstantLock? =
    control?.lock?.takeIf { it.isInForce(now) && it.id !in device.ack.opened }

fun lockStatus(device: DeviceDoc, lock: InstantLock, now: Long): String = when {
    device.ack.lock != lock.id -> "Kilit gönderildi, telefona ulaşması bekleniyor."
    !lock.isActive(now) -> "${clockOf(lock.startsAtMillis)} olunca kilitlenecek."
    lock.untilMillis == null -> "Kilitli, sen açana kadar."
    else -> "Kilitli. ${clockOf(lock.untilMillis!!)} olunca açılacak."
}

private const val COUNTDOWN_MINUTES = 2
internal const val MORNING_MINUTE = 7 * 60

fun newLock(delayed: Boolean = false, note: String = "", until: (startsAt: Long) -> Long? = { null }): InstantLock {
    val now = System.currentTimeMillis()
    val starts = if (delayed) now + COUNTDOWN_MINUTES * MILLIS_PER_MINUTE else now
    return InstantLock(UUID.randomUUID().toString(), now, starts, until(starts), note)
}

/** Dokununca hemen çalışan, basılı tutunca seçenek açan düğme. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HoldButton(text: String, enabled: Boolean, tonal: Boolean = false, onHold: () -> Unit, onClick: () -> Unit) {
    val colors = if (tonal) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors()
    Surface(
        modifier = Modifier.clip(ButtonDefaults.shape).combinedClickable(
            enabled = enabled,
            role = Role.Button,
            onLongClickLabel = "Süre ve not seç",
            onLongClick = onHold,
            onClick = onClick,
        ),
        shape = ButtonDefaults.shape,
        color = if (enabled) colors.containerColor else colors.disabledContainerColor,
        contentColor = if (enabled) colors.contentColor else colors.disabledContentColor,
    ) {
        Box(Modifier.defaultMinSize(minHeight = 40.dp).padding(horizontal = 20.dp, vertical = 10.dp), Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** İki kilit düğmesi. [onLock] tek telefon veya hepsi için kullanılır. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LockButtons(enabled: Boolean, onLock: (InstantLock) -> Unit) {
    var choosing by remember { mutableStateOf<Boolean?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HoldButton("Hemen kilitle", enabled, onHold = { choosing = false }) { onLock(newLock()) }
        HoldButton("$COUNTDOWN_MINUTES dk sonra kilitle", enabled, tonal = true, onHold = { choosing = true }) { onLock(newLock(delayed = true)) }
    }
    choosing?.let { delayed -> LockDialog(delayed, { choosing = null }) { onLock(it) } }
}

private val LOCK_NOTES = listOf("Yemek hazır, gel", "Uyku vakti", "Ödev zamanı")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LockDialog(initiallyDelayed: Boolean, onDismiss: () -> Unit, onLock: (InstantLock) -> Unit) {
    var delayed by remember { mutableStateOf(initiallyDelayed) }
    var minutes by remember { mutableIntStateOf(0) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Telefonu kilitle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Ne zaman?")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!delayed, { delayed = false }, { Text("Hemen") })
                    FilterChip(delayed, { delayed = true }, { Text("$COUNTDOWN_MINUTES dakika sonra") })
                }
                Text("Ne zamana kadar?")
                UntilChoice(minutes, UNTIL_MORNING to "Sabah 07.00") { minutes = it }
                OutlinedTextField(
                    note,
                    { note = it.take(200) },
                    label = { Text("Not (istersen)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LOCK_NOTES.forEach { SuggestionChip({ note = it }, { Text(it) }) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onLock(
                    newLock(delayed, note.trim()) { starts ->
                        when (minutes) {
                            0 -> null
                            UNTIL_MORNING ->
                                nextClockTime(Instant.ofEpochMilli(starts), MORNING_MINUTE, ZoneId.systemDefault()).toEpochMilli()
                            else -> starts + minutes * MILLIS_PER_MINUTE
                        }
                    },
                )
                onDismiss()
            }) { Text("Kilitle") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

internal const val UNTIL_MORNING = -1
private const val UNTIL_DAY_END = -2

/** 0: yönetici açana kadar. [special]: "sabaha kadar" gibi saate bağlı seçenek. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UntilChoice(selected: Int, special: Pair<Int, String>, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected == 0, { onSelect(0) }, { Text("Ben açana kadar") })
        listOf(15, 30, 60, 120).forEach { FilterChip(selected == it, { onSelect(it) }, { Text(formatMinutes(it)) }) }
        FilterChip(selected == special.first, { onSelect(special.first) }, { Text(special.second) })
    }
}

fun LazyListScope.controlTab(
    app: App,
    nav: Navigator,
    device: DeviceDoc,
    control: RemoteControl?,
    policy: Policy?,
    apps: List<InstalledApp>,
    hasOthers: Boolean,
) {
    if (device.protection != "active") {
        item { Note("Komutlar, telefonda koruma açıkken gönderilebilir.") }
        return
    }
    if (device.ack.sos != null) {
        item { SosSection(app, device, control, onMap = { nav.open(Screen.Map(device.id)) }.takeIf { device.can(Power.LOCATION) }) }
    }
    if (device.ack.lockWorks == false) {
        item { ErrorText("Kurallar uygulanamıyor: telefonda erişilebilirlik izni kapatılmış. Dijital Sağlık açılıp izin yeniden verilmeli.") }
    }
    if (device.ack.clockWorks == false) {
        item { Note("Telefonun saati elle ayarlanmış. Otomatik saat açılıp doğrulanana kadar uygulamalar kapalı, kullanım özeti de güncellenmez.") }
    }
    if (device.ack.otherProfile == true) {
        item { Note("Telefonda ikinci bir alan var: Gizli Alan, iş profili veya kopya uygulama. Oradaki uygulamaların süresi sayılmaz, yeni yüklenenler onay beklemez. Telefon ayarlarından kaldırabilir, yeniden açılmaması için kurallardaki ayar kilidini kullanabilirsin.") }
    }
    if (device.ack.locationWorks == false) {
        item { Note("Konum alınamıyor: telefonda konum izni verilmemiş veya konum kapatılmış.") }
    }
    if (device.ack.modesWork == false) {
        val old = if (BuildConfig.PLAY) " veya telefonun Android sürümü 15'ten eski" else ""
        item { Note("Bildirim sessizliği ve renksiz ekran çalışmıyor: telefonda Rahatsız Etme erişimi kapatılmış$old.") }
    }
    if (device.can(Power.LOCK)) {
        item { LockSection(app, device, control) }
        item { BlocksSection(app, device, control, policy, apps) }
        if (!BuildConfig.PLAY) item { InternetSection(app, device, control) }
    }
    if (device.can(Power.REQUESTS)) item { BonusSection(app, device, policy, apps) }
    item { MoreSection(app, nav, device, control, policy, hasOthers) }
}

@Composable
private fun LockSection(app: App, device: DeviceDoc, control: RemoteControl?) {
    val action = rememberAction()
    val now = rememberNow()
    val lock = currentLock(device, control, now)
    Section(if (lock == null) "Telefonu kilitle" else "Anlık kilit", highlight = lock != null) {
        if (lock == null) {
            LockButtons(!action.busy) { action.run { app.cloud.setLock(device, it) } }
            Note("Dokununca sen açana kadar kilitlenir. Süre veya not seçmek için düğmeyi basılı tut.")
            if (device.commandGroup.size > 1) Note("${device.siblings.values.joinToString(", ")} da birlikte kilitlenir. Uygulama kapatma ve interneti durdurma da hepsinde geçerlidir.")
        } else {
            Text(lockStatus(device, lock, now))
            if (lock.note.isNotEmpty()) Text("“${lock.note}”")
            Button(enabled = !action.busy, onClick = { action.run { app.cloud.setLock(device, null) } }) {
                Text(if (lock.isActive(now)) "Kilidi aç" else "Kilitlemekten vazgeç")
            }
        }
        ActionResult(action)
    }
}

@Composable
private fun BlocksSection(app: App, device: DeviceDoc, control: RemoteControl?, policy: Policy?, apps: List<InstalledApp>) {
    val action = rememberAction()
    val now = rememberNow()
    var adding by remember { mutableStateOf(false) }
    Section("Bir uygulamayı kapat") {
        val blocks = control?.without(device.ack.opened)?.blocks.orEmpty().filter { it.isActive(now) }
        if (blocks.isEmpty()) Note("Telefon açık kalır, yalnızca seçtiğin uygulama veya grup kapanır.")
        blocks.forEach { block ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(block.label, style = MaterialTheme.typography.bodyLarge)
                    Note(block.untilMillis?.let { "${clockOf(it)} olunca açılacak." } ?: "Sen açana kadar kapalı.")
                }
                OutlinedButton(enabled = !action.busy, onClick = {
                    action.run { app.cloud.changeBlocks(device) { list -> list.filter { it.id != block.id } } }
                }) { Text("Aç") }
            }
        }
        OutlinedButton(enabled = !action.busy && policy != null, onClick = { adding = true }) { Text("Uygulama veya grup seç") }
        ActionResult(action)
    }
    if (adding && policy != null) {
        BlockDialog(policy, apps, { adding = false }) { target, label, until ->
            val block = InstantBlock(UUID.randomUUID().toString(), target, label, System.currentTimeMillis(), until)
            action.run { app.cloud.changeBlocks(device) { list -> list.filter { it.target != target } + block } }
        }
    }
}

@Composable
private fun BlockDialog(policy: Policy, apps: List<InstalledApp>, onDismiss: () -> Unit, onDone: (TimeTarget, String, Long?) -> Unit) {
    var target by remember { mutableStateOf<Pair<TimeTarget, String>?>(null) }
    var minutes by remember { mutableIntStateOf(60) }
    var picking by remember { mutableStateOf(policy.groups.isEmpty()) }
    if (picking) {
        val closable = apps.filter { it.kind != AppKind.CORE && it.kind != AppKind.PHONE }
        AppPicker("Uygulama seç", closable, emptySet(), single = true, { if (policy.groups.isEmpty()) onDismiss() else picking = false }) { chosen ->
            val pkg = chosen.first()
            target = TimeTarget(TargetType.APP, pkg) to (apps.firstOrNull { it.packageName == pkg }?.label ?: pkg)
            picking = false
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Şimdi kapat") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TargetChips(
                    policy.groups.map { TimeTarget(TargetType.GROUP, it.id) to it.name } +
                        listOfNotNull(target?.takeIf { it.first.type == TargetType.APP }),
                    target?.first,
                ) { target = it }
                TextButton(onClick = { picking = true }) { Text("Uygulama seç") }
                Text("Ne zamana kadar?")
                UntilChoice(minutes, UNTIL_DAY_END to "Bugünün sonu") { minutes = it }
            }
        },
        confirmButton = {
            TextButton(enabled = target != null, onClick = {
                val now = Instant.now()
                val until = when (minutes) {
                    0 -> null
                    UNTIL_DAY_END -> UsageDay.at(now, policy.resetMinute, ZoneId.systemDefault()).end.toEpochMilli()
                    else -> now.toEpochMilli() + minutes * MILLIS_PER_MINUTE
                }
                onDone(target!!.first, target!!.second, until)
                onDismiss()
            }) { Text("Kapat") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TargetChips(choices: List<Pair<TimeTarget, String>>, selected: TimeTarget?, onSelect: (Pair<TimeTarget, String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { FilterChip(it.first == selected, { onSelect(it) }, { Text(it.second) }) }
    }
}

@Composable
private fun BonusSection(app: App, device: DeviceDoc, policy: Policy?, apps: List<InstalledApp>) {
    val action = rememberAction()
    var giving by remember { mutableStateOf(false) }
    Section("Ek süre ver") {
        Note("İstek beklemeden süre hediye et. Bugün geçerlidir, asıl süre dolunca harcanır." + if (device.siblings.isEmpty()) "" else " Yalnızca bu cihazda kullanılır.")
        OutlinedButton(enabled = !action.busy && policy != null, onClick = { giving = true }) { Text("Süre ver") }
        ActionResult(action)
    }
    if (giving && policy != null) {
        BonusDialog(policy, apps, { giving = false }) { bonus ->
            action.run("${bonus.label}: ${formatMinutes(bonus.minutes)} verildi.") { app.cloud.giveBonus(device, bonus) }
        }
    }
}

@Composable
private fun BonusDialog(policy: Policy, apps: List<InstalledApp>, onDismiss: () -> Unit, onDone: (Bonus) -> Unit) {
    val choices = listOf(TimeTarget(TargetType.DEVICE) to "Telefonun tamamı") +
        policy.groups.map { TimeTarget(TargetType.GROUP, it.id) to it.name } +
        policy.appLimits.keys.map { pkg -> TimeTarget(TargetType.APP, pkg) to (apps.firstOrNull { it.packageName == pkg }?.label ?: pkg) }
    var target by remember { mutableStateOf(choices.first()) }
    var minutes by remember { mutableIntStateOf(30) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ek süre ver") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TargetChips(choices, target.first) { target = it }
                MinuteChoice(minutes) { minutes = it }
                OutlinedTextField(note, { note = it.take(200) }, label = { Text("Not (istersen)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val now = System.currentTimeMillis()
                onDone(Bonus(UUID.randomUUID().toString(), target.first, minutes, now, target.second, note.trim()))
                onDismiss()
            }) { Text("${formatMinutes(minutes)} ver") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
private fun MoreSection(app: App, nav: Navigator, device: DeviceDoc, control: RemoteControl?, policy: Policy?, hasOthers: Boolean) {
    val action = rememberAction()
    var showCode by remember { mutableStateOf(false) }
    val ring = control?.ring
    val ringing = ring != null && ring.id != device.ack.ringStopped
    Section("Diğer") {
        if (device.can(Power.LOCATION)) {
            SettingRow("Konum", if (policy?.locationOn == true) "" else "kapalı", detail = "Son yeri, rotası ve yerlere bağlı kurallar.") {
                nav.open(Screen.Map(device.id))
            }
        }
        if (device.access.isOwner) {
            SettingRow("Mesaj gönder", if (!BuildConfig.PLAY || policy?.messaging == true) "" else "kapalı") { nav.open(Screen.Messages(device.id)) }
        }
        if (device.can(Power.LOCK)) SettingRow(
            if (ringing) "Çalmayı durdur" else "Telefonu çaldır",
            "",
            detail = when {
                !ringing -> "Sessizde olsa bile en çok 2 dakika çalar."
                device.ack.ring == ring!!.id -> "Çalıyor."
                else -> "Gönderildi, telefona ulaşması bekleniyor."
            },
        ) {
            action.run {
                app.cloud.setRing(device, if (ringing) null else RingCommand(UUID.randomUUID().toString(), System.currentTimeMillis()))
            }
        }
        if (device.access.isOwner) {
            SettingRow("Açma kodu göster", "", detail = "Telefon internetsizken okuyacağın kod.") { showCode = true }
            val deputies = device.deputies.filter { it.isActive(System.currentTimeMillis()) }
            SettingRow(
                "Geçici vekil",
                if (deputies.isEmpty()) "yok" else deputies.joinToString(", ") { it.name },
                detail = "Sen yokken isteklere cevap verecek birine bir süreliğine yetki ver.",
            ) { nav.open(Screen.Deputies(device.id)) }
            if (hasOthers) {
                SettingRow(
                    "Aynı kişinin diğer cihazı",
                    if (device.siblings.isEmpty()) "yok" else device.siblings.values.joinToString(", "),
                    detail = "Telefonu ve tableti bağla, süreler birlikte sayılsın.",
                ) { nav.open(Screen.LinkedDevices(device.id)) }
            }
        } else {
            val me = device.deputies.firstOrNull { it.uid == app.cloud.uid }
            SettingRow("Vekillikten ayrıl", "", detail = "Bu telefonla ilgili bütün yetkilerin kalkar.") {
                if (me != null) action.run { app.cloud.endDeputy(device, me) }
            }
        }
        ActionResult(action)
    }
    if (showCode) OfflineCodeDialog(app, device) { showCode = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfflineCodeDialog(app: App, device: DeviceDoc, onDismiss: () -> Unit) {
    val secret = cloudState(app, "anahtar", device.id) { app.cloud.secret(device.id) }
    var action by remember { mutableIntStateOf(0) }
    val now = rememberNow()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Açma kodu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OfflineCode.ACTIONS.forEach { minutes ->
                        FilterChip(action == minutes, { action = minutes }, { Text(if (minutes == 0) "Kilidi aç" else formatMinutes(minutes)) })
                    }
                }
                if (secret == null) {
                    LoadingNote()
                } else {
                    Text(
                        OfflineCode.create(secret, action, now).chunked(3).joinToString(" "),
                        fontSize = 40.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Note(
                    (if (action == 0) "Anlık kilidi${if (BuildConfig.PLAY) " ve ${Supervisor.SETTINGS_OPEN_MINUTES} dakikalığına kilitli ayarları" else ""} açar." else "Telefonun tamamına ${formatMinutes(action)} verir, anlık kilidi açmaz.") +
                        " Kişi bunu Dijital Sağlık > Açma kodu gir ekranına yazar. En az ${OfflineCode.VALID_MINUTES} dakika geçerli, bir kez kullanılır.",
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tamam") } },
    )
}

/** Birden çok kişi varsa hepsine birden. @param people her kişinin cihazları */
@Composable
fun EveryoneSection(app: App, people: List<List<DeviceDoc>>, controls: Map<String, RemoteControl>) {
    val active = people.map { it.first() }
    val action = rememberAction()
    val now = rememberNow()
    val locked = people.filter { own -> own.any { currentLock(it, controls[it.id], now) != null } }.map { it.first() }

    fun send(targets: List<DeviceDoc>, lock: InstantLock?) = action.run {
        val failed = targets.mapNotNull { device -> runCatching { app.cloud.setLock(device, lock) }.exceptionOrNull()?.let { device to it } }
        failed.firstOrNull()?.let { (_, cause) ->
            if (failed.size == targets.size) throw cause
            throw io.github.mrcan321.dijitalsaglik.cloud.CloudException("Şunlara gönderilemedi: ${failed.joinToString(", ") { it.first.name }}")
        }
    }
    Section("Hepsi birden") {
        if (locked.size < active.size) LockButtons(!action.busy) { send(active - locked.toSet(), it) }
        if (locked.isNotEmpty()) {
            OutlinedButton(enabled = !action.busy, onClick = { send(locked, null) }) { Text("Hepsinin kilidini aç") }
        }
        ActionResult(action)
    }
}

/** Kendi telefonu kilitli olan yönetici başkasını yönetemez. */
@Composable
fun ManagingLockedScreen(nav: Navigator) = Page("Yönettiklerim", bottomBar = { RoleBar(nav) }) {
    item {
        Section("Telefonun kilitli", highlight = true) {
            Text("Kilit açılana kadar başkasının telefonunu yönetemezsin. Gelen istekler bekler.")
        }
    }
}

// --- Mesajlar: iki taraf da aynı ekranı kullanır ---

private val MANAGER_PRESETS = listOf("Yemek hazır", "Beni ara", "Neredesin?", "Eve gel", "Telefonu bırak")
private val DEVICE_PRESETS = listOf("Tamam", "Geliyorum", "Yoldayım, arıyorum", "Beni arar mısın?", "Birazdan bırakıyorum")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessagesScreen(app: App, nav: Navigator, deviceId: String?) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val messages: List<Message>? = cloudState(app, "mesajlar", deviceId.orEmpty(), state.managerUid.orEmpty()) { uid ->
        app.cloud.messages(deviceId ?: uid, if (deviceId == null) state.managerUid.orEmpty() else uid)
    }
    var text by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(messages) { app.notifier.cancelMessages(deviceId) }

    fun send(message: String) {
        val uid = app.cloud.uid ?: return
        app.cloud.sendMessage(deviceId ?: uid, if (deviceId == null) state.managerUid ?: return else uid, message)
    }

    // Yönetici tarafında açma kapama vardır; çocuk yalnızca açıksa yazar.
    val policy = if (BuildConfig.PLAY && deviceId != null) cloudState(app, "kurallar", deviceId) { app.cloud.policy(deviceId) } else null
    val writes = if (deviceId == null) state.writesFreely else !BuildConfig.PLAY || policy?.messaging == true

    Page("Mesajlar", onBack = nav::back) {
        if (policy != null) item { MessagingSwitch(app, deviceId.orEmpty(), policy.messaging) }
        if (deviceId == null && !writes) item { Section { Text("Yöneticin mesajlaşmayı açmadı. Açarsa buradan yazabilirsin.") } }
        if (deviceId == null && writes && state.mustReadSafety) {
            item { SafetySection(app) }
        } else if (writes) item {
            Section {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (if (deviceId == null) DEVICE_PRESETS else MANAGER_PRESETS).forEach { SuggestionChip({ send(it) }, { Text(it) }) }
                }
                OutlinedTextField(
                    text,
                    { text = it.take(Cloud.MESSAGE_LENGTH) },
                    label = { Text(if (deviceId == null) "${state.managerName ?: "Yöneticin"} için mesaj" else "Mesajın") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(enabled = text.isNotBlank(), onClick = { send(text.trim()); text = "" }) { Text("Gönder") }
            }
        }
        when {
            messages == null -> item { LoadingNote() }
            messages.isEmpty() -> item { Note("Henüz mesaj yok. Mesajlar ${Cloud.MESSAGE_DAYS} gün sonra silinir.") }
            else -> {
                items(messages.size, key = { messages[it].id }) { MessageRow(messages[it], mine = messages[it].fromManager == (deviceId != null)) }
                item { Note("Mesajlar ${Cloud.MESSAGE_DAYS} gün sonra silinir.") }
            }
        }
    }
}

/** Play sürümünde yazışma, ebeveyn açana kadar kapalıdır. */
@Composable
private fun MessagingSwitch(app: App, deviceId: String, on: Boolean) {
    val device = visibleDevice(app, deviceId)
    val action = rememberAction()
    fun set(messaging: Boolean) {
        if (device != null) action.run { app.cloud.changePolicy(device, { it }) { it.copy(messaging = messaging) } }
    }
    Section(if (on) null else "Mesajlaşma kapalı") {
        if (on) {
            TextButton(enabled = !action.busy && device != null, onClick = { set(false) }) { Text("Mesajlaşmayı kapat") }
        } else {
            Text("Açınca çocuğun sana mesaj yazabilir, isteklerine kendi cümlesiyle sebep ekleyebilir. Mesajları yalnızca ikiniz görürsünüz.")
            Note("Çocuğuna, ilk yazısından önce internette güvende kalmayla ilgili kısa bir hatırlatma gösterilir. İstediğin an kapatabilirsin.")
            Button(enabled = !action.busy && device != null, onClick = { set(true) }) { Text("Mesajlaşmayı aç") }
        }
        ErrorText(action.error)
    }
}

@Composable
private fun MessageRow(message: Message, mine: Boolean) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.padding(start = if (mine) 48.dp else 0.dp, end = if (mine) 0.dp else 48.dp),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(message.text, style = MaterialTheme.typography.bodyLarge)
                Text(dateTime(message.atMillis), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

// --- Denetlenen kişi ---

@Composable
fun EnterCodeScreen(app: App, nav: Navigator) {
    var code by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<Supervisor.CodeResult?>(null) }
    Page("Açma kodu gir", onBack = nav::back) {
        item {
            Section {
                Text("Telefon internetsizse yöneticini ara. Söylediği ${OfflineCode.LENGTH} rakamı buraya yaz.")
                OutlinedTextField(
                    code,
                    { code = it.filter(Char::isDigit).take(OfflineCode.LENGTH) },
                    label = { Text("Kod") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                when (val r = result) {
                    null -> Unit
                    is Supervisor.CodeResult.Opened -> Text(
                        listOfNotNull(
                            "Kilit açıldı.".takeIf { r.lock },
                            "Ayarlar ${Supervisor.SETTINGS_OPEN_MINUTES} dakika açık.".takeIf { r.settings },
                        ).joinToString(" "),
                    )
                    is Supervisor.CodeResult.TimeGiven -> Text("Telefonun tamamına ${formatMinutes(r.minutes)} eklendi.")
                    Supervisor.CodeResult.NothingToOpen -> Text("Şu an anlık kilit yok. Bu kod yalnızca anlık kilidi açar.")
                    Supervisor.CodeResult.Wrong -> ErrorText("Kod yanlış veya süresi geçmiş. Yöneticinden yeniden iste.")
                    is Supervisor.CodeResult.Blocked ->
                        ErrorText("Çok fazla yanlış deneme. ${clockOf(r.untilMillis)} olunca yeniden dene.")
                }
                Button(enabled = code.length == OfflineCode.LENGTH, onClick = {
                    result = app.supervisor.enterCode(code)
                    code = ""
                }) { Text("Aç") }
            }
        }
    }
}
