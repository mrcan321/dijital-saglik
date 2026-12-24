package io.github.mrcan321.dijitalsaglik.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.app
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.BlockReason
import io.github.mrcan321.dijitalsaglik.core.Evaluation
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.core.isAlwaysOpen
import io.github.mrcan321.dijitalsaglik.core.isOpenInLock
import java.time.Instant

/** Kullanılan uygulama kapandığında neden kapandığını ve ne yapılabileceğini anlatır. */
class LockActivity : ComponentActivity() {
    private var lockedPackage by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lockedPackage = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        setContent { AppTheme { Surface(Modifier.fillMaxSize()) { Content(lockedPackage) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        lockedPackage = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Content(pkg: String) {
        // Play sürümünde kapalı uygulama bu ekranın hemen altındadır; geri tuşu ona dönmemeli.
        BackHandler(onBack = ::goHome)
        val current by app.supervisor.evaluation.collectAsStateWithLifecycle()
        val closed = current.closes(pkg)
        // Kilit kalkınca ekran kapanana kadar son halini korur; yoksa bir an nedensiz bir "kapandı" yazısı görünür.
        val kept = remember(pkg) { arrayOfNulls<Evaluation>(1) }
        if (closed) kept[0] = current
        val evaluation = kept[0] ?: current
        val apps by app.supervisor.apps.collectAsStateWithLifecycle()
        val label = apps.firstOrNull { it.packageName == pkg }?.label ?: "Uygulama"
        val state by app.store.state.collectAsStateWithLifecycle()
        val wholePhone = evaluation?.wholePhoneReason
        val lock = evaluation?.lock?.takeIf { evaluation?.lockActive == true }
        val reasons = evaluation?.decisions?.get(pkg)?.takeIf { it.blocked }?.reasons.orEmpty()
        // Neden ortadan kalkınca ekran kendiliğinden kapanır: anlık kilit açılınca, mola bitince, ek süre gelince,
        // denetim ADB ile kaldırılınca (o zaman current yeniden null olur).
        val ready = current != null
        var wasReady by remember { mutableStateOf(false) }
        LaunchedEffect(ready, closed) {
            if (ready) wasReady = true
            if (wasReady && !closed) finish()
        }
        // Ek süre bu kilitleri açmaz, istemek boşuna olur.
        val timeHelps = lock == null && reasons.any { it !is BlockReason.OpeningLimit } && reasons.none {
            it is BlockReason.NotApproved || it is BlockReason.BlockedByManager || it is BlockReason.UsageAccessLost ||
                it is BlockReason.ClockNotTrusted ||
                it is BlockReason.ClosedNow || it is BlockReason.OtherBrowser || it is BlockReason.Break ||
                it is BlockReason.SettingsLocked
        }
        // Kazanılan süre saat ve yer kurallarını aşmaz; yalnızca bu uygulamaya yarayan bir kural varsa önerilir.
        val timeBound = reasons.any { it is BlockReason.Window || it is BlockReason.AtPlace || it is BlockReason.OutsideHours }
        val canEarn = timeHelps && !timeBound && state.policy.earn.rules.any { rule ->
            when (rule.target.type) {
                TargetType.DEVICE -> reasons.all { it is BlockReason.TotalLimit }
                TargetType.GROUP -> pkg in evaluation?.policy?.group(rule.target.id)?.packages.orEmpty() && reasons.none { it is BlockReason.AppLimit }
                TargetType.APP -> rule.target.id == pkg
            }
        }
        val openingsDone = lock == null && reasons.any { it is BlockReason.OpeningLimit }
        val policy = state.policy
        val open = apps.filter {
            val entry = AppEntry(it.packageName, it.kind)
            it.kind != AppKind.CORE && (if (lock != null || wholePhone is BlockReason.AtPlace) policy.isOpenInLock(entry) else policy.isAlwaysOpen(entry)) &&
                evaluation?.decisions?.get(it.packageName)?.blocked != true
        }

        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                if (wholePhone != null) reasonTitle(wholePhone) else "$label kapandı",
                style = MaterialTheme.typography.headlineMedium,
            )
            if (lock != null) {
                if (lock.note.isNotEmpty()) Text("“${lock.note}”", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${lock.by.ifEmpty { state.managerName ?: "Yöneticin" }} saat ${clock(Instant.ofEpochMilli(lock.startsAtMillis))} itibarıyla kilitledi. ${untilText(lock.untilMillis)}",
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                reasons.map(::reasonText).distinct().forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lock != null && state.writesFreely) {
                    Button(onClick = {
                        startActivity(MainActivity.messagesIntent(this@LockActivity))
                        finish()
                    }) { Text("Mesaj yaz") }
                }
                if (wholePhone != null || BlockReason.SettingsLocked in reasons) {
                    OutlinedButton(onClick = {
                        startActivity(MainActivity.enterCodeIntent(this@LockActivity))
                        finish()
                    }) { Text("Açma kodu gir") }
                }
                if (openingsDone) {
                    Button(onClick = {
                        startActivity(MainActivity.askOpeningsIntent(this@LockActivity, pkg))
                        finish()
                    }) { Text("Ek açma iste") }
                }
                if (timeHelps) {
                    Button(onClick = {
                        startActivity(MainActivity.askTimeIntent(this@LockActivity, TimeTarget(TargetType.APP, pkg)))
                        finish()
                    }) { Text("Ek süre iste") }
                }
                if (canEarn) {
                    OutlinedButton(onClick = {
                        startActivity(MainActivity.earnIntent(this@LockActivity))
                        finish()
                    }) { Text("Süre kazan") }
                }
                OutlinedButton(onClick = ::goHome) { Text("Ana ekran") }
            }
            SosCard(app, state)
            if (wholePhone != null && open.isNotEmpty()) {
                Text("Açık kalanlar", style = MaterialTheme.typography.titleMedium)
                LazyColumn {
                    items(open, key = { it.packageName }) { item ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                packageManager.getLaunchIntentForPackage(item.packageName)?.let {
                                    startActivity(it)
                                    finish()
                                }
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AppIcon(item.packageName, item.label)
                            Text(item.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_PACKAGE = "paket"

        fun intent(context: Context, packageName: String): Intent =
            Intent(context, LockActivity::class.java)
                .putExtra(EXTRA_PACKAGE, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** Şu an [pkg] uygulamasının üstünde kilit ekranı durmalı mı? Boş ad, anlık kilidin kendi ekranıdır. */
internal fun Evaluation?.closes(pkg: String): Boolean = when {
    this == null -> false
    pkg.isEmpty() -> lockActive && lock != null
    else -> wholePhoneReason != null || decisions[pkg]?.blocked == true
}

fun reasonTitle(reason: BlockReason): String = when (reason) {
    is BlockReason.Window -> "${reason.name} kilidi sürüyor"
    is BlockReason.TotalLimit -> "Bugünkü ekran süren doldu"
    is BlockReason.Locked -> "Telefonun kilitli"
    is BlockReason.AtPlace -> "${reason.name} bölgesinde telefon kilitli"
    is BlockReason.Break -> "Mola zamanı"
    else -> reasonText(reason)
}
