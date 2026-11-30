package com.kuskurantakip.app.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.StatFs
import com.kuskurantakip.app.data.SurahInfo
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

object AudioDownloadManager {

    enum class NetworkType {
        WIFI_OR_UNMETERED,
        MOBILE_METERED,
        OFFLINE
    }

    data class DownloadStats(
        val downloadedCount: Int,
        val totalBytes: Long
    )

    data class ProgressState(
        val isDownloading: Boolean,
        val completedSurahs: Int,
        val totalSurahs: Int,
        val percent: Int,
        val remainingSeconds: Long = -1L,
        val errorMessage: String? = null
    ) {
        fun formattedEta(): String {
            if (remainingSeconds < 0L) return "Süre hesaplanıyor…"
            if (remainingSeconds < 60L) return "1 dakikadan az kaldı"
            val mins = ceil(remainingSeconds / 60.0).toLong().coerceAtLeast(1L)
            return "Tahmini ~$mins dk kaldı"
        }
    }

    interface Listener {
        fun onProgressChanged(state: ProgressState)
    }

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "audio-download-worker").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cancelRequested = AtomicBoolean(false)
    private val listeners = HashSet<Listener>()
    private val trLocale = Locale.forLanguageTag("tr-TR")

    @Volatile
    var currentState: ProgressState = ProgressState(false, 0, 0, 0)
        private set

    fun audioDir(context: Context): File {
        val base = context.applicationContext.getExternalFilesDir("audio")
            ?: File(context.applicationContext.filesDir, "audio")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun fileForSurah(context: Context, reciterId: Int, surahId: Int): File {
        return File(audioDir(context), "r${reciterId}_surah_$surahId.mp3")
    }

    fun isSurahDownloaded(context: Context, reciterId: Int, surahId: Int): Boolean {
        val f = fileForSurah(context, reciterId, surahId)
        return f.exists() && f.length() > 1024L
    }

    fun getStats(context: Context, reciterId: Int): DownloadStats {
        val dir = audioDir(context)
        val prefix = "r${reciterId}_surah_"
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith(prefix) && f.name.endsWith(".mp3") }
            ?: return DownloadStats(0, 0L)
        var count = 0
        var bytes = 0L
        for (f in files) {
            val len = f.length()
            if (len > 1024L) {
                count++
                bytes += len
            }
        }
        return DownloadStats(count, bytes)
    }

    fun getAllDownloadedBytes(context: Context): Long {
        val dir = audioDir(context)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".mp3") } ?: return 0L
        var bytes = 0L
        for (f in files) bytes += f.length()
        return bytes
    }

    fun getAvailableBytes(context: Context): Long {
        val dir = audioDir(context)
        val stat = StatFs(dir.absolutePath)
        return stat.availableBytes
    }

    fun getNetworkType(context: Context): NetworkType {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkType.OFFLINE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val net = cm.activeNetwork ?: return NetworkType.OFFLINE
            val caps = cm.getNetworkCapabilities(net) ?: return NetworkType.OFFLINE
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return NetworkType.OFFLINE
            }
            return if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            ) {
                NetworkType.MOBILE_METERED
            } else {
                NetworkType.WIFI_OR_UNMETERED
            }
        } else {
            @Suppress("DEPRECATION")
            val info = cm.activeNetworkInfo ?: return NetworkType.OFFLINE
            @Suppress("DEPRECATION")
            if (!info.isConnected) return NetworkType.OFFLINE
            @Suppress("DEPRECATION")
            return if (info.type == ConnectivityManager.TYPE_MOBILE) {
                NetworkType.MOBILE_METERED
            } else {
                NetworkType.WIFI_OR_UNMETERED
            }
        }
    }

    fun isOnline(context: Context): Boolean = getNetworkType(context) != NetworkType.OFFLINE

    fun requiredBytesForSurahs(context: Context, reciterId: Int, surahs: List<SurahInfo>): Long {
        val dir = audioDir(context)
        val prefix = "r${reciterId}_surah_"
        val existingNames = HashSet<String>(128)
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith(prefix) && f.name.endsWith(".mp3") && f.length() > 1024L) {
                existingNames.add(f.name)
            }
        }
        var sum = 0L
        for (s in surahs) {
            if (!existingNames.contains("r${reciterId}_surah_${s.id}.mp3")) {
                sum += s.audioSizeBytes.coerceAtLeast(0L)
            }
        }
        return sum
    }

    fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(trLocale, "%.2f GB", mb / 1024.0)
        } else if (mb >= 1.0) {
            String.format(trLocale, "%.1f MB", mb)
        } else {
            val kb = bytes / 1024.0
            String.format(trLocale, "%.0f KB", kb)
        }
    }

    fun addListener(listener: Listener) {
        synchronized(listeners) {
            listeners.add(listener)
        }
        listener.onProgressChanged(currentState)
    }

    fun removeListener(listener: Listener) {
        synchronized(listeners) {
            listeners.remove(listener)
        }
    }

    private fun notifyState(state: ProgressState) {
        currentState = state
        mainHandler.post {
            val copy = synchronized(listeners) { listeners.toList() }
            for (l in copy) {
                l.onProgressChanged(state)
            }
        }
    }

    fun cancelDownloads() {
        cancelRequested.set(true)
    }

    fun startDownload(context: Context, reciterId: Int, surahs: List<SurahInfo>) {
        if (currentState.isDownloading) return
        val appCtx = context.applicationContext
        cancelRequested.set(false)
        // Immediately mark downloading without blocking UI thread with 114 File.exists() calls
        notifyState(ProgressState(true, 0, surahs.size, 0, -1L))

        executor.execute {
            val dir = audioDir(appCtx)
            val existingNames = HashSet<String>(128)
            val prefix = "r${reciterId}_surah_"
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith(prefix) && f.name.endsWith(".mp3") && f.length() > 1024L) {
                    existingNames.add(f.name)
                }
            }
            val pending = surahs.filter { !existingNames.contains("r${reciterId}_surah_${it.id}.mp3") }
            if (pending.isEmpty()) {
                notifyState(ProgressState(false, surahs.size, surahs.size, 100, 0L))
                return@execute
            }

            val totalExpectedBytes = pending.sumOf { it.audioSizeBytes.coerceAtLeast(500_000L) }
            val totalCount = pending.size
            var completed = 0
            var completedBytes = 0L
            val startMs = System.currentTimeMillis()
            var lastUiPct = -1
            var lastUiEmitMs = 0L

            notifyState(ProgressState(true, 0, totalCount, 0, -1L))

            try {
                for (surah in pending) {
                    if (cancelRequested.get()) {
                        notifyState(ProgressState(false, completed, totalCount, (completed * 100) / totalCount, -1L))
                        return@execute
                    }
                    val target = File(dir, "r${reciterId}_surah_${surah.id}.mp3")
                    val part = File(dir, "r${reciterId}_surah_${surah.id}.mp3.part")
                    val fileBytes = downloadSingleFile(surah.audioUrl, part, surah.audioSizeBytes) { curFileBytes, fileFraction ->
                        val now = System.currentTimeMillis()
                        val soFar = completedBytes + curFileBytes
                        val overallPct = if (totalExpectedBytes > 0L) {
                            ((soFar * 100L) / totalExpectedBytes).toInt().coerceIn(0, 99)
                        } else {
                            (((completed + fileFraction) / totalCount) * 100f).toInt().coerceIn(0, 99)
                        }
                        if (overallPct != lastUiPct || now - lastUiEmitMs >= 1000L) {
                            lastUiPct = overallPct
                            lastUiEmitMs = now
                            val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.5)
                            val bytesPerSec = soFar / elapsedSec
                            val remBytes = (totalExpectedBytes - soFar).coerceAtLeast(0L)
                            val etaSec = if (bytesPerSec > 4096.0) (remBytes / bytesPerSec).toLong() else -1L
                            notifyState(ProgressState(true, completed, totalCount, overallPct, etaSec))
                        }
                    }
                    if (cancelRequested.get()) {
                        part.delete()
                        notifyState(ProgressState(false, completed, totalCount, (completed * 100) / totalCount, -1L))
                        return@execute
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    completed++
                    completedBytes += fileBytes
                    val now = System.currentTimeMillis()
                    val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.5)
                    val bytesPerSec = completedBytes / elapsedSec
                    val remBytes = (totalExpectedBytes - completedBytes).coerceAtLeast(0L)
                    val etaSec = if (bytesPerSec > 4096.0) (remBytes / bytesPerSec).toLong() else -1L
                    val pct = ((completed * 100) / totalCount).coerceIn(0, 100)
                    lastUiPct = pct
                    lastUiEmitMs = now
                    notifyState(ProgressState(true, completed, totalCount, pct, etaSec))
                }
                notifyState(ProgressState(false, totalCount, totalCount, 100, 0L))
            } catch (_: Exception) {
                notifyState(
                    ProgressState(
                        isDownloading = false,
                        completedSurahs = completed,
                        totalSurahs = totalCount,
                        percent = (completed * 100) / totalCount.coerceAtLeast(1),
                        remainingSeconds = -1L,
                        errorMessage = "İndirme kesildi. İnternet bağlantınızı kontrol edip tekrar deneyebilirsiniz."
                    )
                )
            }
        }
    }

    private fun downloadSingleFile(
        urlStr: String,
        dest: File,
        expectedBytes: Long,
        onProgress: (Long, Float) -> Unit
    ): Long {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "KusKuranTakip/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val totalLen = conn.contentLengthLong.takeIf { it > 0 } ?: expectedBytes.coerceAtLeast(1L)
            var downloaded = 0L
            var lastEmit = 0L
            conn.inputStream.use { input ->
                BufferedOutputStream(FileOutputStream(dest), 64 * 1024).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        if (cancelRequested.get()) return downloaded
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 650L) {
                            lastEmit = now
                            onProgress(downloaded, (downloaded.toFloat() / totalLen.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    out.flush()
                }
            }
            if (downloaded < 1024L) {
                dest.delete()
                throw IllegalStateException("Eksik ses dosyası")
            }
            return downloaded
        } finally {
            conn.disconnect()
        }
    }

    fun deleteAllDownloadsAsync(context: Context, onComplete: () -> Unit) {
        cancelDownloads()
        val appCtx = context.applicationContext
        executor.execute {
            val dir = audioDir(appCtx)
            dir.listFiles()?.forEach { it.delete() }
            notifyState(ProgressState(false, 0, 0, 0, -1L))
            mainHandler.post(onComplete)
        }
    }
}
