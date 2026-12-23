package io.github.mrcan321.dijitalsaglik.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.mrcan321.dijitalsaglik.App
import io.github.mrcan321.dijitalsaglik.LocalState
import io.github.mrcan321.dijitalsaglik.cloud.DeviceDoc
import io.github.mrcan321.dijitalsaglik.core.AppKind
import io.github.mrcan321.dijitalsaglik.core.InternetCut
import io.github.mrcan321.dijitalsaglik.core.KnownSites
import io.github.mrcan321.dijitalsaglik.core.MILLIS_PER_MINUTE
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.SiteMode
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.WebPolicy
import io.github.mrcan321.dijitalsaglik.core.describe
import io.github.mrcan321.dijitalsaglik.core.isActive
import io.github.mrcan321.dijitalsaglik.core.nextClockTime
import io.github.mrcan321.dijitalsaglik.core.normalizeSite
import io.github.mrcan321.dijitalsaglik.core.withSiteOpen
import io.github.mrcan321.dijitalsaglik.device.InstalledApp
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// --- Yönetici: anlık kesinti ---

@Composable
fun InternetSection(app: App, device: DeviceDoc, control: RemoteControl?) {
    val action = rememberAction()
    val now = rememberNow()
    var choosing by remember { mutableStateOf(false) }
    val cut = control?.internetCut?.takeIf { it.isActive(now) && it.id !in device.ack.opened }
    Section("İnternet", highlight = cut != null) {
        if (cut == null) {
            OutlinedButton(enabled = !action.busy, onClick = { choosing = true }) { Text("İnterneti durdur") }
            val choose = if (device.can(Power.RULES)) " Bağlı kalacak uygulamaları Kurallar sekmesinden seçersin." else ""
            Note("Telefon açık kalır, arama ve SMS çalışır.$choose")
        } else {
            Text(
                when {
                    device.ack.internetCut != cut.id -> "Gönderildi, telefona ulaşması bekleniyor."
                    cut.untilMillis == null -> "İnternet kapalı, sen açana kadar."
                    else -> "İnternet kapalı. ${clockOf(cut.untilMillis!!)} olunca açılacak."
                },
            )
            Button(enabled = !action.busy, onClick = { action.run { app.cloud.setInternetCut(device, null) } }) { Text("İnterneti aç") }
        }
        if (device.ack.filterWorks == false) {
            Note("Yetişkin filtresi henüz çalışmıyor. Telefon filtre sunucusuna ulaşamadı, dakikada bir yeniden deniyor. Bazı ağlar bu sunucuyu engeller.")
        }
        ActionResult(action)
    }
    if (choosing) CutDialog({ choosing = false }) { until ->
        action.run { app.cloud.setInternetCut(device, InternetCut(UUID.randomUUID().toString(), System.currentTimeMillis(), until)) }
    }
}

@Composable
private fun CutDialog(onDismiss: () -> Unit, onDone: (Long?) -> Unit) {
    var minutes by remember { mutableIntStateOf(60) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("İnterneti durdur") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Ne zamana kadar?")
                UntilChoice(minutes, UNTIL_MORNING to "Sabah 07.00") { minutes = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val now = Instant.now()
                onDone(
                    when (minutes) {
                        0 -> null
                        UNTIL_MORNING -> nextClockTime(now, MORNING_MINUTE, ZoneId.systemDefault()).toEpochMilli()
                        else -> now.toEpochMilli() + minutes * MILLIS_PER_MINUTE
                    },
                )
                onDismiss()
            }) { Text("Durdur") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

// --- Kural düzenleyici ---

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WebSection(policy: Policy, apps: List<InstalledApp>, label: (String) -> String, onChange: (Policy) -> Unit) {
    val web = policy.web
    fun change(new: WebPolicy) = onChange(policy.copy(web = new))
    var adding by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Picking?>(null) }

    Section("İnternet ve siteler") {
        SwitchRow(
            "Yetişkin sitelerini engelle",
            web.adultFilter,
            detail = "Bütün uygulamalarda geçerlidir. Cloudflare'ın aile filtreli DNS'i kullanılır, açılan sitelerin adları ona sorulur. Bu DNS'i engelleyen ağlarda (bazı okul ve otel ağları) internet açılmaz.",
        ) { change(web.copy(adultFilter = it)) }
        SwitchRow(
            "Güvenli arama",
            web.safeSearch,
            detail = "Google aramasında uygunsuz sonuçlar gizlenir, YouTube sitesi kısıtlı modda açılır. Yalnızca Chrome'da geçerlidir, YouTube uygulamasını etkilemez.",
        ) { change(web.copy(safeSearch = it)) }
        SwitchRow("VPN'i engelle", web.vpnBlocked, detail = "VPN açan kişi filtreyi aşabilir. İş için VPN kullanan yetişkinde kapalı bırak.") {
            change(web.copy(vpnBlocked = it))
        }

        Text("Site listesi")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            mapOf(SiteMode.OFF to "Yok", SiteMode.BLOCK_LISTED to "Yazdıklarım kapalı", SiteMode.ONLY_LISTED to "Yalnızca yazdıklarım açık").forEach { (mode, text) ->
                FilterChip(web.siteMode == mode, { change(web.copy(siteMode = mode)) }, { Text(text) })
            }
        }
        if (web.siteMode != SiteMode.OFF) {
            val only = web.siteMode == SiteMode.ONLY_LISTED
            val sites = if (only) web.allowedSites else web.blockedSites
            fun changeSites(new: Set<String>) = change(if (only) web.copy(allowedSites = new) else web.copy(blockedSites = new))
            sites.sorted().forEach { site -> RemovableRow(site, "", null, {}) { changeSites(sites - site) } }
            if (only && "google.com" !in sites) Note("Google'da arama yapılabilmesi için google.com adresini de ekle.")
            AddButton("Site ekle") { adding = true }
            Note("Liste Chrome'da geçerlidir. Uygulamaların kendi içinde açtığı sayfaları kapsamaz.")
            val browsers = apps.filter { it.otherBrowser }
            if (browsers.isNotEmpty()) Note("Listeyi uygulamayan diğer tarayıcılar kapanır. Açık bırakırsan liste orada geçmez:")
            browsers.forEach { browser ->
                val open = browser.packageName in web.openBrowsers
                SwitchRow(browser.label, open, browser.packageName) { on ->
                    change(web.copy(openBrowsers = if (on) web.openBrowsers + browser.packageName else web.openBrowsers - browser.packageName))
                }
            }
            if (adding) SiteDialog("Site ekle", { adding = false }) { changeSites(sites + it) }
        }
        SettingRow(
            "Sitesi de kapansın",
            if (web.closeSiteOf.isEmpty()) "yok" else "${web.closeSiteOf.size} uygulama",
            detail = "Seçtiğin uygulama kapanınca sitesi de Chrome'da kapanır." + web.closeSiteOf.names(label),
        ) { picking = Picking.CLOSE_SITE }
        SettingRow(
            "İnternet durunca bağlı kalanlar",
            if (web.keepOnline.isEmpty()) "yok" else "${web.keepOnline.size} uygulama",
            detail = "Örneğin harita ve banka." + web.keepOnline.names(label),
        ) { picking = Picking.KEEP_ONLINE }
    }
    when (picking) {
        Picking.CLOSE_SITE -> {
            val known = apps.filter { KnownSites.of(it.packageName).isNotEmpty() }
            if (known.isEmpty()) {
                AlertDialog(
                    onDismissRequest = { picking = null },
                    text = { Text("Bu telefonda sitesini bildiğimiz bir uygulama yok. Siteyi Site listesine elle ekleyebilirsin.") },
                    confirmButton = { TextButton(onClick = { picking = null }) { Text("Tamam") } },
                )
            } else {
                AppPicker("Sitesi de kapansın", known, web.closeSiteOf, onDismiss = { picking = null }) {
                    change(web.copy(closeSiteOf = it))
                    picking = null
                }
            }
        }
        Picking.KEEP_ONLINE -> {
            val choices = apps.filter { it.kind != AppKind.CORE && it.kind != AppKind.PHONE }
            AppPicker("Bağlı kalacaklar", choices, web.keepOnline, onDismiss = { picking = null }) {
                change(web.copy(keepOnline = it))
                picking = null
            }
        }
        null -> Unit
    }
}

private enum class Picking { CLOSE_SITE, KEEP_ONLINE }

private fun Set<String>.names(label: (String) -> String) = if (isEmpty()) "" else " Seçili: ${map(label).sorted().joinToString(", ")}."

@Composable
private fun SiteField(text: String, onChange: (String) -> Unit) = OutlinedTextField(
    text,
    onChange,
    label = { Text("Site, örneğin eba.gov.tr") },
    singleLine = true,
    isError = text.isNotBlank() && normalizeSite(text) == null,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun SiteDialog(title: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val site = normalizeSite(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SiteField(text) { text = it }
                Note("Sitenin alt adreslerini de kapsar. Tek bir bölüm için youtube.com/shorts gibi yazabilirsin.")
            }
        },
        confirmButton = { TextButton(enabled = site != null, onClick = { onDone(site!!); onDismiss() }) { Text("Ekle") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

// --- Denetlenen kişi ---

@Composable
internal fun InternetCutCard(cut: InternetCut, state: LocalState, labels: Map<String, String>) = Section("İnternet kapalı", highlight = true) {
    val online = state.policy.web.keepOnline.mapNotNull { labels[it] }.sorted()
    Text("${state.managerName ?: "Yöneticin"} interneti durdurdu. Arama ve SMS çalışır${if (online.isEmpty()) "." else ", ${online.joinToString(", ")} bağlı."}")
    Text(untilText(cut.untilMillis))
}

@Composable
internal fun MyInternetSection(app: App, state: LocalState, labels: Map<String, String>) {
    var asking by remember { mutableStateOf(false) }
    val web = state.policy.web
    Section("İnternet kuralları") {
        web.describe { labels[it] ?: it }.forEach { Text(it) }
        if (web.siteMode != SiteMode.OFF) OutlinedButton(onClick = { asking = true }) { Text("Bir sitenin açılmasını iste") }
    }
    if (asking) AskSiteDialog(app, state.policy) { asking = false }
}

@Composable
private fun AskSiteDialog(app: App, policy: Policy, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    val site = normalizeSite(text)
    val proposal = site?.let { policy.web.withSiteOpen(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Site iste") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SiteField(text) { text = it }
                if (site != null && proposal == policy.web) Note("Bu site zaten açık.")
                OutlinedTextField(reason, { reason = it.take(300) }, label = { Text("Neden gerekiyor?") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                enabled = proposal != null && proposal != policy.web && reason.isNotBlank(),
                onClick = {
                    val at = System.currentTimeMillis()
                    app.supervisor.submit(
                        SupervisionRequest(
                            id = "oneri-$at",
                            kind = RequestKind.RULE_PROPOSAL,
                            createdAtMillis = at,
                            reason = reason.trim(),
                            proposedPolicy = policy.copy(web = proposal!!).toJson(),
                        ),
                    )
                    onDismiss()
                },
            ) { Text("Gönder") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}
