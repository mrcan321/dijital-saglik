package io.github.mrcan321.dijitalsaglik.ui

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.Area
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.GeoPoint
import io.github.mrcan321.dijitalsaglik.core.LocationFix
import io.github.mrcan321.dijitalsaglik.core.LocationReport
import io.github.mrcan321.dijitalsaglik.core.Place
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.ROUTE_DAYS
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RingCommand
import io.github.mrcan321.dijitalsaglik.core.RoutePoint
import io.github.mrcan321.dijitalsaglik.core.SOS_LIVE_MILLIS
import io.github.mrcan321.dijitalsaglik.core.describePlace
import io.github.mrcan321.dijitalsaglik.core.forPlay
import io.github.mrcan321.dijitalsaglik.core.formatMinutes
import io.github.mrcan321.dijitalsaglik.core.stops
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.roundToInt

// Harita karoları her zaman açık renklidir; üstüne çizilenler de temadan bağımsız, koyu tonlardır.
private val ROUTE_COLOR = Color(0xFF1D4ED8)
private val HERE_COLOR = Color(0xFFB3261E)
private val PLACE_COLOR = Color(0xFF1F5D50)
private val MAP_HEIGHT = 340.dp

/**
 * Acil durum çağrısı var ve yönetici henüz "Gördüm" demedi. Telefon çağrı bitince bunu kendisi siler;
 * silemeden kapandıysa çağrı görülene kadar ekranda kalır.
 */
fun openSos(device: DeviceDoc, control: RemoteControl?): Boolean = device.ack.sos != null && control?.sosSeen != device.ack.sos

@Composable
fun SosSection(app: App, device: DeviceDoc, control: RemoteControl?, onMap: (() -> Unit)? = null) {
    val action = rememberAction()
    val sos = device.ack.sos ?: return
    Section("${device.name} yardım istiyor", highlight = true) {
        val startedAt = device.ack.sosAtMillis ?: 0
        Text("${dateTime(startedAt)}: acil durum düğmesine bastı.")
        Text(
            if (rememberNow() - startedAt < SOS_LIVE_MILLIS) {
                "Konumu 15 dakika boyunca sık sık güncellenir."
            } else {
                "Telefon çağrının bittiğini bildirmedi, kapanmış veya internetsiz kalmış olabilir. Ara veya son konumuna bak."
            },
        )
        if (device.access.isOwner && openSos(device, control)) {
            Button(enabled = !action.busy, onClick = {
                app.sosAlarm.stop()
                action.run { app.cloud.markSosSeen(device, sos) }
            }) { Text("Gördüm") }
        } else if (device.access.isOwner) {
            Note("Gördüğünü ${device.name} biliyor.")
        }
        if (onMap != null) OutlinedButton(onClick = onMap) { Text("Haritada göster") }
        ErrorText(action.error)
    }
}

@Composable
fun MapScreen(app: App, nav: Navigator, deviceId: String, ownPhoneLocked: Boolean) {
    val device = visibleDevice(app, deviceId)
    val readOnly = ownPhoneLocked || device?.can(Power.RULES) != true
    val policy = cloudState(app, "kurallar", deviceId) { app.cloud.policy(deviceId) }
    val control = cloudState(app, "komutlar", deviceId) { app.cloud.control(deviceId) }
    val report = cloudState(app, "konum", deviceId) { app.cloud.location(deviceId) }
    val group = device?.rulesGroup ?: listOf(deviceId)
    val apps = cloudState(app, "uygulamalar", group) { app.cloud.apps(group) }.orEmpty()
    val appLabel = { pkg: String -> apps.firstOrNull { it.packageName == pkg }?.label ?: pkg }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val route = cloudState(app, "rota", deviceId, day) { app.cloud.route(deviceId, day) }.orEmpty()
    var confirmOff by remember { mutableStateOf(false) }
    val action = rememberAction()
    val camera = rememberMapCamera()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun show(point: GeoPoint) {
        camera.lookAt(point)
        scope.launch { list.animateScrollToItem(0) }
    }
    val today = day == LocalDate.now().toString()
    val fix = report?.fix

    // Harita, elle oynatılana kadar gelen bilgiye göre ortalanır; sonrasında bırakıldığı yerde durur.
    val sos = device != null && openSos(device, control)
    LaunchedEffect(sos) {
        if (sos) {
            day = LocalDate.now().toString()
            camera.moved = false
            list.scrollToItem(0)
        }
    }
    LaunchedEffect(day, camera.size, route.isNotEmpty(), fix?.point, sos) {
        val here = listOfNotNull(fix?.point?.takeIf { today })
        val points = if (sos) here else route.map { it.point } + here
        if (camera.size != Size.Zero && points.isNotEmpty() && !camera.moved) camera.fit(points, paddingMeters = 150.0)
    }

    Page("Konum", onBack = nav::back, state = list) {
        if (device != null && device.ack.sos != null) item { SosSection(app, device, control) }
        if (policy == null || device == null) {
            item { LoadingNote() }
            return@Page
        }
        if (!policy.locationOn) {
            item {
                Section("Konum kapalı") {
                    Text("Açınca telefonun son yerini ve $ROUTE_DAYS günün rotasını görürsün, yerlere bağlı kurallar koyabilirsin. ${if (BuildConfig.PLAY) "Çocuğun telefonunda izin verilmesi gerekir; konum sonradan kapatılırsa burada görürsün." else "Kişi konumunu kapatamaz."}")
                    if (device.consent < LocalState.CONSENT_LOCATION) {
                        Note("Kişi eşleşirken konumu kabul etmemişti. Açtığında telefonunda bir onay çıkar, kabul edene kadar konum alınmaz.")
                    }
                    if (!readOnly) {
                        Button(enabled = !action.busy, onClick = {
                            action.run { app.cloud.changePolicy(device, appLabel) { it.copy(locationOn = true) } }
                        }) { Text("Konumu aç") }
                    }
                    ErrorText(action.error)
                }
            }
            return@Page
        }
        if (device.consent < LocalState.CONSENT_LOCATION) {
            item {
                Section("Onay bekleniyor", highlight = true) {
                    Text("Kişi konum paylaşımını kendi telefonunda henüz kabul etmedi. Benim sürelerim ekranında onay duruyor.")
                }
            }
        }
        item {
            MapView(camera, "Harita: ${whereText(report, policy)}", Modifier.fillMaxWidth().height(MAP_HEIGHT)) { cam ->
                policy.places.forEach { place -> place.area?.let { drawArea(cam, it, PLACE_COLOR) } }
                drawRoute(cam, route)
                if (today && fix != null) drawFix(cam, fix)
            }
        }
        item {
            DayChips(day) {
                day = it
                camera.moved = false
            }
        }
        item { NowSection(app, device, report, policy, control, ::show) }
        item { StopsSection(route, policy, ::show) }
        item {
            Section("Yerler") {
                if (policy.places.isEmpty()) Note("Okul, ev gibi yerleri haritada çiz. Telefon oraya gelince haber al veya kural uygula.")
                policy.places.forEach { place ->
                    val detail = describePlace(place, policy, appLabel)
                    val here = if (place.id in report?.placeIds.orEmpty()) "şu an burada" else ""
                    SettingRow(place.name, here, detail) { if (!readOnly) nav.open(Screen.EditPlace(deviceId, place.id)) }
                }
                if (!readOnly) OutlinedButton(onClick = { nav.open(Screen.EditPlace(deviceId)) }) { Text("Yer ekle") }
            }
        }
        if (!readOnly) item { TextButton(onClick = { confirmOff = true }) { Text("Konumu kapat") } }
    }
    if (confirmOff) {
        ConfirmDialog(
            "Konum kapansın mı?",
            "Son konum ve bütün rotalar silinir. Yerlere bağlı kurallar konum açılana kadar uygulanmaz.",
            "Kapat",
            { confirmOff = false },
        ) { if (device != null) action.run { app.cloud.changePolicy(device, appLabel) { it.copy(locationOn = false) } } }
    }
}

private fun whereText(report: LocationReport?, policy: Policy): String {
    val fix = report?.fix ?: return "Henüz konum yok"
    val names = policy.places.filter { it.id in report.placeIds }.joinToString(", ") { it.name }
    return listOf(names.ifEmpty { "Tanımlı yerlerin dışında" }, "${dateTime(fix.atMillis)}, yaklaşık ${fix.accuracyMeters} m").joinToString(" · ")
}

@Composable
private fun NowSection(app: App, device: DeviceDoc, report: LocationReport?, policy: Policy, control: RemoteControl?, onShow: (GeoPoint) -> Unit) {
    val context = LocalContext.current
    val action = rememberAction()
    val now = rememberNow()
    val waiting = control?.locate?.takeIf { it.id != report?.answered && now - it.sentAtMillis < ASK_WAIT_MILLIS } != null
    Section("Son konum") {
        Text(whereText(report, policy))
        report?.batteryPercent?.let { Note("Pil %$it${if (report.charging) ", şarj oluyor" else ""}") }
        FlowRowOf {
            Button(enabled = !action.busy && !waiting, onClick = {
                action.run { app.cloud.askLocation(device, RingCommand(UUID.randomUUID().toString(), System.currentTimeMillis())) }
            }) { Text(if (waiting) "Soruldu, bekleniyor" else "Şimdi sor") }
            report?.fix?.let { fix ->
                OutlinedButton(onClick = { onShow(fix.point) }) { Text("Ortala") }
                OutlinedButton(onClick = {
                    val place = "${fix.point.lat},${fix.point.lng}"
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "geo:$place?q=$place".toUri())) }
                }) { Text("Yol tarifi") }
            }
        }
        ErrorText(action.error)
        if (!waiting && control?.locate != null && control.locate!!.id != report?.answered) {
            Note("Son sorana cevap gelmedi. Telefon kapalı veya internetsiz olabilir.")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowOf(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }

@Composable
private fun DayChips(selected: String, onSelect: (String) -> Unit) {
    val format = remember { DateTimeFormatter.ofPattern("d MMM EEE", TURKISH) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (0L until ROUTE_DAYS).map { LocalDate.now().minusDays(it) }.forEachIndexed { i, date ->
            val label = when (i) {
                0 -> "Bugün"
                1 -> "Dün"
                else -> date.format(format)
            }
            FilterChip(selected == date.toString(), { onSelect(date.toString()) }, { Text(label) })
        }
    }
}

@Composable
private fun StopsSection(route: List<RoutePoint>, policy: Policy, onShow: (GeoPoint) -> Unit) = Section("Rota") {
    val stops = route.stops(policy.places)
    if (route.isEmpty()) {
        Note("Bu gün için rota yok. Rota $ROUTE_DAYS gün sonra silinir.")
        return@Section
    }
    if (stops.isEmpty()) Note("5 dakikadan uzun kalınan bir yer yok.")
    stops.forEach { stop ->
        val from = clock(Instant.ofEpochMilli(stop.route.fromMillis))
        val until = clock(Instant.ofEpochMilli(stop.route.untilMillis))
        val minutes = ((stop.route.untilMillis - stop.route.fromMillis) / 60_000).toInt()
        SettingRow("$from-$until", formatMinutes(minutes), detail = stop.placeName ?: "Tanımsız yer") {
            onShow(stop.route.point)
        }
    }
}

private fun DrawScope.drawRoute(camera: MapCamera, route: List<RoutePoint>) {
    val at = route.map { camera.toScreen(it.point) }
    at.zipWithNext().forEach { (a, b) -> drawLine(Color.White, a, b, 6.dp.toPx(), StrokeCap.Round) }
    at.zipWithNext().forEach { (a, b) -> drawLine(ROUTE_COLOR, a, b, 3.dp.toPx(), StrokeCap.Round) }
    route.stops(emptyList()).forEach { drawDot(camera.toScreen(it.route.point), ROUTE_COLOR, 4.dp.toPx()) }
}

private fun DrawScope.drawFix(camera: MapCamera, fix: LocationFix) {
    val at = camera.toScreen(fix.point)
    drawCircle(HERE_COLOR.copy(alpha = 0.15f), camera.metersToPx(fix.accuracyMeters.toDouble(), fix.point.lat), at)
    drawDot(at, HERE_COLOR, 7.dp.toPx())
}

private val PlaceSaver = Saver<Place, String>(
    save = { CoreJson.encodeToString(Place.serializer(), it) },
    restore = { CoreJson.decodeFromString(Place.serializer(), it) },
)

private enum class AreaMode(val title: String) { CIRCLE("Daire"), POLYGON("Serbest şekil"), NONE("Yalnızca Wi-Fi") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditPlaceScreen(app: App, nav: Navigator, deviceId: String, placeId: String?) {
    val policy = cloudState(app, "kurallar", deviceId) { app.cloud.policy(deviceId) }
    if (policy == null) {
        Page("Yer", onBack = nav::back) { item { LoadingNote() } }
        return
    }
    val device = visibleDevice(app, deviceId)
    val group = device?.rulesGroup ?: listOf(deviceId)
    val report = cloudState(app, "konum", deviceId) { app.cloud.location(deviceId) }
    val apps = cloudState(app, "uygulamalar", group) { app.cloud.apps(group) }.orEmpty()
    val appLabel = { pkg: String -> apps.firstOrNull { it.packageName == pkg }?.label ?: pkg }
    val saved = policy.places.firstOrNull { it.id == placeId }
    val id = rememberSaveable { placeId ?: UUID.randomUUID().toString() }
    var draft by rememberSaveable(stateSaver = PlaceSaver) { mutableStateOf(saved ?: Place(id, "")) }
    fun change(next: Place) {
        draft = next
    }

    var mode by rememberSaveable {
        mutableStateOf(
            when {
                saved == null || saved.area?.radiusMeters != null -> AreaMode.CIRCLE
                saved.area != null -> AreaMode.POLYGON
                else -> AreaMode.NONE
            },
        )
    }
    // Serbest şekil üç köşeye ulaşana kadar geçerli bir alan değildir, o yüzden köşeler ayrıca tutulur.
    var corners by remember { mutableStateOf(saved?.area?.takeIf { it.radiusMeters == null }?.points.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var typedWifi by rememberSaveable { mutableStateOf("") }
    val action = rememberAction()
    val camera = rememberMapCamera()

    LaunchedEffect(camera.size != Size.Zero, report?.fix != null) {
        if (camera.size == Size.Zero) return@LaunchedEffect
        val area = saved?.area
        val fix = report?.fix
        when {
            area != null -> camera.fit(area.points, paddingMeters = (area.radiusMeters ?: 60).toDouble())
            fix != null && draft.area == null && corners.isEmpty() -> camera.lookAt(fix.point, 16.0)
        }
    }

    fun setCorners(next: List<GeoPoint>) {
        corners = next
        change(draft.copy(area = if (next.size >= 3) Area.polygon(next) else null))
    }

    fun onTap(point: GeoPoint) = when (mode) {
        AreaMode.CIRCLE -> change(draft.copy(area = Area.circle(point, draft.area?.radiusMeters ?: USUAL_RADIUS)))
        AreaMode.POLYGON -> setCorners(corners + point)
        AreaMode.NONE -> Unit
    }

    val ready = draft.name.isNotBlank() && (draft.area != null || (!BuildConfig.PLAY && draft.wifiNames.isNotEmpty()))
    Page(
        if (placeId == null) "Yeni yer" else "Yeri düzenle",
        onBack = nav::back,
        actions = {
            TextButton(enabled = ready && !action.busy && device != null, onClick = {
                val place = draft.copy(name = draft.name.trim())
                action.run {
                    app.cloud.changePolicy(device!!, appLabel) { current ->
                        val known = current.places.any { it.id == place.id }
                        val next = current.copy(places = if (known) current.places.map { if (it.id == place.id) place else it } else current.places + place)
                        if (BuildConfig.PLAY) next.forPlay() else next
                    }
                    nav.back()
                }
            }) { Text("Kaydet") }
        },
    ) {
        if (action.error != null) item { ErrorText(action.error) }
        item {
            OutlinedTextField(
                draft.name, { change(draft.copy(name = it.take(40))) },
                label = { Text("Yerin adı, örneğin Okul") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AreaMode.entries.filter { it != AreaMode.NONE || !BuildConfig.PLAY }.forEach { option ->
                    FilterChip(mode == option, {
                        if (mode != option) {
                            mode = option
                            corners = emptyList()
                            change(draft.copy(area = null))
                        }
                    }, { Text(option.title) })
                }
            }
        }
        if (mode != AreaMode.NONE) {
            item {
                MapView(camera, "Yerin alanı", Modifier.fillMaxWidth().height(MAP_HEIGHT), onTap = ::onTap) { cam ->
                    policy.places.filter { it.id != id }.forEach { other -> other.area?.let { drawArea(cam, it, Color.Gray) } }
                    draft.area?.let { drawArea(cam, it, PLACE_COLOR) }
                    if (mode == AreaMode.POLYGON) drawCorners(cam, corners, PLACE_COLOR)
                    report?.fix?.let { drawDot(cam.toScreen(it.point), HERE_COLOR, 6.dp.toPx()) }
                }
            }
            item { AreaTools(mode, draft.area, corners, ::setCorners) { change(draft.copy(area = it)) } }
        }
        if (!BuildConfig.PLAY) item {
            Section("Wi-Fi ağları") {
                Note("Telefon bu ağlardan birini görürse de orada sayılır, bağlanması gerekmez. Ağ adı her yerde bulunan bir ad olmasın.")
                val names = (draft.wifiNames + report?.wifiNames.orEmpty()).distinct()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { name ->
                        val on = name in draft.wifiNames
                        FilterChip(on, { change(draft.copy(wifiNames = if (on) draft.wifiNames - name else draft.wifiNames + name)) }, { Text(name) })
                    }
                }
                OutlinedTextField(typedWifi, { typedWifi = it.take(32) }, label = { Text("Başka bir ağın adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(enabled = typedWifi.isNotBlank(), onClick = {
                    change(draft.copy(wifiNames = draft.wifiNames + typedWifi.trim()))
                    typedWifi = ""
                }) { Text("Ağı ekle") }
                if (mode == AreaMode.NONE) Note("Kişi Wi-Fi'ı kapatırsa ağ görülmez. Alanı da çizersen konuma bakılır.")
            }
        }
        item {
            Section("Oradayken") {
                SwitchRow("Gelince ve ayrılınca haber ver", draft.notify) { change(draft.copy(notify = it)) }
                SwitchRow("Telefon kilitlensin", draft.lockPhone, detail = "Yalnızca anlık kilitte açık kalanlar çalışır.") { change(draft.copy(lockPhone = it)) }
                if (!BuildConfig.PLAY) SwitchRow("Kamera kapansın", draft.cameraOff) { change(draft.copy(cameraOff = it)) }
            }
        }
        if (!draft.lockPhone) {
            item {
                Section("Kapanacaklar") {
                    policy.groups.forEach { group ->
                        val on = group.id in draft.closedGroups
                        SwitchRow(group.name, on) { change(draft.copy(closedGroups = if (on) draft.closedGroups - group.id else draft.closedGroups + group.id)) }
                    }
                    val labels = apps.associate { it.packageName to it.label }
                    draft.closedApps.sortedBy { labels[it] ?: it }.forEach { UsageRow(labels[it] ?: it, "", it) }
                    OutlinedButton(onClick = { picking = true }) { Text("Uygulama seç") }
                }
            }
            item {
                Section("Kurallar gevşesin mi?") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 30, 60, 120).forEach { minutes ->
                            FilterChip(!draft.limitsOff && draft.extraMinutes == minutes, {
                                change(draft.copy(limitsOff = false, extraMinutes = minutes))
                            }, { Text(if (minutes == 0) "Değişmesin" else "+${formatMinutes(minutes)}") })
                        }
                        FilterChip(draft.limitsOff, { change(draft.copy(limitsOff = true, extraMinutes = 0)) }, { Text("Süre ve saat kuralları dursun") })
                    }
                    Note("Eklenen süre, oradayken bütün günlük sınırlara uygulanır.")
                }
            }
        }
        if (saved != null) item { TextButton(onClick = { deleting = true }) { Text("Yeri sil") } }
    }
    if (picking) {
        val closable = apps.filter { it.kind != AppKind.CORE && it.kind != AppKind.PHONE }
        AppPicker("Orada kapanacaklar", closable, draft.closedApps, onDismiss = { picking = false }) {
            change(draft.copy(closedApps = it))
            picking = false
        }
    }
    if (deleting) {
        ConfirmDialog("${draft.name} silinsin mi?", "Bu yere bağlı kurallar da kalkar.", "Sil", { deleting = false }) {
            if (device != null) action.run {
                app.cloud.changePolicy(device, appLabel) { current -> current.copy(places = current.places.filter { it.id != id }) }
                nav.back()
            }
        }
    }
}

@Composable
private fun AreaTools(mode: AreaMode, area: Area?, corners: List<GeoPoint>, onCorners: (List<GeoPoint>) -> Unit, onArea: (Area) -> Unit) {
    if (mode == AreaMode.CIRCLE) {
        val radius = area?.radiusMeters
        if (radius == null) {
            Note("Merkezi seçmek için haritaya dokun.")
        } else {
            Text("Yarıçap: $radius m")
            Slider(
                value = radius.toFloat(),
                onValueChange = { onArea(Area.circle(area.points.single(), (it / RADIUS_STEP).roundToInt() * RADIUS_STEP)) },
                valueRange = MIN_RADIUS.toFloat()..MAX_RADIUS.toFloat(),
            )
            if (radius < SMALL_RADIUS) Note("Konum kapalı alanda 100 metreye kadar şaşabilir. Küçük alanda geç fark edilebilir.")
        }
        return
    }
    Note(
        when (corners.size) {
            0 -> "Alanın köşelerine sırayla dokun."
            1, 2 -> "${3 - corners.size} köşe daha koy."
            else -> "${corners.size} köşe. Eklemek için dokunmaya devam et."
        },
    )
    FlowRowOf {
        OutlinedButton(enabled = corners.isNotEmpty(), onClick = { onCorners(corners.dropLast(1)) }) { Text("Son köşeyi geri al") }
        OutlinedButton(enabled = corners.isNotEmpty(), onClick = { onCorners(emptyList()) }) { Text("Baştan çiz") }
    }
}

private const val USUAL_RADIUS = 150
private const val MIN_RADIUS = 50
private const val MAX_RADIUS = 1500
private const val RADIUS_STEP = 10
private const val SMALL_RADIUS = 100
private const val ASK_WAIT_MILLIS = 60_000L
