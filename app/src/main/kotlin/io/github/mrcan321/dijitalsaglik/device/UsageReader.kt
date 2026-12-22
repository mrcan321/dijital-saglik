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

    val hasAccess: Boolean
        get() {
            val mode = context.getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            return mode == AppOpsManager.MODE_ALLOWED ||
                (mode == AppOpsManager.MODE_DEFAULT &&
                    context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED)
        }

    /**
     * Kayıtları [now] anına kadar okur. Genelde yalnızca yeni olayları alır; arada bir baştan okuyarak
     * sonradan yazılmış olayları da yakalar.
     */
    fun sync(dayStart: Long, now: Long, homePackages: Set<String>): UsageTracker {
        val from = dayStart - LOOKBACK_MILLIS
        if (now - lastFullRead > FULL_READ_EVERY_MILLIS || from < trackedFrom || now < readUntil) {
            tracker = UsageTracker(homePackages)
            readUntil = from
            trackedFrom = from
            lastFullRead = now
        }
        val events = manager.queryEvents(readUntil, now) ?: return tracker
        // Ekran kilidi olmayan telefonda "kilit açıldı" olayı gelmez, ekranın yanması sayılır.
        val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
        val unlock = if (secure) UsageEvents.Event.KEYGUARD_HIDDEN else UsageEvents.Event.SCREEN_INTERACTIVE
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            val type = if (event.eventType == unlock) UsageEventType.UNLOCKED else typeOf(event.eventType) ?: continue
            tracker.add(UsageEvent(event.timeStamp, type, event.packageName, event.className))
        }
        readUntil = now
        tracker.forgetBefore(from)
        return tracker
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
    }
}
