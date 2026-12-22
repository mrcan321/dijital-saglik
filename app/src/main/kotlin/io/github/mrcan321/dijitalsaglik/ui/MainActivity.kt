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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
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
    data class Device(val id: String) : Screen

    @Serializable
    data class EditRules(val deviceId: String) : Screen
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

class MainActivity : ComponentActivity() {
    private var pendingTarget by mutableStateOf<List<Screen>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingTarget = targetOf(intent)
        setContent {
            AppTheme {
                val home = if (BuildConfig.CAN_BE_SUPERVISED) Screen.MyTime else Screen.Managed
                val nav = rememberSaveable(saver = Navigator.Saver) { Navigator(listOf(home)) }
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
            HOST_DEVICE -> uri.lastPathSegment?.let { listOf(Screen.Managed, Screen.Device(it)) }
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

        fun intent(context: Context, deviceId: String? = null): Intent = base(context).apply {
            data = (if (deviceId != null) "dijitalsaglik://$HOST_DEVICE/$deviceId" else "dijitalsaglik://ana").toUri()
        }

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
    when (val screen = nav.current) {
        Screen.MyTime -> MyTimeScreen(app, nav)
        is Screen.AskTime -> AskTimeScreen(app, nav, screen.target)
        Screen.ProposeRules -> ProposeRulesScreen(app, nav)
        Screen.Managed -> ManagedScreen(app, nav)
        Screen.AddDevice -> AddDeviceScreen(app, nav)
        is Screen.Device -> DeviceScreen(app, nav, screen.id)
        is Screen.EditRules -> EditRulesScreen(app, nav, screen.deviceId)
    }
}

/** İki rol arasındaki geçiş. Yalnızca yönetici derlemesinde tek rol olduğu için görünmez. */
@Composable
fun RoleBar(nav: Navigator) {
    if (!BuildConfig.CAN_BE_SUPERVISED) return
    NavigationBar {
        NavigationBarItem(
            selected = nav.current == Screen.MyTime,
            onClick = { nav.root(Screen.MyTime) },
            icon = { Icon(Icons.Default.Home, null) },
            label = { Text("Benim sürelerim") },
        )
        NavigationBarItem(
            selected = nav.current == Screen.Managed,
            onClick = { nav.root(Screen.Managed) },
            icon = { Icon(Icons.Default.Person, null) },
            label = { Text("Yönettiklerim") },
        )
    }
}
