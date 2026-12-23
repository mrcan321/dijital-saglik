package io.github.mrcan321.dijitalsaglik

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.mrcan321.dijitalsaglik.device.RingStopReceiver
import io.github.mrcan321.dijitalsaglik.ui.DeviceTab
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
                channel(MESSAGES, "Mesajlar", NotificationManager.IMPORTANCE_HIGH),
                channel(WARNING, "Süre bitmeden uyarı", NotificationManager.IMPORTANCE_HIGH).silent(vibrate = false),
                channel(LAST_WARNING, "Son dakika uyarısı", NotificationManager.IMPORTANCE_HIGH).silent(vibrate = true),
                channel(RING, "Telefonu çaldırma", NotificationManager.IMPORTANCE_HIGH).silent(vibrate = false),
                channel(PLACES, "Yer bildirimleri", NotificationManager.IMPORTANCE_DEFAULT),
                channel(DIGEST, "Haftalık özet", NotificationManager.IMPORTANCE_DEFAULT),
                // Ses açıksa alarmı uygulama çalar; kapalıysa çağrı "Koruma uyarıları" kanalından gelir.
                channel(SOS, "Acil durum", NotificationManager.IMPORTANCE_HIGH).silent(vibrate = false),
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
        post(REQUESTS, requestId, title, text, MainActivity.intent(context, deviceId, DeviceTab.REQUESTS))

    /** Yöneticiye: koruma kalktı, haber alınamıyor. */
    fun alert(deviceId: String, id: String, title: String, text: String) =
        post(ALERTS, id, title, text, MainActivity.intent(context, deviceId))

    /** Yöneticiye: telefon bir yere geldi veya ayrıldı. */
    fun place(deviceId: String, id: String, title: String, text: String) =
        post(PLACES, id, title, text, MainActivity.mapIntent(context, deviceId))

    /** Yöneticiye: acil durum düğmesine basıldı. */
    fun sos(deviceId: String, id: String, title: String, text: String, withSound: Boolean) {
        val stop = PendingIntent.getBroadcast(context, 0, Intent(context, SosStopReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = builder(if (withSound) SOS else ALERTS, title, text, MainActivity.mapIntent(context, deviceId))
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
        if (withSound) notification.setDeleteIntent(stop).addAction(Notification.Action.Builder(null, "Sustur", stop).build())
        manager.notify(id, EVENT_ID, notification.build())
    }

    /** Denetlenen kişiye: süre doldu, istek cevaplandı. */
    fun info(id: String, title: String, text: String) = post(INFO, id, title, text, MainActivity.intent(context))

    /** @param deviceId yöneticide özeti gösterilen telefon, kişinin kendi özetinde `null` */
    fun digest(deviceId: String?, title: String, text: String) = post(
        DIGEST, "ozet-${deviceId ?: "kendi"}", title, text,
        if (deviceId == null) MainActivity.activityIntent(context) else MainActivity.intent(context, deviceId, DeviceTab.USAGE),
    )

    /** @param deviceId yöneticide mesajın geldiği telefon, denetlenen telefonda `null` */
    fun message(deviceId: String?, sender: String, text: String) =
        post(MESSAGES, messageTag(deviceId), sender, text, MainActivity.messagesIntent(context, deviceId))

    fun cancelMessages(deviceId: String?) = cancel(messageTag(deviceId))

    private fun messageTag(deviceId: String?) = "mesaj-${deviceId ?: "yonetici"}"

    /** Süre bitmek üzere. Yeni uyarı aynı işin eskisinin yerine geçer. */
    fun warning(id: String, title: String, text: String, last: Boolean) {
        val notification = builder(if (last) LAST_WARNING else WARNING, title, text, MainActivity.intent(context))
            .setAutoCancel(true)
            .setTimeoutAfter(WARNING_VISIBLE_MILLIS)
        cancel(id)
        manager.notify(id, EVENT_ID, notification.build())
    }

    /** Kilide geri sayım. */
    fun countdown(id: String, title: String, text: String, endsAtMillis: Long) = manager.notify(
        id,
        EVENT_ID,
        builder(LAST_WARNING, title, text, MainActivity.intent(context))
            .setWhen(endsAtMillis)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setTimeoutAfter((endsAtMillis - System.currentTimeMillis()).coerceAtLeast(1))
            .build(),
    )

    fun ringing(managerName: String) {
        val stop = PendingIntent.getBroadcast(
            context, 0, Intent(context, RingStopReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            RING,
            EVENT_ID,
            builder(RING, "$managerName telefonunu arıyor", "Susturmak için dokun.", MainActivity.intent(context))
                .setContentIntent(stop)
                .setDeleteIntent(stop)
                .setCategory(Notification.CATEGORY_ALARM)
                .addAction(Notification.Action.Builder(null, "Sustur", stop).build())
                .build(),
        )
    }

    fun stopRinging() = cancel(RING)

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

    private fun NotificationChannel.silent(vibrate: Boolean) = apply {
        setSound(null, null)
        enableVibration(vibrate)
    }

    companion object {
        const val STATUS_ID = 1
        private const val EVENT_ID = 2
        private const val STATUS = "durum"
        private const val REQUESTS = "istekler"
        private const val ALERTS = "uyarilar"
        private const val INFO = "bilgi"
        private const val MESSAGES = "mesajlar"
        private const val WARNING = "sure-uyarisi"
        private const val LAST_WARNING = "son-uyari"
        private const val RING = "caldirma"
        private const val PLACES = "yerler"
        private const val DIGEST = "haftalik-ozet"
        private const val SOS = "acil-durum"
        private const val WARNING_VISIBLE_MILLIS = 60_000L
    }
}
