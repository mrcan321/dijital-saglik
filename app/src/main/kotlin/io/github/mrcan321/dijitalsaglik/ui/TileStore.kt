package io.github.mrcan321.dijitalsaglik.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.mrcan321.dijitalsaglik.BuildConfig
import io.github.mrcan321.dijitalsaglik.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class Tile(val zoom: Int, val x: Int, val y: Int)

/**
 * OpenStreetMap harita karoları. Kullanım koşulları gereği kendini tanıtır, karoları en az bir hafta
 * saklar, değişmediyse yeniden indirmez ve yalnızca ekranda görünen karoları ister:
 * https://operations.osmfoundation.org/policies/tiles/
 */
class TileStore(context: Context) {
    private val dir = File(context.cacheDir, "karo")
    private val memory = LruCache<Tile, ImageBitmap>(MEMORY_TILES)
    private val network = Semaphore(2)
    private var trimmed = false

    fun cached(tile: Tile): ImageBitmap? = memory.get(tile)

    /** @return karo; ne indirilebildiyse ne de saklıysa `null` */
    suspend fun load(tile: Tile): ImageBitmap? = memory.get(tile) ?: withContext(Dispatchers.IO) {
        trimOnce()
        val file = File(dir, "${tile.zoom}-${tile.x}-${tile.y}.png")
        val meta = File(dir, "${file.name}.txt")
        val saved = runCatching { meta.readLines() }.getOrDefault(emptyList())
        val freshUntil = saved.getOrNull(0)?.toLongOrNull() ?: 0
        if (!file.exists() || System.currentTimeMillis() >= freshUntil) {
            network.withPermit { runCatching { download(tile, file, meta, saved.getOrNull(1)) } }
                .onFailure { Log.w(TAG, "Harita karosu alınamadı: $tile", it) }
        }
        BitmapFactory.decodeFile(file.path)?.asImageBitmap()?.also { memory.put(tile, it) }
    }

    private fun download(tile: Tile, file: File, meta: File, etag: String?) {
        val address = BuildConfig.TILE_URL.replace("{z}", "${tile.zoom}").replace("{x}", "${tile.x}").replace("{y}", "${tile.y}")
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.setRequestProperty("User-Agent", "DijitalSaglik/${BuildConfig.VERSION_NAME} (Android)")
            if (file.exists() && !etag.isNullOrEmpty()) connection.setRequestProperty("If-None-Match", etag)
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> Unit
                HttpURLConnection.HTTP_OK -> {
                    dir.mkdirs()
                    val part = File.createTempFile("karo", null, dir)
                    part.outputStream().use { out -> connection.inputStream.use { it.copyTo(out) } }
                    if (!part.renameTo(file)) part.delete()
                }
                else -> error("HTTP $code")
            }
            val maxAge = Regex("max-age=(\\d+)").find(connection.getHeaderField("Cache-Control").orEmpty())
                ?.groupValues?.get(1)?.toLongOrNull() ?: 0
            val until = System.currentTimeMillis() + maxOf(maxAge * 1000, KEEP_MILLIS)
            meta.writeText("$until\n${connection.getHeaderField("ETag") ?: etag.orEmpty()}")
        } finally {
            connection.disconnect()
        }
    }

    @Synchronized
    private fun trimOnce() {
        if (trimmed) return
        trimmed = true
        val files = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        var total = 0L
        files.forEach {
            total += it.length()
            if (total > DISK_BYTES) it.delete()
        }
    }

    private companion object {
        const val MEMORY_TILES = 160
        const val DISK_BYTES = 60L * 1024 * 1024
        const val KEEP_MILLIS = 7 * 86_400_000L
        const val TIMEOUT_MILLIS = 15_000
    }
}
