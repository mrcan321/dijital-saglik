package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_MINUTE
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val TURKISH: Locale = Locale.forLanguageTag("tr")

fun clock(instant: Instant): String =
    DateTimeFormatter.ofPattern("HH.mm", TURKISH).format(instant.atZone(ZoneId.systemDefault()))

/** Dakika ortasında biten bir şeyin saati. "02.48 olunca biter" yazıp 02.48.40'a kadar bekletmesin diye yukarı yuvarlanır. */
fun clockUp(instant: Instant): String = clock(instant.plusMillis(MILLIS_PER_MINUTE - 1))

fun dateTime(millis: Long): String =
    DateTimeFormatter.ofPattern("d MMMM HH.mm", TURKISH).format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** İzin gibi uygulamanın dışından değişen bir durum. Ekran açıkken saniyede bir yeniden okunur. */
@Composable
internal fun <T> rememberLive(read: () -> T): State<T> {
    val state = remember { mutableStateOf(read()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                state.value = read()
                delay(1_000)
            }
        }
    }
    return state
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri") }
                    }
                },
                actions = { actions() },
            )
        },
        bottomBar = bottomBar,
    ) { padding ->
        LazyColumn(
            // Klavye açıkken alttaki düğmelere kaydırarak ulaşılabilsin.
            modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxWidth(),
            state = state,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun Section(title: String? = null, highlight: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = if (highlight) {
        CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    }
    Card(Modifier.fillMaxWidth(), colors = colors) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** Uzun sürerse nedenini de söyler; ekran sessizce beklemesin. */
@Composable
fun LoadingNote(fromServer: Boolean = true) {
    val slow by produceState(false) {
        delay(10_000)
        value = true
    }
    Note(if (slow && fromServer) "Henüz yüklenemedi, deneniyor. İnternet bağlantısını kontrol et." else "Yükleniyor…")
}

@Composable
fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun ErrorText(text: String?) {
    if (text != null) Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

/** Simge, ad, sağda değer ve istenirse altta ilerleme çubuğu. */
@Composable
fun UsageRow(
    label: String,
    value: String,
    packageName: String? = null,
    detail: String? = null,
    progress: Float? = null,
    warning: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val valueColor = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (packageName != null) AppIcon(packageName, label)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(value, color = valueColor, style = MaterialTheme.typography.bodyLarge)
            }
            if (progress != null) Bar(progress, warning)
            if (detail != null) Note(detail)
        }
    }
}

@Composable
fun Bar(progress: Float, warning: Boolean = false) {
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
        color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        drawStopIndicator = {},
    )
}

/** Uygulama bu telefonda yüklüyse simgesi, değilse baş harfi. */
@Composable
fun AppIcon(packageName: String, label: String, size: Dp = 36.dp) {
    val context = LocalContext.current
    val image = remember(packageName) {
        runCatching { context.packageManager.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap() }.getOrNull()
    }
    if (image != null) {
        Image(image, contentDescription = null, Modifier.size(size))
    } else {
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.take(1).uppercase(TURKISH),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MinuteChoice(selected: Int, options: List<Int> = listOf(5, 10, 15, 30, 45, 60, 90, 120), onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (options + selected).distinct().sorted().forEach { minutes ->
            FilterChip(selected == minutes, onClick = { onSelect(minutes) }, label = { Text(formatMinutes(minutes)) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CountChoice(selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(1, 2, 3, 5, 10) + selected).distinct().sorted().forEach { count ->
            FilterChip(selected == count, onClick = { onSelect(count) }, label = { Text("$count kez") })
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

/** Uygulama listesinden bir veya daha çok seçim. */
@Composable
fun AppPicker(
    title: String,
    apps: List<InstalledApp>,
    initial: Set<String>,
    single: Boolean = false,
    onDismiss: () -> Unit,
    onDone: (Set<String>) -> Unit,
) {
    var selected by remember { mutableStateOf(initial) }
    var search by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    search,
                    onValueChange = { search = it },
                    label = { Text("Ara") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (apps.isEmpty()) Note("Telefon uygulama listesini henüz göndermedi.")
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(apps.filter { it.label.contains(search, ignoreCase = true) }, key = { it.packageName }) { app ->
                        val toggle = {
                            if (single) {
                                onDone(setOf(app.packageName))
                            } else {
                                selected = if (app.packageName in selected) selected - app.packageName else selected + app.packageName
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().clickable(onClick = toggle).padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AppIcon(app.packageName, app.label)
                            Text(app.label, Modifier.weight(1f))
                            if (!single) Checkbox(app.packageName in selected, onCheckedChange = null)
                        }
                    }
                }
            }
        },
        confirmButton = { if (!single) TextButton(onClick = { onDone(selected) }) { Text("Seç") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

