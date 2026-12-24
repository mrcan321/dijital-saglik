package io.github.mrcan321.dijitalsaglik.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.TAG
import io.github.mrcan321.dijitalsaglik.core.EarnBlock
import io.github.mrcan321.dijitalsaglik.core.EarnKind
import io.github.mrcan321.dijitalsaglik.core.EarnPolicy
import io.github.mrcan321.dijitalsaglik.core.EarnRule
import io.github.mrcan321.dijitalsaglik.core.Earned
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.QUIZ_LENGTH
import io.github.mrcan321.dijitalsaglik.core.Quiz
import io.github.mrcan321.dijitalsaglik.core.QuizItem
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.core.WORD_CHOICES
import io.github.mrcan321.dijitalsaglik.core.blockFor
import io.github.mrcan321.dijitalsaglik.core.describeEarnRule
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.passes
import io.github.mrcan321.dijitalsaglik.core.shortDayName
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EarnKind.title
    get() = when (this) {
        EarnKind.TASK -> "Fotoğraflı görev"
        EarnKind.MATH -> "Matematik"
        EarnKind.WORDS -> "İngilizce kelime"
        EarnKind.OWN_QUESTIONS -> "Kendi soruların"
        EarnKind.STEPS -> "Yürüyüş"
    }

private val EarnKind.hint
    get() = when (this) {
        EarnKind.TASK -> "Oda toplamak gibi bir iş. Fotoğrafına bakıp sen onaylarsın."
        EarnKind.MATH -> "Düzeye göre $QUIZ_LENGTH soru. En az 8 doğru gerekir."
        EarnKind.WORDS -> "Hazır kelimelerle $QUIZ_LENGTH seçmeli soru. Kendi kelimelerini de eklersin."
        EarnKind.OWN_QUESTIONS -> "Soruları ve cevapları sen yazarsın."
        EarnKind.STEPS -> "Her adım hedefinde kendiliğinden süre açılır."
    }

// --- Yönetici: kural düzenleyici ---

@Composable
internal fun EarnSection(policy: Policy, apps: List<InstalledApp>, label: (String) -> String, onChange: (Policy) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<EarnRule?>(null) }
    var editCap by remember { mutableStateOf(false) }
    val earn = policy.earn
    fun change(new: EarnPolicy) = onChange(policy.copy(earn = new))

    Section("Süre kazanma") {
        if (earn.rules.isEmpty()) Note("Görev veya soru karşılığında ek süre ver. Fotoğraflı görevleri sen onaylarsın, diğerleri kendiliğinden sayılır.")
        earn.rules.forEach { rule ->
            RemovableRow(rule.name, describeEarnRule(rule, policy, label).replaceFirstChar { it.uppercase(TURKISH) }, null, { editing = rule }) {
                change(earn.copy(rules = earn.rules - rule))
            }
        }
        AddButton("Süre kazandıran bir şey ekle") { adding = true }
        SettingRow("Günde en çok", formatMinutes(earn.dailyCapMinutes)) { editCap = true }
        Note("Kazanılan süre ertesi güne kalmaz. Saat ve yer kilidini, anlık kilidi açmaz.")
    }
    if (adding) {
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Nasıl kazansın?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    EarnKind.entries.filter { it != EarnKind.STEPS || !BuildConfig.PLAY }.forEach { kind ->
                        SettingRow(kind.title, "", detail = kind.hint) {
                            adding = false
                            editing = EarnRule(UUID.randomUUID().toString(), kind, if (kind == EarnKind.TASK || kind == EarnKind.OWN_QUESTIONS) "" else kind.title, 10)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { adding = false }) { Text("Vazgeç") } },
        )
    }
    editing?.let { rule ->
        EarnRuleDialog(rule, policy, apps, label, { editing = null }) { saved ->
            change(earn.copy(rules = if (earn.rule(saved.id) == null) earn.rules + saved else earn.rules.map { if (it.id == saved.id) saved else it }))
        }
    }
    if (editCap) {
        AlertDialog(
            onDismissRequest = { editCap = false },
            title = { Text("Günde en çok ne kadar kazanılsın?") },
            text = {
                MinuteChoice(earn.dailyCapMinutes, listOf(15, 30, 45, 60, 90, 120)) {
                    change(earn.copy(dailyCapMinutes = it))
                    editCap = false
                }
            },
            confirmButton = { TextButton(onClick = { editCap = false }) { Text("Kapat") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EarnRuleDialog(
    rule: EarnRule,
    policy: Policy,
    apps: List<InstalledApp>,
    label: (String) -> String,
    onDismiss: () -> Unit,
    onSave: (EarnRule) -> Unit,
) {
    var draft by remember { mutableStateOf(rule) }
    var editItems by remember { mutableStateOf(false) }
    var pickApp by remember { mutableStateOf(false) }
    if (editItems) {
        ItemsDialog(draft, { editItems = false }) { draft = draft.copy(items = it) }
        return
    }
    if (pickApp) {
        AppPicker("Süre neye verilsin?", apps, emptySet(), single = true, { pickApp = false }) {
            draft = draft.copy(target = TimeTarget(TargetType.APP, it.first()))
            pickApp = false
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(rule.kind.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    draft.name,
                    { draft = draft.copy(name = it.take(60)) },
                    label = { Text(if (rule.kind == EarnKind.TASK) "Görev, örneğin Oda toplama" else "Adı") },
                    singleLine = true,
                )
                when (rule.kind) {
                    EarnKind.MATH -> Choice(Quiz.MATH_LEVELS, draft.level - 1) { draft = draft.copy(level = it + 1) }
                    EarnKind.WORDS -> {
                        Choice(listOf("Yalnızca benimkiler") + Quiz.WORD_LEVELS, draft.level) { draft = draft.copy(level = it) }
                        SettingRow("Kendi kelimelerin", "${draft.items.size}") { editItems = true }
                    }
                    EarnKind.OWN_QUESTIONS -> SettingRow("Sorular", "${draft.items.size}") { editItems = true }
                    EarnKind.STEPS -> {
                        Text("Kaç adımda bir?")
                        Choice(STEP_GOALS.map { "$it" }, STEP_GOALS.indexOf(draft.stepsPerReward)) { draft = draft.copy(stepsPerReward = STEP_GOALS[it]) }
                        Note("Telefonda adım sayacı olmalı. Telefon sallanarak da adım sayılabilir.")
                    }
                    EarnKind.TASK -> {
                        Text("Hangi günler?")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (1..7).forEach { day ->
                                val on = day in draft.days
                                FilterChip(on, { draft = draft.copy(days = if (on) draft.days - day else draft.days + day) }, { Text(shortDayName(day)) })
                            }
                        }
                    }
                }
                Text("Kaç dakika kazansın?")
                MinuteChoice(draft.minutes, listOf(5, 10, 15, 20, 30, 45, 60)) { draft = draft.copy(minutes = it) }
                Text("Nerede kullanılsın?")
                val app = draft.target.takeIf { it.type == TargetType.APP }
                TargetChips(
                    listOf(TimeTarget(TargetType.DEVICE) to "Telefonun tamamı") + policy.groups.map { TimeTarget(TargetType.GROUP, it.id) to it.name } +
                        listOfNotNull(app?.let { it to label(it.id) }),
                    draft.target,
                ) { draft = draft.copy(target = it.first) }
                TextButton(onClick = { pickApp = true }) { Text("Tek bir uygulama seç") }
                if (draft.target.type == TargetType.DEVICE) Note("Toplam süreyi uzatır. Uygulama ve grup sınırları değişmez.")
            }
        },
        confirmButton = {
            val enough = when (rule.kind) {
                EarnKind.OWN_QUESTIONS -> draft.items.isNotEmpty()
                EarnKind.WORDS -> Quiz.wordsOf(draft).size >= WORD_CHOICES
                EarnKind.TASK -> draft.days.isNotEmpty()
                else -> true
            }
            TextButton(enabled = draft.name.isNotBlank() && enough, onClick = { onSave(draft.copy(name = draft.name.trim())); onDismiss() }) { Text("Tamam") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

private val STEP_GOALS = listOf(1000, 2000, 3000, 5000)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(options: List<String>, selected: Int, onSelect: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEachIndexed { index, text -> FilterChip(index == selected, { onSelect(index) }, { Text(text) }) }
}

/** Kelime veya soru listesi. */
@Composable
private fun ItemsDialog(rule: EarnRule, onDismiss: () -> Unit, onChange: (List<QuizItem>) -> Unit) {
    val words = rule.kind == EarnKind.WORDS
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (words) "Kendi kelimelerin" else "Sorular") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(question, { question = it.take(300) }, label = { Text(if (words) "İngilizcesi" else "Soru") })
                OutlinedTextField(answer, { answer = it.take(200) }, label = { Text(if (words) "Türkçesi" else "Cevap") })
                if (!words) Note("Birden çok doğru cevap varsa noktalı virgülle ayır: Ankara; başkent Ankara")
                Button(
                    enabled = question.isNotBlank() && answer.isNotBlank() && rule.items.size < MAX_ITEMS,
                    onClick = {
                        onChange(rule.items + QuizItem(question.trim(), answer.trim()))
                        question = ""
                        answer = ""
                    },
                ) { Text("Listeye ekle") }
                rule.items.asReversed().forEach { item ->
                    RemovableRow(item.question, item.answer, null, { question = item.question; answer = item.answer; onChange(rule.items - item) }) {
                        onChange(rule.items - item)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Bitti") } },
    )
}

private const val MAX_ITEMS = 200

// --- Yönetici: görev isteği ---

@Composable
internal fun TaskPhoto(app: App, deviceId: String, requestId: String) {
    val doc = cloudState(app, "fotoğraf", deviceId + requestId) { app.cloud.photo(deviceId, requestId) }
    var enlarged by remember { mutableStateOf(false) }
    if (doc == null) {
        LoadingNote()
        return
    }
    val image = remember(doc) { doc.jpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() }
    if (image == null) {
        Note("Fotoğraf yok.")
        return
    }
    Image(
        image,
        "Görevin fotoğrafı, büyütmek için dokun",
        Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(RoundedCornerShape(12.dp)).clickable { enlarged = true },
        contentScale = ContentScale.Crop,
    )
    if (enlarged) {
        Dialog(onDismissRequest = { enlarged = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Image(image, "Görevin fotoğrafı", Modifier.fillMaxSize().clickable { enlarged = false }, contentScale = ContentScale.Fit)
        }
    }
}

/** Seçilen dönemde kazanılan süreler, adına göre toplanmış. */
@Composable
internal fun EarnedSection(earned: List<Earned>) {
    if (earned.isEmpty()) return
    Section("Kazanılan süre") {
        earned.groupBy { it.ruleId }.values.sortedByDescending { own -> own.sumOf { it.minutes } }.forEach { own ->
            UsageRow(own.last().label, formatMinutes(own.sumOf { it.minutes }), detail = if (own.size > 1) "${own.size} kez" else null)
        }
    }
}

// --- Denetlenen kişi ---

private fun blockText(block: EarnBlock?, rule: EarnRule): String? = when (block) {
    null -> null
    EarnBlock.CAP_REACHED -> "Bugün kazanabileceğin sürenin hepsini kazandın"
    EarnBlock.DONE_TODAY -> "Bugün yapıldı"
    EarnBlock.WAITING_FOR_MANAGER -> "Yöneticinin onayını bekliyor"
    EarnBlock.NOT_TODAY -> "Günleri: ${rule.days.sorted().joinToString(" ") { shortDayName(it) }}"
    EarnBlock.NOT_ENOUGH_ITEMS -> "Henüz yeterli soru eklenmemiş"
}

@Composable
fun EarnScreen(app: App, nav: Navigator) {
    val state by app.store.state.collectAsStateWithLifecycle()
    val evaluation by app.supervisor.evaluation.collectAsStateWithLifecycle()
    val apps by app.supervisor.apps.collectAsStateWithLifecycle()
    val policy = state.policy
    val day = evaluation?.day
    Page("Süre kazan", onBack = nav::back) {
        if (day == null) {
            item { LoadingNote(fromServer = false) }
            return@Page
        }
        val earned = state.earnedOn(day)
        val total = earned.sumOf { it.minutes }
        item {
            Section {
                Text(formatMinutes(total), style = MaterialTheme.typography.displaySmall)
                Bar(total.toFloat() / policy.earn.dailyCapMinutes.coerceAtLeast(1))
                Text("bugün kazandığın. Günde en çok ${formatMinutes(policy.earn.dailyCapMinutes)} kazanabilirsin.")
                val elsewhere = policy.earn.dailyCapMinutes - state.earnRules(day).dailyCapMinutes
                if (elsewhere > 0) Note("Diğer cihazında kazandığın ${formatMinutes(elsewhere)} bu tavandan düşer.")
                Note("Kullanmadığın süre ertesi güne kalmaz. Saat, yer veya anlık kilit varken kullanılamaz.")
            }
        }
        items(policy.earn.rules.size) { index ->
            val rule = policy.earn.rules[index]
            val block = state.earnRules(day).blockFor(rule, day, earned, state.requests)
            val target = when (rule.target.type) {
                TargetType.DEVICE -> "Telefonun tamamı"
                TargetType.GROUP -> policy.group(rule.target.id)?.name ?: "Silinmiş grup"
                TargetType.APP -> apps.firstOrNull { it.packageName == rule.target.id }?.label ?: rule.target.id
            }
            Section(rule.name) {
                Text("${formatMinutes(rule.minutes)} · $target")
                if (rule.kind == EarnKind.STEPS) {
                    val steps = state.steps.takeIf { it.day == day.key }?.steps ?: 0
                    if (app.supervisor.pedometer.available) {
                        Bar(steps % rule.stepsPerReward / rule.stepsPerReward.toFloat())
                        Note("Bugün $steps adım. Her ${rule.stepsPerReward} adımda kendiliğinden kazanırsın.")
                    } else {
                        Note("Bu telefonda adım sayacı yok.")
                    }
                    return@Section
                }
                blockText(block, rule)?.let { Note(it) }
                if (block == EarnBlock.WAITING_FOR_MANAGER) {
                    val waiting = state.requests.first { it.kind == RequestKind.TASK && it.ruleId == rule.id && it.status == RequestStatus.PENDING }
                    OutlinedButton(onClick = { app.supervisor.withdrawTask(waiting) }) { Text("Geri çek") }
                } else {
                    Button(enabled = block == null, onClick = { nav.open(if (rule.kind == EarnKind.TASK) Screen.EarnTask(rule.id) else Screen.EarnQuiz(rule.id)) }) {
                        Text(if (rule.kind == EarnKind.TASK) "Yaptım, fotoğraf çek" else "Soruları çöz")
                    }
                }
            }
        }
    }
}

@Composable
fun EarnQuizScreen(app: App, nav: Navigator, ruleId: String) {
    // Kural tur sırasında değişse de başlanan tur biter.
    val rule = remember(ruleId) { app.store.value.policy.earn.rule(ruleId) }
    var seed by rememberSaveable { mutableLongStateOf(Random.nextLong()) }
    var index by rememberSaveable(seed) { mutableIntStateOf(0) }
    var correct by rememberSaveable(seed) { mutableIntStateOf(0) }
    var given by rememberSaveable(seed) { mutableStateOf("") }
    var checked by rememberSaveable(seed) { mutableStateOf(false) }
    var won by rememberSaveable(seed) { mutableIntStateOf(NOT_FINISHED) }
    val questions = remember(seed) { rule?.let { Quiz.questions(it, Random(seed)) }.orEmpty() }
    if (rule == null || questions.isEmpty()) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }

    Page(rule.name, onBack = nav::back) {
        val question = questions.getOrNull(index)
        if (question == null) {
            val passed = passes(correct, questions.size)
            item {
                LaunchedEffect(seed) { if (won == NOT_FINISHED) won = if (passed) app.supervisor.earn(rule) else 0 }
                Section(if (passed) "Başardın" else "Bu sefer olmadı", highlight = passed) {
                    Text("${questions.size} soruda $correct doğru.", style = MaterialTheme.typography.titleLarge)
                    Text(
                        when {
                            !passed -> "Süre kazanmak için soruların onda sekizini bilmen gerekiyor."
                            won > 0 -> "${formatMinutes(won)} kazandın."
                            else -> "Bugün kazanabileceğin sürenin hepsini zaten kazandın."
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!passed) Button(onClick = { seed = Random.nextLong() }) { Text("Yeniden dene") }
                        OutlinedButton(onClick = nav::back) { Text(if (passed) "Bitir" else "Vazgeç") }
                    }
                }
            }
            return@Page
        }
        item {
            fun check() {
                if (checked || given.isBlank()) return
                checked = true
                if (question.accepts(given)) correct++
            }

            fun next() {
                given = ""
                checked = false
                index++
            }
            Section {
                Bar(index / questions.size.toFloat())
                Note("Soru ${index + 1} / ${questions.size}")
                Text(question.text, style = MaterialTheme.typography.headlineSmall)
                if (question.choices.isNotEmpty()) {
                    question.choices.forEach { choice ->
                        Row(
                            Modifier.fillMaxWidth().selectable(given == choice, enabled = !checked, role = Role.RadioButton) { given = choice },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadioButton(given == choice, onClick = null, Modifier.heightIn(min = 44.dp), enabled = !checked)
                            Text(choice, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                } else {
                    // Eksi sonuç çıkabilen düzeyde sayı klavyesinde eksi işareti olmayabilir.
                    val digitsOnly = rule.kind == EarnKind.MATH && rule.level < 4
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(index) { focus.requestFocus() }
                    OutlinedTextField(
                        given,
                        { given = it.take(100) },
                        // Klavye sorular arasında kapanıp açılmasın diye alan kapatılmaz.
                        readOnly = checked,
                        singleLine = true,
                        label = { Text("Cevabın") },
                        keyboardOptions = KeyboardOptions(keyboardType = if (digitsOnly) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (checked) next() else check() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (checked) {
                    Text(
                        if (question.accepts(given)) "Doğru." else "Doğrusu: ${question.answer.substringBefore(';')}",
                        color = if (question.accepts(given)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Button(onClick = { next() }) { Text(if (index == questions.lastIndex) "Sonucu gör" else "Sonraki soru") }
                } else {
                    Button(enabled = given.isNotBlank(), onClick = { check() }) { Text("Cevapla") }
                }
            }
        }
    }
}

private const val NOT_FINISHED = -1

@Composable
fun EarnTaskScreen(app: App, nav: Navigator, ruleId: String) {
    val rule = remember(ruleId) { app.store.value.policy.earn.rule(ruleId) }
    val context = LocalContext.current
    val evaluation by app.supervisor.evaluation.collectAsStateWithLifecycle()
    val allowed by rememberLive { context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
    // Ekran açılınca bir kez kendiliğinden sorulur; ayarlar yalnızca düğmeye basılınca açılır.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val askAgain = rememberPermissionButton(Manifest.permission.CAMERA)
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (rule == null) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }
    val state by app.store.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.mustReadSafety) { if (!allowed && !state.mustReadSafety) ask.launch(Manifest.permission.CAMERA) }

    Page(rule.name, onBack = nav::back) {
        item {
            val taken = photo
            when {
                state.mustReadSafety -> SafetySection(app)
                taken != null -> Section {
                    Image(taken.asImageBitmap(), "Çektiğin fotoğraf", Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(12.dp)))
                    if (state.writesFreely) {
                        OutlinedTextField(note, { note = it.take(200) }, label = { Text("Not (istersen)") }, modifier = Modifier.fillMaxWidth())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = !sending, onClick = {
                            sending = true
                            scope.launch {
                                app.supervisor.submitTask(rule, note.trim(), withContext(Dispatchers.Default) { taken.toJpeg() })
                                nav.back()
                            }
                        }) { Text("Gönder") }
                        OutlinedButton(enabled = !sending, onClick = { photo = null }) { Text("Yeniden çek") }
                    }
                    Note("Fotoğrafı yalnızca yöneticin görür. Karar verince silinir. Onaylarsa ${formatMinutes(rule.minutes)} kazanırsın.")
                }
                evaluation?.cameraOff == true -> Section { Text("Kamera şu an kapalı. Kamera açılınca fotoğraf çekebilirsin.") }
                allowed -> Section { CameraBox { photo = it } }
                else -> Section {
                    Text("Fotoğraf çekmek için kamera izni gerekiyor. Uygulama yalnızca sen bu ekrandayken ve düğmeye basınca fotoğraf çeker.")
                    Button(onClick = askAgain) { Text("İzin ver") }
                }
            }
        }
    }
}

/**
 * Uygulamanın içindeki kamera. Telefonun kamera uygulaması süre dolunca kilitli olabilir; galeriden seçtirmek de
 * eski bir fotoğrafın gönderilmesine izin verirdi.
 */
@Composable
private fun CameraBox(onPhoto: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val controller = remember(owner) {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            // Gönderilecek boyutun biraz üstü yeter; tam çözünürlük telefonu bekletir.
            imageCaptureResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(1600, 1200), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            bindToLifecycle(owner)
        }
    }
    AndroidView(
        factory = {
            PreviewView(it).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                this.controller = controller
            }
        },
        onRelease = {
            it.controller = null
            controller.unbind()
        },
        modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(12.dp)),
    )
    ErrorText(error)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                error = null
                controller.takePicture(
                    context.mainExecutor,
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            scope.launch {
                                onPhoto(withContext(Dispatchers.Default) { image.use { it.toBitmap().upright(it.imageInfo.rotationDegrees) } })
                                busy = false
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            busy = false
                            Log.w(TAG, "Fotoğraf çekilemedi", exception)
                            error = "Fotoğraf çekilemedi, yeniden dene."
                        }
                    },
                )
            },
        ) { Text("Fotoğraf çek") }
        OutlinedButton(
            enabled = !busy,
            onClick = {
                val other = if (controller.cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                if (runCatching { controller.hasCamera(other) }.getOrDefault(false)) controller.cameraSelector = other else error = "Bu telefonda ikinci kamera yok."
            },
        ) { Text("Kamerayı çevir") }
    }
}

private const val PHOTO_EDGE = 1280
private const val PHOTO_BYTES = 700_000

/** Döndürür ve uzun kenarını [PHOTO_EDGE] piksele indirir. */
private fun Bitmap.upright(degrees: Int): Bitmap {
    val scale = minOf(1f, PHOTO_EDGE / maxOf(width, height).toFloat())
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postRotate(degrees.toFloat())
    }
    return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

/** Firestore belgesine (en çok 1 MB) sığacak JPEG. */
private fun Bitmap.toJpeg(): ByteArray {
    var quality = 80
    while (true) {
        val bytes = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
        if (bytes.size <= PHOTO_BYTES || quality <= 20) return bytes
        quality -= 15
    }
}
