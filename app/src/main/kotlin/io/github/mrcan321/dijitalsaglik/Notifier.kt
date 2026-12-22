package io.github.mrcan321.dijitalsaglik

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.mrcan321.dijitalsaglik.ui.MainActivity

class Notifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var serviceRunning = false
    private var shownStatus: String? = null

    fun createChannels() {
        manager.createNotificationChannels(
            listOf(
                channel(STATUS, "Çalışma durumu", NotificationManager.IMPORTANCE_LOW),
                channel(REQUESTS, "Gelen istekler", NotificationManager.IMPORTANCE_HIGH),
                channel(ALERTS, "Koruma uyarıları", NotificationManager.IMPORTANCE_HIGH),
                channel(INFO, "Süre bilgisi", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    fun status(text: String): Notification =
        builder(STATUS, "Dijital Sağlık çalışıyor", text, MainActivity.intent(context))
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    /** Kalıcı bildirimin metni. Servis çalışmıyorken veya metin aynıyken bir şey yapmaz. */
    @Synchronized
    fun updateStatus(text: String) {
        if (!serviceRunning || text == shownStatus) return
        shownStatus = text
        manager.notify(STATUS_ID, status(text))
    }

    @Synchronized
    fun onServiceState(running: Boolean) {
        serviceRunning = running
        shownStatus = null
    }

    /** Yöneticiye: denetlenen telefondan gelen istek. */
    fun request(deviceId: String, requestId: String, title: String, text: String) =
        post(REQUESTS, requestId, title, text, MainActivity.intent(context, deviceId))

    /** Yöneticiye: koruma kalktı, haber alınamıyor. */
    fun alert(deviceId: String, id: String, title: String, text: String) =
        post(ALERTS, id, title, text, MainActivity.intent(context, deviceId))

    /** Denetlenen kişiye: süre doldu, istek cevaplandı. */
    fun info(id: String, title: String, text: String) = post(INFO, id, title, text, MainActivity.intent(context))

    fun cancel(id: String) = manager.cancel(id, EVENT_ID)

    private fun post(channel: String, tag: String, title: String, text: String, intent: Intent) =
        manager.notify(tag, EVENT_ID, builder(channel, title, text, intent).setAutoCancel(true).build())

    private fun builder(channel: String, title: String, text: String, intent: Intent): Notification.Builder =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    intent.dataString.hashCode(),
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )

    private fun channel(id: String, name: String, importance: Int) = NotificationChannel(id, name, importance)

    companion object {
        const val STATUS_ID = 1
        private const val EVENT_ID = 2
        private const val STATUS = "durum"
        private const val REQUESTS = "istekler"
        private const val ALERTS = "uyarilar"
        private const val INFO = "bilgi"
    }
}
