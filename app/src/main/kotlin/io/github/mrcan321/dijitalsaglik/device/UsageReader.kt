package io.github.mrcan321.dijitalsaglik.device

import android.Manifest
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import io.github.mrcan321.dijitalsaglik.core.UsageEvent
import io.github.mrcan321.dijitalsaglik.core.UsageEventType
import io.github.mrcan321.dijitalsaglik.core.UsageTracker

/** Android'in kullanım kayıtlarını [UsageTracker]'a aktarır. Tek iş parçacığından çağrılmalıdır. */
class UsageReader(private val context: Context) {
    private val manager = context.getSystemService(UsageStatsManager::class.java)
    private var tracker = UsageTracker()
    private var readUntil = 0L
    private var lastFullRead = 0L
    private var trackedFrom = Long.MAX_VALUE

    /** Son okunan [LATE_MILLIS] içindeki olaylar; aralarına sonradan yazılan olursa fark edilir. */
    private var recent = emptyList<UsageEvent>()

    val hasAccess: Boolean
        get() {
            val mode = context.getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            return mode == AppOpsManager.MODE_ALLOWED ||
                (mode == AppOpsManager.MODE_DEFAULT &&
                    context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED)
        }

    /**
     * Kayıtları [now] anına kadar okur, genelde yalnızca yeni olayları işler. Android bir olayı biraz geç yazabilir
     * veya telefonun saatinden 2 saniyeye kadar eski bir zamanla yazabilir. Böyle bir olay görülürse kayıtlar
     * baştan okunur; yoksa kapanan uygulama önde, açılan uygulama kapalı sanılırdı.
     */
    fun sync(dayStart: Long, now: Long, homePackages: Set<String>): UsageTracker {
        val from = dayStart - LOOKBACK_MILLIS
        if (now - lastFullRead <= FULL_READ_EVERY_MILLIS && from >= trackedFrom && now >= readUntil) {
            val events = read(readUntil - LATE_MILLIS, now) ?: return tracker
            val (seen, new) = events.partition { it.timeMillis < readUntil }
            if (seen == recent) {
                new.forEach(tracker::add)
                finish(events, from, now)
                return tracker
            }
        }
        val events = read(from, now) ?: return tracker
        tracker = UsageTracker(homePackages)
        trackedFrom = from
        lastFullRead = now
        events.forEach(tracker::add)
        finish(events, from, now)
        return tracker
    }

    private fun finish(events: List<UsageEvent>, from: Long, now: Long) {
        recent = events.filter { it.timeMillis >= now - LATE_MILLIS }
        readUntil = now
        tracker.forgetBefore(from)
    }

    private fun read(from: Long, until: Long): List<UsageEvent>? {
        val events = manager.queryEvents(from, until) ?: return null
        // Ekran kilidi olmayan telefonda "kilit açıldı" olayı gelmez, ekranın yanması sayılır.
        val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
        val unlock = if (secure) UsageEvents.Event.KEYGUARD_HIDDEN else UsageEvents.Event.SCREEN_INTERACTIVE
        val event = UsageEvents.Event()
        return buildList {
            while (events.getNextEvent(event)) {
                val type = if (event.eventType == unlock) UsageEventType.UNLOCKED else typeOf(event.eventType) ?: continue
                add(UsageEvent(event.timeStamp, type, event.packageName, event.className))
            }
        }
    }

    private fun typeOf(eventType: Int): UsageEventType? = when (eventType) {
        UsageEvents.Event.ACTIVITY_RESUMED -> UsageEventType.RESUMED
        UsageEvents.Event.ACTIVITY_PAUSED -> UsageEventType.PAUSED
        UsageEvents.Event.ACTIVITY_STOPPED -> UsageEventType.STOPPED
        UsageEvents.Event.SCREEN_NON_INTERACTIVE -> UsageEventType.SCREEN_OFF
        UsageEvents.Event.DEVICE_SHUTDOWN -> UsageEventType.SHUTDOWN
        UsageEvents.Event.DEVICE_STARTUP -> UsageEventType.STARTUP
        else -> null
    }

    private companion object {
        /** Gün başlarken zaten açık olan uygulamayı görebilmek için biraz geriden okunur. */
        const val LOOKBACK_MILLIS = 12 * 60 * 60_000L
        const val FULL_READ_EVERY_MILLIS = 10 * 60_000L
        const val LATE_MILLIS = 30_000L
    }
}
