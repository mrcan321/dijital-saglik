package io.github.mrcan321.dijitalsaglik.device

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Log
import io.github.mrcan321.dijitalsaglik.TAG

/**
 * Seçilen uygulamaların internetini keser. VPN gibi görünür ama hiçbir yere bağlanmaz: uygulamalar bu tünele
 * girer, tünel hiçbir şey taşımaz. Listede olmayan her şey (arama, SMS, sistem, bu uygulama) dışında kalır.
 */
class InternetCutService : VpnService() {
    private var tunnel: ParcelFileDescriptor? = null
    private var cutFor: Set<String> = emptySet()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        // Telefon açılırken servisi Android başlatır; o an kesinti sürüyor mu bilinmez, Supervisor birazdan söyler.
        wanted?.let(::cut)
        return START_NOT_STICKY
    }

    private fun cut(packages: Set<String>) {
        if (tunnel != null && packages == cutFor) return
        if (prepare(this) != null) {
            Log.w(TAG, "İnternet kesilemedi: VPN yetkisi yok")
            return
        }
        // Tünelde IPv4 hiç olmadığı için Android o bağlantıları hemen reddeder; IPv6 tünele girip kaybolur.
        val builder = Builder().setSession("İnternet durduruldu").addAddress("fd00:d5::1", 128).addRoute("::", 0)
        val added = packages.count {
            try {
                builder.addAllowedApplication(it)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
        // Hiç uygulama eklenmezse tünele telefondaki HER ŞEY girerdi.
        val next = if (added == 0) null else builder.establish()
        if (added > 0 && next == null) {
            Log.w(TAG, "İnternet kesilemedi: tünel kurulamadı")
            return
        }
        tunnel?.close()
        tunnel = next
        cutFor = packages
    }

    override fun onRevoke() {
        close()
        super.onRevoke()
    }

    override fun onDestroy() {
        close()
        super.onDestroy()
    }

    private fun close() {
        tunnel?.close()
        tunnel = null
        if (instance === this) instance = null
    }

    companion object {
        @Volatile
        private var instance: InternetCutService? = null

        @Volatile
        private var wanted: Set<String>? = null

        val isCutting: Boolean get() = instance?.tunnel != null

        /** @param packages interneti kesilecek uygulamalar, `null` ise internet açılır */
        fun update(context: Context, packages: Set<String>?) {
            wanted = packages
            val running = instance
            when {
                packages == null -> running?.run {
                    close()
                    stopSelf()
                }
                running != null -> running.cut(packages)
                else -> context.startService(Intent(context, InternetCutService::class.java))
            }
        }
    }
}
