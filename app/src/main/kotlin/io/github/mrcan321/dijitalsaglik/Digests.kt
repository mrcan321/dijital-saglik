package io.github.mrcan321.dijitalsaglik

import io.github.mrcan321.dijitalsaglik.core.digestText
import io.github.mrcan321.dijitalsaglik.core.dueDigest
import java.time.LocalDate
import java.time.ZonedDateTime

/** Haftalık özet bildirimleri: denetlenen kişiye kendi haftası, yöneticiye yönettiği herkesinki. */
class Digests(private val app: App) {
    suspend fun sendDue() {
        val sunday = dueDigest(ZonedDateTime.now()) ?: return
        val state = app.store.value
        if (state.isSupervised) {
            val uid = app.cloud.signIn()
            send(uid, sunday, listOf(uid) + state.siblings.keys) { app.notifier.digest(null, "Haftalık özetin", it) }
        }
        if (state.isManager) app.managerWatcher.sendDigests(sunday)
    }

    /** Aynı haftanın özeti bir kez gider. O hafta kayıt yoksa bildirim çıkmaz ve yeniden bakılmaz. */
    suspend fun send(personId: String, sunday: LocalDate, deviceIds: List<String>, notify: (text: String) -> Unit) {
        val id = "ozet-$personId-$sunday"
        if (id in app.store.value.notified) return
        val reports = app.cloud.fetchUsage(deviceIds, DAYS)
        val labels = app.cloud.fetchApps(deviceIds.take(1)).associate { it.packageName to it.label }
        val text = digestText(reports, sunday) { labels[it] ?: it }
        app.store.once(id) { if (text != null) notify(text) }
    }

    private companion object {
        /** İki hafta ve özetin geç gidebileceği günler. */
        const val DAYS = 18L
    }
}
