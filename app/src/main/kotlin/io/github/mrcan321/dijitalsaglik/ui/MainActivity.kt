package io.github.mrcan321.dijitalsaglik.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.GuardService
import io.github.mrcan321.dijitalsaglik.app
import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
sealed interface Screen {
    @Serializable
    data object MyTime : Screen

    @Serializable
    data class AskTime(val target: TimeTarget? = null) : Screen

    @Serializable
    data object ProposeRules : Screen

    @Serializable
    data object Managed : Screen

    @Serializable
    data object AddDevice : Screen

    @Serializable
    data class Device(val id: String, val tab: DeviceTab = DeviceTab.CONTROL) : Screen

    @Serializable
    data class EditRules(val deviceId: String) : Screen

    /** Değişiklik geçmişi. [deviceId] yoksa kişinin kendi telefonu. */
    @Serializable
    data class History(val deviceId: String? = null) : Screen

    /** Geçici vekiller. */
    @Serializable
    data class Deputies(val deviceId: String) : Screen

    /** Aynı kişinin diğer cihazları. */
    @Serializable
    data class LinkedDevices(val deviceId: String) : Screen

    /** Son konum, rota ve yerler. */
    @Serializable
    data class Map(val deviceId: String) : Screen

    /** [placeId] yoksa yeni yer. */
    @Serializable
    data class EditPlace(val deviceId: String, val placeId: String? = null) : Screen

    /** [deviceId] yoksa denetlenen kişinin yöneticisiyle yazışması. */
    @Serializable
    data class Messages(val deviceId: String? = null) : Screen

    @Serializable
    data object EnterCode : Screen

    @Serializable
    data class AskOpenings(val packageName: String) : Screen

    @Serializable
    data object MyActivity : Screen

    @Serializable
    data object Earn : Screen

    @Serializable
    data class EarnQuiz(val ruleId: String) : Screen

    @Serializable
    data class EarnTask(val ruleId: String) : Screen

    /** [deviceId] yoksa kişinin kendi telefonu. */
    @Serializable
    data class AppActivity(val deviceId: String?, val packageName: String, val view: ActivityView) : Screen
}

class Navigator(initial: List<Screen>) {
    var stack by mutableStateOf(initial)
        private set
    val current: Screen get() = stack.last()

    fun open(screen: Screen) {
        stack = stack + screen
    }

    fun back() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    fun root(vararg screens: Screen) {
        stack = screens.toList()
    }

    companion object {
        private val serializer = ListSerializer(Screen.serializer())
        val Saver = Saver<Navigator, String>(
            save = { CoreJson.encodeToString(serializer, it.stack) },
            restore = { Navigator(CoreJson.decodeFromString(serializer, it)) },
        )
    }
}

/** Geri dönülen ekran bıraktığı gibi açılır (seçili sekme, kaydırma); kapatılan ekranın durumu silinir. */
@Composable
private fun KeepingState(nav: Navigator, content: @Composable (Screen) -> Unit) {
    val holder = rememberSaveableStateHolder()
    val memories = remember { HashMap<String, MutableMap<Any, Any?>>() }
    val keys = nav.stack.mapIndexed { index, screen -> "$index-$screen" }
    var known by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(keys) {
        (known - keys.toSet()).forEach {
            holder.removeState(it)
            memories.remove(it)
        }
        known = keys
    }
    val screen = nav.current
    CompositionLocalProvider(LocalScreenMemory provides memories.getOrPut(keys.last()) { HashMap() }) {
        holder.SaveableStateProvider(keys.last()) { content(screen) }
    }
}

class MainActivity : ComponentActivity() {
    private var pendingTarget by mutableStateOf<List<Screen>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingTarget = targetOf(intent)
        setContent {
            AppTheme {
                val state by app.store.state.collectAsStateWithLifecycle()
                val role = state.role
                if (BuildConfig.PLAY && role == null) {
                    RoleScreen(app)
                    return@AppTheme
                }
                val home = if (state.canBeSupervised) Screen.MyTime else Screen.Managed
                val nav = rememberSaveable(role, saver = Navigator.Saver) { Navigator(listOf(home)) }
                val target = pendingTarget
                LaunchedEffect(target) {
                    if (target != null) {
                        nav.root(*target.toTypedArray())
                        pendingTarget = null
                    }
                }
                Content(app, nav)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingTarget = targetOf(intent)
    }

    override fun onResume() {
        super.onResume()
        // Uygulama ön plandayken servis her zaman başlatılabilir.
        GuardService.startIfNeeded(this)
        app.supervisor.wake()
    }

    private fun targetOf(intent: Intent): List<Screen>? {
        val uri = intent.data ?: return null
        return when (uri.host) {
            HOST_DEVICE -> uri.lastPathSegment?.let { id ->
                val tab = DeviceTab.entries.firstOrNull { it.name == uri.getQueryParameter("sekme") } ?: DeviceTab.CONTROL
                listOf(Screen.Managed, Screen.Device(id, tab))
            }
            HOST_MESSAGES -> when (val id = uri.lastPathSegment) {
                null -> listOf(Screen.MyTime, Screen.Messages())
                else -> listOf(Screen.Managed, Screen.Device(id), Screen.Messages(id))
            }
            HOST_MAP -> uri.lastPathSegment?.let { listOf(Screen.Managed, Screen.Device(it), Screen.Map(it)) }
            HOST_ASK_OPENINGS -> uri.lastPathSegment?.let { listOf(Screen.MyTime, Screen.AskOpenings(it)) }
            HOST_EARN -> listOf(Screen.MyTime, Screen.Earn)
            HOST_ACTIVITY -> listOf(Screen.MyTime, Screen.MyActivity)
            HOST_CODE -> listOf(Screen.MyTime, Screen.EnterCode)
            HOST_ASK -> listOf(
                Screen.MyTime,
                Screen.AskTime(uri.getQueryParameter("hedef")?.let { CoreJson.decodeFromString(TimeTarget.serializer(), it) }),
            )
            else -> null
        }
    }

    companion object {
        private const val HOST_DEVICE = "telefon"
        private const val HOST_ASK = "ek-sure"
        private const val HOST_MAP = "konum"
        private const val HOST_MESSAGES = "mesajlar"
        private const val HOST_ASK_OPENINGS = "ek-acma"
        private const val HOST_CODE = "acma-kodu"
        private const val HOST_EARN = "sure-kazan"
        private const val HOST_ACTIVITY = "ozetim"

        fun intent(context: Context, deviceId: String? = null, tab: DeviceTab = DeviceTab.CONTROL): Intent = base(context).apply {
            data = (if (deviceId != null) "dijitalsaglik://$HOST_DEVICE/$deviceId?sekme=$tab" else "dijitalsaglik://ana").toUri()
        }

        fun mapIntent(context: Context, deviceId: String): Intent = base(context).apply {
            data = "dijitalsaglik://$HOST_MAP/$deviceId".toUri()
        }

        fun messagesIntent(context: Context, deviceId: String? = null): Intent = base(context).apply {
            data = "dijitalsaglik://$HOST_MESSAGES${deviceId?.let { "/$it" }.orEmpty()}".toUri()
        }

        fun askOpeningsIntent(context: Context, packageName: String): Intent = base(context).apply {
            data = "dijitalsaglik://$HOST_ASK_OPENINGS/$packageName".toUri()
        }

        fun enterCodeIntent(context: Context): Intent = base(context).apply { data = "dijitalsaglik://$HOST_CODE".toUri() }

        fun earnIntent(context: Context): Intent = base(context).apply { data = "dijitalsaglik://$HOST_EARN".toUri() }

        fun activityIntent(context: Context): Intent = base(context).apply { data = "dijitalsaglik://$HOST_ACTIVITY".toUri() }

        fun askTimeIntent(context: Context, target: TimeTarget): Intent = base(context).apply {
            data = Uri.Builder().scheme("dijitalsaglik").authority(HOST_ASK)
                .appendQueryParameter("hedef", CoreJson.encodeToString(TimeTarget.serializer(), target)).build()
        }

        private fun base(context: Context) = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}

@Composable
private fun Content(app: App, nav: Navigator) {
    BackHandler(enabled = nav.stack.size > 1) { nav.back() }
    val evaluation by app.supervisor.evaluation.collectAsStateWithLifecycle()
    val locked = evaluation?.lockActive == true
    val state by app.store.state.collectAsStateWithLifecycle()
    // Denetim bitince istek, görev veya özet ekranında kalan kişi, artık hiç dolmayacak bir ekrana bakmasın.
    val leftover = !state.isSupervised && nav.stack.first() == Screen.MyTime && nav.stack.size > 1
    LaunchedEffect(leftover) { if (leftover) nav.root(Screen.MyTime) }
    // Kendi telefonu kilitli olan da acil durumda karşısındakinin yerini görebilmeli.
    if (locked && nav.stack.first() == Screen.Managed && nav.current !is Screen.Map) {
        ManagingLockedScreen(nav)
        return
    }
    KeepingState(nav) { screen ->
        when (screen) {
            Screen.MyTime -> MyTimeScreen(app, nav)
            is Screen.AskTime -> AskTimeScreen(app, nav, screen.target)
            Screen.ProposeRules -> ProposeRulesScreen(app, nav)
            Screen.Managed -> ManagedScreen(app, nav)
            Screen.AddDevice -> AddDeviceScreen(app, nav)
            is Screen.Device -> DeviceScreen(app, nav, screen.id, screen.tab)
            is Screen.Messages -> MessagesScreen(app, nav, screen.deviceId)
            is Screen.Map -> MapScreen(app, nav, screen.deviceId, ownPhoneLocked = locked)
            is Screen.EditPlace -> EditPlaceScreen(app, nav, screen.deviceId, screen.placeId)
            Screen.EnterCode -> EnterCodeScreen(app, nav)
            is Screen.AskOpenings -> AskOpeningsScreen(app, nav, screen.packageName)
            Screen.MyActivity -> MyActivityScreen(app, nav)
            Screen.Earn -> EarnScreen(app, nav)
            is Screen.EarnQuiz -> EarnQuizScreen(app, nav, screen.ruleId)
            is Screen.EarnTask -> EarnTaskScreen(app, nav, screen.ruleId)
            is Screen.AppActivity -> AppActivityScreen(app, nav, screen.deviceId, screen.packageName, screen.view)
            is Screen.EditRules -> EditRulesScreen(app, nav, screen.deviceId)
            is Screen.History -> HistoryScreen(app, nav, screen.deviceId)
            is Screen.Deputies -> DeputiesScreen(app, nav, screen.deviceId)
            is Screen.LinkedDevices -> LinkedDevicesScreen(app, nav, screen.deviceId)
        }
    }

}

/** İki rol arasındaki geçiş. Yönetici derlemesinde ve Play sürümünde telefonun tek rolü olduğu için görünmez. */
@Composable
fun RoleBar(nav: Navigator) {
    if (!BuildConfig.CAN_BE_SUPERVISED || BuildConfig.PLAY) return
    NavigationBar {
        NavigationBarItem(
            selected = nav.current == Screen.MyTime,
            onClick = { nav.root(Screen.MyTime) },
            icon = { Icon(Icons.Default.Home, null) },
            label = { Text("Benim sürelerim") },
        )
        NavigationBarItem(
            selected = nav.stack.first() == Screen.Managed,
            onClick = { nav.root(Screen.Managed) },
            icon = { Icon(Icons.Default.Person, null) },
            label = { Text("Yönettiklerim") },
        )
    }
}
