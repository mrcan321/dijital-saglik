package io.github.mrcan321.dijitalsaglik.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrcan321.dijitalsaglik.app
import io.github.mrcan321.dijitalsaglik.core.AppEntry
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.BlockReason
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.core.isAlwaysOpen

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

    @Composable
    private fun Content(pkg: String) {
        val evaluation by app.supervisor.evaluation.collectAsStateWithLifecycle()
        val apps by app.supervisor.apps.collectAsStateWithLifecycle()
        val label = apps.firstOrNull { it.packageName == pkg }?.label ?: "Uygulama"
        val wholePhone = evaluation?.wholePhoneReason
        val reasons = evaluation?.decisions?.get(pkg)?.takeIf { it.blocked }?.reasons.orEmpty()
        // Ek süre bu kilitleri açmaz, istemek boşuna olur.
        val timeHelps = reasons.none {
            it is BlockReason.NotApproved || it is BlockReason.BlockedByManager || it is BlockReason.UsageAccessLost
        }
        val policy = app.store.value.policy
        val open = apps.filter {
            it.kind != AppKind.CORE && policy.isAlwaysOpen(AppEntry(it.packageName, it.kind)) &&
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
            reasons.map(::reasonText).distinct().forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (timeHelps) {
                    Button(onClick = {
                        startActivity(MainActivity.askTimeIntent(this@LockActivity, TimeTarget(TargetType.APP, pkg)))
                        finish()
                    }) { Text("Ek süre iste") }
                }
                OutlinedButton(onClick = {
                    startActivity(
                        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    finish()
                }) { Text("Ana ekran") }
            }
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

fun reasonTitle(reason: BlockReason): String = when (reason) {
    is BlockReason.Window -> "${reason.name} kilidi sürüyor"
    is BlockReason.TotalLimit -> "Bugünkü ekran süren doldu"
    else -> reasonText(reason)
}
