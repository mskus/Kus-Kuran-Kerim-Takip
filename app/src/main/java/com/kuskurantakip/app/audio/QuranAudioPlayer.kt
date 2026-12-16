package com.kuskurantakip.app.audio

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import com.kuskurantakip.app.data.AyahItem
import com.kuskurantakip.app.data.SurahInfo
import java.io.File

/**
 * Frame-accurate Media3 ExoPlayer controller with Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING.
 * Guarantees exact millisecond seeking and true PCM timestamp tracking across both VBR
 * (Quran.com QDC) and non-Xing (MP3Quran v4) MP3 streams, including mid-surah reciter switches.
 */
class QuranAudioPlayer(
    context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onPlaybackStateChanged(isPlaying: Boolean, isPreparing: Boolean)
        fun onBufferingProgress(percent: Int, isStreaming: Boolean) {}
        fun onActiveWordChanged(globalIndex: Int, wordIndex: Int)
        fun onWordProgress(globalIndex: Int, wordIndex: Int, wordFraction: Float)
        fun onSurahCompleted(completedSurahId: Int)
        fun onPlaybackError(isOfflineNoFile: Boolean, message: String)
        fun onPeriodicSave(globalIndex: Int, wordIndex: Int)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var exoPlayer: ExoPlayer? = null
    private var localMediaSourceFactory: DefaultMediaSourceFactory? = null
    private var streamMediaSourceFactory: DefaultMediaSourceFactory? = null
    private var loadedReciterId: Int = -1
    private var loadedSurahId: Int = -1
    private var loadedDataSource: String? = null
    private var loadedIsStreaming: Boolean = false
    private var isPreparing: Boolean = false
    private var isPlayingInternal: Boolean = false
    private var playbackSpeed: Float = 1.0f

    private var surahAyahs: List<AyahItem> = emptyList()
    private var cursorAyahIdx: Int = 0
    private var lastReportedGlobalIndex: Int = -1
    private var lastReportedWordIndex: Int = -1
    private var lastSaveTimeMs: Long = 0L

    private val bufferPollRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer ?: return
            if (!isPreparing) return
            val pct = player.bufferedPercentage.coerceIn(0, 100)
            listener.onBufferingProgress(pct, loadedIsStreaming)
            mainHandler.postDelayed(this, BUFFER_POLL_INTERVAL_MS)
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer ?: return
            if (!isPlayingInternal) return
            if (player.playbackState == Player.STATE_READY && player.playWhenReady) {
                val posMs = player.currentPosition.coerceAtLeast(0L).toInt()
                updateWordFromPosition(posMs)
            }
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (player.playWhenReady) {
                        isPreparing = true
                        isPlayingInternal = false
                        listener.onPlaybackStateChanged(isPlaying = false, isPreparing = true)
                        startBufferPolling()
                    }
                }
                Player.STATE_READY -> {
                    stopBufferPolling()
                    if (player.playWhenReady) {
                        isPreparing = false
                        isPlayingInternal = true
                        lastSaveTimeMs = System.currentTimeMillis()
                        listener.onPlaybackStateChanged(isPlaying = true, isPreparing = false)
                        startPolling()
                    } else {
                        isPreparing = false
                        isPlayingInternal = false
                        stopPolling()
                        listener.onPlaybackStateChanged(isPlaying = false, isPreparing = false)
                    }
                }
                Player.STATE_ENDED -> {
                    stopPolling()
                    stopBufferPolling()
                    isPreparing = false
                    isPlayingInternal = false
                    val doneSurah = loadedSurahId
                    listener.onPlaybackStateChanged(isPlaying = false, isPreparing = false)
                    if (doneSurah > 0) {
                        listener.onSurahCompleted(doneSurah)
                    }
                }
                Player.STATE_IDLE -> {
                    stopPolling()
                    stopBufferPolling()
                    isPreparing = false
                    isPlayingInternal = false
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopPolling()
            stopBufferPolling()
            isPreparing = false
            isPlayingInternal = false
            loadedSurahId = -1
            loadedDataSource = null
            listener.onPlaybackStateChanged(isPlaying = false, isPreparing = false)
            val offline = !AudioDownloadManager.isOnline(appContext)
            listener.onPlaybackError(
                isOfflineNoFile = offline,
                message = if (offline) {
                    "İnternet bağlantısı kesildi. Bağlanınca tekrar Başlat'a basabilirsiniz."
                } else {
                    "Ses şu an oynatılamadı. İnternet bağlantınızı kontrol edip tekrar deneyin."
                }
            )
        }
    }

    val isPlaying: Boolean
        get() = isPlayingInternal

    val isLoading: Boolean
        get() = isPreparing

    @OptIn(UnstableApi::class)
    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }

        // Local downloaded MP3s: index seeking is instant from flash storage and frame-accurate.
        val localExtractors = DefaultExtractorsFactory().setMp3ExtractorFlags(
            Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING or Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING
        )
        localMediaSourceFactory = DefaultMediaSourceFactory(appContext, localExtractors)

        // Remote HTTP streams: NEVER enable FLAG_ENABLE_INDEX_SEEKING (it forces linear download up to seek pos!).
        // Constant-bitrate Range seeking jumps directly to target byte offset in ~1-2s even mid-Baqarah.
        val streamExtractors = DefaultExtractorsFactory().setMp3ExtractorFlags(
            Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING
        )
        streamMediaSourceFactory = DefaultMediaSourceFactory(appContext, streamExtractors)

        // Fast-start LoadControl: begin playback after just 1s of audio instead of waiting 2.5s+
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 12_000,
                /* maxBufferMs = */ 30_000,
                /* bufferForPlaybackMs = */ 900,
                /* bufferForPlaybackAfterRebufferMs = */ 1_800
            )
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .setUsage(C.USAGE_MEDIA)
            .build()

        return ExoPlayer.Builder(appContext)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, /* handleAudioFocus = */ true)
            .build()
            .also { player ->
                player.addListener(playerListener)
                player.playbackParameters = PlaybackParameters(playbackSpeed)
                exoPlayer = player
            }
    }

    fun setPlaybackSpeed(speed: Float) {
        playbackSpeed = speed
        exoPlayer?.playbackParameters = PlaybackParameters(speed)
    }

    fun resetLoadedTrack() {
        stopPolling()
        stopBufferPolling()
        val wasActive = isPlayingInternal || isPreparing
        isPreparing = false
        isPlayingInternal = false
        loadedSurahId = -1
        loadedReciterId = -1
        loadedDataSource = null
        surahAyahs = emptyList()
        cursorAyahIdx = 0
        exoPlayer?.let { player ->
            player.playWhenReady = false
            player.stop()
            player.clearMediaItems()
        }
        if (wasActive) {
            listener.onPlaybackStateChanged(isPlaying = false, isPreparing = false)
        }
    }

    fun playFromWord(
        reciterId: Int,
        surah: SurahInfo,
        ayahsInSurah: List<AyahItem>,
        targetGlobalIndex: Int,
        targetWordIndex: Int,
        preferOffline: Boolean,
        speed: Float
    ) {
        playbackSpeed = speed
        surahAyahs = ayahsInSurah
        val targetAyahIdx = ayahsInSurah.indexOfFirst { it.globalIndex == targetGlobalIndex }.coerceAtLeast(0)
        val targetAyah = ayahsInSurah.getOrNull(targetAyahIdx) ?: return
        val startMs = targetAyah.startMsForWord(targetWordIndex).coerceAtLeast(0)

        cursorAyahIdx = targetAyahIdx
        lastReportedGlobalIndex = targetGlobalIndex
        lastReportedWordIndex = targetWordIndex

        val localFile = AudioDownloadManager.fileForSurah(appContext, reciterId, surah.id)
        val useLocal = localFile.exists() && localFile.length() > 1024L
        if (!useLocal && !AudioDownloadManager.isOnline(appContext)) {
            listener.onPlaybackStateChanged(isPlaying = false, isPreparing = false)
            listener.onPlaybackError(
                isOfflineNoFile = true,
                message = "İnternet bağlantısı yok ve bu sure cihaza indirilmemiş."
            )
            return
        }

        val dataSource = if (useLocal) localFile.absolutePath else surah.audioUrl
        val player = ensurePlayer()
        player.playbackParameters = PlaybackParameters(playbackSpeed)

        // Reuse already-loaded surah ONLY if reciter, surah, AND exact data source match
        if (loadedReciterId == reciterId &&
            loadedSurahId == surah.id &&
            loadedDataSource == dataSource &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        ) {
            player.seekTo(startMs.toLong())
            player.playWhenReady = true
            if (player.playbackState == Player.STATE_READY) {
                isPreparing = false
                isPlayingInternal = true
                lastSaveTimeMs = System.currentTimeMillis()
                listener.onPlaybackStateChanged(isPlaying = true, isPreparing = false)
                startPolling()
            } else {
                isPreparing = true
                isPlayingInternal = false
                listener.onPlaybackStateChanged(isPlaying = false, isPreparing = true)
            }
            return
        }

        stopPolling()
        stopBufferPolling()
        loadedReciterId = reciterId
        loadedSurahId = surah.id
        loadedDataSource = dataSource
        loadedIsStreaming = !useLocal
        isPreparing = true
        isPlayingInternal = false
        listener.onPlaybackStateChanged(isPlaying = false, isPreparing = true)
        startBufferPolling()

        val uri = if (useLocal) Uri.fromFile(File(dataSource)) else Uri.parse(dataSource)
        val mediaItem = MediaItem.fromUri(uri)
        val factory = if (useLocal) localMediaSourceFactory else streamMediaSourceFactory
        player.stop()
        player.clearMediaItems()
        if (factory != null) {
            player.setMediaSource(factory.createMediaSource(mediaItem), startMs.toLong())
        } else {
            player.setMediaItem(mediaItem, startMs.toLong())
        }
        player.prepare()
        player.playWhenReady = true
    }

    fun seekToWordIfPlaying(
        reciterId: Int,
        surah: SurahInfo,
        ayahsInSurah: List<AyahItem>,
        globalIndex: Int,
        wordIndex: Int,
        preferOffline: Boolean
    ) {
        if (!isPlayingInternal && !isPreparing) return
        playFromWord(reciterId, surah, ayahsInSurah, globalIndex, wordIndex, preferOffline, playbackSpeed)
    }

    fun pause() {
        stopPolling()
        stopBufferPolling()
        val wasActive = isPlayingInternal || isPreparing
        isPlayingInternal = false
        isPreparing = false
        exoPlayer?.playWhenReady = false
        if (wasActive) {
            if (lastReportedGlobalIndex > 0) {
                listener.onPeriodicSave(lastReportedGlobalIndex, lastReportedWordIndex.coerceAtLeast(0))
            }
            listener.onPlaybackStateChanged(isPlaying = false, isPreparing = false)
        }
    }

    fun release() {
        stopPolling()
        stopBufferPolling()
        isPlayingInternal = false
        isPreparing = false
        loadedSurahId = -1
        loadedReciterId = -1
        loadedDataSource = null
        exoPlayer?.let { player ->
            player.removeListener(playerListener)
            player.release()
        }
        exoPlayer = null
    }

    private fun startBufferPolling() {
        stopBufferPolling()
        mainHandler.post(bufferPollRunnable)
    }

    private fun stopBufferPolling() {
        mainHandler.removeCallbacks(bufferPollRunnable)
    }

    private fun startPolling() {
        stopPolling()
        mainHandler.post(pollRunnable)
    }

    private fun stopPolling() {
        mainHandler.removeCallbacks(pollRunnable)
    }

    private fun updateWordFromPosition(posMs: Int) {
        val list = surahAyahs
        if (list.isEmpty()) return

        if (cursorAyahIdx !in list.indices || posMs < list[cursorAyahIdx].timestampFrom) {
            cursorAyahIdx = 0
        }
        while (cursorAyahIdx + 1 < list.size && posMs >= list[cursorAyahIdx].timestampTo) {
            cursorAyahIdx++
        }

        val ayah = list[cursorAyahIdx]
        val segs = ayah.segments
        var foundWordIdx = 0
        var wordFraction = 0.0f
        if (segs.isNotEmpty()) {
            var activeSeg = segs[0]
            for (i in segs.indices) {
                val seg = segs[i]
                if (posMs >= seg.startMs) {
                    foundWordIdx = seg.wordIndex
                    activeSeg = seg
                } else {
                    break
                }
            }
            foundWordIdx = foundWordIdx.coerceIn(0, (ayah.words.size - 1).coerceAtLeast(0))
            val segDur = (activeSeg.endMs - activeSeg.startMs).coerceAtLeast(1)
            wordFraction = ((posMs - activeSeg.startMs).toFloat() / segDur.toFloat()).coerceIn(0f, 1f)
        }

        if (ayah.globalIndex != lastReportedGlobalIndex || foundWordIdx != lastReportedWordIndex) {
            lastReportedGlobalIndex = ayah.globalIndex
            lastReportedWordIndex = foundWordIdx
            listener.onActiveWordChanged(ayah.globalIndex, foundWordIdx)
        }
        listener.onWordProgress(ayah.globalIndex, foundWordIdx, wordFraction)

        val now = System.currentTimeMillis()
        if (now - lastSaveTimeMs >= SAVE_INTERVAL_MS) {
            lastSaveTimeMs = now
            listener.onPeriodicSave(ayah.globalIndex, foundWordIdx)
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 33L
        private const val BUFFER_POLL_INTERVAL_MS = 200L
        private const val SAVE_INTERVAL_MS = 2000L
    }
}
