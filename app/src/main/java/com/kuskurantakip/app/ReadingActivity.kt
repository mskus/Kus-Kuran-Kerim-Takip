package com.kuskurantakip.app

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kuskurantakip.app.audio.AudioDownloadManager
import com.kuskurantakip.app.audio.QuranAudioPlayer
import com.kuskurantakip.app.data.AppPrefs
import com.kuskurantakip.app.data.AyahItem
import com.kuskurantakip.app.data.LocaleHelper
import com.kuskurantakip.app.data.QuranDatabase
import com.kuskurantakip.app.data.ReadingRow
import com.kuskurantakip.app.data.SurahInfo
import com.kuskurantakip.app.data.TurkishSurahNames
import com.kuskurantakip.app.databinding.ActivityReadingBinding
import com.kuskurantakip.app.ui.AyahReadingAdapter
import java.util.concurrent.Executors

class ReadingActivity : AppCompatActivity(), QuranAudioPlayer.Listener, AudioDownloadManager.Listener {

    private lateinit var binding: ActivityReadingBinding
    private lateinit var prefs: AppPrefs
    private lateinit var db: QuranDatabase
    private lateinit var adapter: AyahReadingAdapter
    private lateinit var audioPlayer: QuranAudioPlayer

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideVolumeHintRunnable = Runnable {
        if (::binding.isInitialized) binding.layoutVolumeHint.visibility = View.GONE
    }
    private val arrowInterpolator = DecelerateInterpolator()
    private val scrollInterpolator = DecelerateInterpolator()

    private var currentJuzNumber: Int = 1
    private var activeGlobalIndex: Int = 1
    private var activeWordIndex: Int = 0
    private var activeWordFraction: Float = 0.5f
    private var lastPointerLineY: Float = -1f

    private var loadedViewMode: Int = -1
    private var loadedShowMeal: Boolean = false
    private var loadedMealFontSizeLevel: Int = -1
    private var loadedMealSourceId: Int = -1
    private var loadedFontFamily: Int = -1
    private var loadedFontSizeLevel: Int = -1
    private var loadedReciterId: Int = -1

    private var juzAyahs: List<AyahItem> = emptyList()
    private var ayahsBySurah: Map<Int, List<AyahItem>> = emptyMap()
    private var surahMap: Map<Int, SurahInfo> = emptyMap()
    private var surahOrderInJuz: List<Int> = emptyList()

    private var manualScrollPauseUntilMs: Long = 0L
    private var pointerInitialized: Boolean = false
    private var lastAutoScrolledLineY: Float = -1f
    private var isLoadingJuz: Boolean = false
    private var pendingAutoPlayAfterLoad: Boolean = false
    private var loadGeneration: Int = 0
    private var lastProgressQuant: Int = -1
    private var lastProgressGlobal: Int = -1
    private var lastProgressWord: Int = -1
    private var promoDismissedForJuz: Int = -1
    private var appliedLangTag: String = ""

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReadingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPrefs(this)
        appliedLangTag = prefs.appLanguageTag
        db = QuranDatabase.getInstance(this)
        audioPlayer = QuranAudioPlayer(this, this)

        currentJuzNumber = intent.getIntExtra(EXTRA_JUZ_NUMBER, 1).coerceIn(1, 30)
        activeGlobalIndex = intent.getIntExtra(EXTRA_GLOBAL_INDEX, 1).coerceIn(1, 6236)
        activeWordIndex = intent.getIntExtra(EXTRA_WORD_INDEX, 0).coerceAtLeast(0)

        setupViews()
        loadJuz(currentJuzNumber, activeGlobalIndex, activeWordIndex, autoPlay = false)
    }

    private fun setupViews() {
        binding.btnBack.setOnClickListener {
            finish()
        }
        binding.btnDownload.setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java).apply {
                putExtra(SettingsActivity.EXTRA_FOCUS_DOWNLOADS, true)
            }
            startActivity(intent)
        }
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.layoutBottomDownloadBar.setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java).apply {
                putExtra(SettingsActivity.EXTRA_FOCUS_DOWNLOADS, true)
            }
            startActivity(intent)
        }
        binding.layoutVolumeHint.setOnClickListener {
            binding.layoutVolumeHint.visibility = View.GONE
        }
        binding.layoutErrorBanner.setOnClickListener {
            hideErrorBanner()
        }
        binding.btnDownloadPromoClose.setOnClickListener {
            promoDismissedForJuz = currentJuzNumber
            binding.layoutDownloadPromo.visibility = View.GONE
        }
        binding.btnDownloadPromoAction.setOnClickListener {
            binding.layoutDownloadPromo.visibility = View.GONE
            val surahs = surahMap.values.sortedBy { it.id }
            if (surahs.isNotEmpty()) {
                AudioDownloadManager.startDownload(this, prefs.reciterId, surahs)
            } else {
                val intent = Intent(this, SettingsActivity::class.java).apply {
                    putExtra(SettingsActivity.EXTRA_FOCUS_DOWNLOADS, true)
                }
                startActivity(intent)
            }
        }
        binding.btnPlayStop.setOnClickListener {
            hideErrorBanner()
            if (audioPlayer.isPlaying || audioPlayer.isLoading || pendingAutoPlayAfterLoad) {
                pendingAutoPlayAfterLoad = false
                audioPlayer.pause()
                onPlaybackStateChanged(isPlaying = false, isPreparing = false)
            } else {
                checkAndWarnLowVolume()
                startPlaybackFromActiveWord()
            }
        }

        adapter = AyahReadingAdapter { ayah, wordIdx ->
            onUserTappedWord(ayah, wordIdx)
        }

        binding.rvAyahs.setHasFixedSize(true)
        binding.rvAyahs.setItemViewCacheSize(4)
        binding.rvAyahs.layoutManager = LinearLayoutManager(this)
        binding.rvAyahs.adapter = adapter
        binding.rvAyahs.itemAnimator = null

        binding.rvAyahs.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    manualScrollPauseUntilMs = System.currentTimeMillis() + MANUAL_SCROLL_PAUSE_MS
                }
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                repositionPointer(animate = false)
                updateHeaderFromVisibleScroll()
            }
        })
    }

    override fun onStart() {
        super.onStart()
        AudioDownloadManager.addListener(this)
    }

    override fun onStop() {
        super.onStop()
        AudioDownloadManager.removeListener(this)
    }

    override fun onProgressChanged(state: AudioDownloadManager.ProgressState) {
        if (isFinishing || isDestroyed) return
        if (state.isDownloading) {
            binding.layoutDownloadPromo.visibility = View.GONE
            binding.btnPlayStop.visibility = View.GONE
            binding.layoutBottomDownloadBar.visibility = View.VISIBLE
            binding.pbBottomDownload.progress = state.percent
            binding.tvBottomDownloadLabel.text = getString(R.string.reading_downloading_short, state.percent, state.formattedEta())
        } else {
            binding.layoutBottomDownloadBar.visibility = View.GONE
            binding.btnPlayStop.visibility = View.VISIBLE
            refreshDownloadPromo()
        }
    }

    override fun onResume() {
        super.onResume()
        if (appliedLangTag != prefs.appLanguageTag) {
            recreate()
            return
        }
        val visualChanged = loadedFontFamily != -1 && (
            loadedViewMode != prefs.viewMode ||
                loadedShowMeal != prefs.showTurkishMeal ||
                loadedMealFontSizeLevel != prefs.mealFontSizeLevel ||
                loadedMealSourceId != prefs.mealSourceId ||
                loadedFontFamily != prefs.fontFamily ||
                loadedFontSizeLevel != prefs.fontSizeLevel
            )
        val reciterChanged = loadedReciterId != -1 && loadedReciterId != prefs.reciterId
        if (visualChanged) {
            if (reciterChanged) {
                audioPlayer.resetLoadedTrack()
            }
            loadJuz(currentJuzNumber, activeGlobalIndex, activeWordIndex, autoPlay = false)
        } else if (reciterChanged) {
            // Fast path: only reciter changed — swap audio URLs & timings off UI thread WITHOUT re-laying out Mushaf pages!
            reloadReciterTimingsOnly()
        }
        audioPlayer.setPlaybackSpeed(prefs.playbackSpeed())
    }

    private fun reloadReciterTimingsOnly() {
        val gen = ++loadGeneration
        isLoadingJuz = true
        pendingAutoPlayAfterLoad = false
        audioPlayer.resetLoadedTrack()
        juzAyahs = emptyList()
        ayahsBySurah = emptyMap()
        surahMap = emptyMap()
        surahOrderInJuz = emptyList()

        val juzNumber = currentJuzNumber
        val reciterId = prefs.reciterId
        val mealSourceId = prefs.mealSourceId
        loadedReciterId = reciterId

        ioExecutor.execute {
            val ayahs = db.getAyahsForJuz(juzNumber, reciterId, mealSourceId)
            val surahs = db.getSurahsInJuz(juzNumber, reciterId).associateBy { it.id }
            val bySurah = LinkedHashMap<Int, ArrayList<AyahItem>>()
            for (ayah in ayahs) {
                bySurah.getOrPut(ayah.surahId) { ArrayList() }.add(ayah)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || gen != loadGeneration) return@runOnUiThread
                isLoadingJuz = false
                juzAyahs = ayahs
                ayahsBySurah = bySurah
                surahMap = surahs
                surahOrderInJuz = bySurah.keys.toList()
                refreshDownloadPromo()
                val shouldAutoPlay = pendingAutoPlayAfterLoad
                pendingAutoPlayAfterLoad = false
                if (shouldAutoPlay) {
                    startPlaybackFromActiveWord()
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        // Save position ONLY if playback was active (QuranAudioPlayer.pause handles it)
        audioPlayer.pause()
        clearKeepScreenOn()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(hideVolumeHintRunnable)
        audioPlayer.release()
        ioExecutor.shutdown()
    }

    private fun loadJuz(juzNumber: Int, targetGlobalIndex: Int, targetWordIndex: Int, autoPlay: Boolean) {
        val gen = ++loadGeneration
        isLoadingJuz = true
        pendingAutoPlayAfterLoad = autoPlay

        currentJuzNumber = juzNumber
        activeGlobalIndex = targetGlobalIndex
        activeWordIndex = targetWordIndex
        pointerInitialized = false

        val reciterChanged = loadedReciterId != -1 && loadedReciterId != prefs.reciterId
        if (reciterChanged) {
            audioPlayer.resetLoadedTrack()
            juzAyahs = emptyList()
            ayahsBySurah = emptyMap()
            surahMap = emptyMap()
            surahOrderInJuz = emptyList()
        }

        val viewMode = prefs.viewMode
        val showMeal = prefs.showTurkishMeal
        val mealSizeLevel = prefs.mealFontSizeLevel
        val mealSourceId = prefs.mealSourceId
        val mealSp = prefs.mealFontSizeSp()
        val fontFamily = prefs.fontFamily
        val fontSizeLevel = prefs.fontSizeLevel
        val fontSp = prefs.fontSizeSp()
        val fontRes = prefs.fontResId()
        val lineMult = prefs.lineSpacingMultiplier()
        val reciterId = prefs.reciterId

        loadedViewMode = viewMode
        loadedShowMeal = showMeal
        loadedMealFontSizeLevel = mealSizeLevel
        loadedMealSourceId = mealSourceId
        loadedFontFamily = fontFamily
        loadedFontSizeLevel = fontSizeLevel
        loadedReciterId = reciterId

        ioExecutor.execute {
            val ayahs = db.getAyahsForJuz(juzNumber, reciterId, mealSourceId)
            val surahs = db.getSurahsInJuz(juzNumber, reciterId).associateBy { it.id }

            val bySurah = LinkedHashMap<Int, ArrayList<AyahItem>>()
            for (ayah in ayahs) {
                bySurah.getOrPut(ayah.surahId) { ArrayList() }.add(ayah)
            }

            val rows: List<ReadingRow> = if (viewMode == AppPrefs.VIEW_MUSHAF_PAGE) {
                val byPage = LinkedHashMap<Int, ArrayList<AyahItem>>()
                for (a in ayahs) {
                    byPage.getOrPut(a.pageNumber) { ArrayList() }.add(a)
                }
                byPage.entries.map { (pageNum, pageAyahs) ->
                    val sNames = pageAyahs.map { TurkishSurahNames.get(it.surahId) }.distinct().joinToString(" • ")
                    ReadingRow.MushafPageRow(
                        pageNumber = pageNum,
                        juzNumber = juzNumber,
                        ayahs = pageAyahs,
                        surahNamesInPage = sNames
                    )
                }
            } else {
                val built = ArrayList<ReadingRow>(ayahs.size + surahs.size + 24)
                var prevSurah = -1
                var prevPage = -1
                for (a in ayahs) {
                    if (a.pageNumber != prevPage) {
                        prevPage = a.pageNumber
                        built.add(
                            ReadingRow.PageDividerRow(
                                pageNumber = a.pageNumber,
                                surahNameTr = TurkishSurahNames.get(a.surahId)
                            )
                        )
                    }
                    if (a.surahId != prevSurah) {
                        prevSurah = a.surahId
                        val sInfo = surahs[a.surahId]
                        val showBismillah = a.ayahNumber == 1 && a.surahId != 1 && a.surahId != 9
                        built.add(
                            ReadingRow.SurahHeaderRow(
                                surahId = a.surahId,
                                nameTr = TurkishSurahNames.get(a.surahId),
                                nameArabic = sInfo?.nameArabic ?: "",
                                showBismillah = showBismillah
                            )
                        )
                    }
                    built.add(ReadingRow.AyahRow(a))
                }
                built
            }

            runOnUiThread {
                if (isFinishing || isDestroyed || gen != loadGeneration) return@runOnUiThread
                isLoadingJuz = false
                juzAyahs = ayahs
                ayahsBySurah = bySurah
                surahMap = surahs
                surahOrderInJuz = bySurah.keys.toList()
                refreshDownloadPromo()

                adapter.submitRows(rows, fontSp, fontRes, lineMult, showMeal, mealSp)
                adapter.setActiveWord(activeGlobalIndex, activeWordIndex)
                updateTitleForGlobalIndex(activeGlobalIndex)
                // Do NOT save position just by opening a Juz; only save when Play ("Başlat") is pressed!

                val targetPos = adapter.positionForGlobalIndex(activeGlobalIndex) ?: 0
                (binding.rvAyahs.layoutManager as? LinearLayoutManager)
                    ?.scrollToPositionWithOffset(targetPos, 0)

                val shouldAutoPlay = pendingAutoPlayAfterLoad
                pendingAutoPlayAfterLoad = false
                binding.rvAyahs.post {
                    repositionPointer(animate = false)
                    if (shouldAutoPlay) {
                        startPlaybackFromActiveWord()
                    }
                }
            }
        }
    }

    private fun onUserTappedWord(ayah: AyahItem, wordIndex: Int) {
        hideErrorBanner()
        activeGlobalIndex = ayah.globalIndex
        activeWordIndex = wordIndex
        adapter.setActiveWord(activeGlobalIndex, activeWordIndex)
        updateTitleForGlobalIndex(activeGlobalIndex)
        repositionPointer(animate = true)

        if (audioPlayer.isPlaying || audioPlayer.isLoading) {
            // Save position only when playback is active
            saveCurrentPosition()
            val surah = surahMap[ayah.surahId] ?: return
            val surahAyahs = ayahsBySurah[ayah.surahId] ?: return
            audioPlayer.seekToWordIfPlaying(
                reciterId = prefs.reciterId,
                surah = surah,
                ayahsInSurah = surahAyahs,
                globalIndex = activeGlobalIndex,
                wordIndex = activeWordIndex,
                preferOffline = prefs.audioMode == AppPrefs.AUDIO_OFFLINE
            )
        }
    }

    private fun startPlaybackFromActiveWord() {
        if (isLoadingJuz) {
            pendingAutoPlayAfterLoad = true
            onPlaybackStateChanged(isPlaying = false, isPreparing = true)
            return
        }
        val currentAyah = findAyah(activeGlobalIndex)
            ?: juzAyahs.firstOrNull()
            ?: return
        val surah = surahMap[currentAyah.surahId] ?: return
        val surahAyahs = ayahsBySurah[currentAyah.surahId] ?: return

        // Save position when the user explicitly starts playback ("Başlat")
        saveCurrentPosition()

        audioPlayer.playFromWord(
            reciterId = prefs.reciterId,
            surah = surah,
            ayahsInSurah = surahAyahs,
            targetGlobalIndex = currentAyah.globalIndex,
            targetWordIndex = activeWordIndex,
            preferOffline = prefs.audioMode == AppPrefs.AUDIO_OFFLINE,
            speed = prefs.playbackSpeed()
        )
    }

    private fun checkAndWarnLowVolume() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val msg = when {
            current == 0 -> getString(R.string.reading_volume_muted)
            current * 100 / max <= 15 -> getString(R.string.reading_volume_low)
            else -> null
        }
        mainHandler.removeCallbacks(hideVolumeHintRunnable)
        if (msg != null) {
            binding.tvVolumeHint.text = msg
            binding.layoutVolumeHint.visibility = View.VISIBLE
            mainHandler.postDelayed(hideVolumeHintRunnable, 4500L)
        } else {
            binding.layoutVolumeHint.visibility = View.GONE
        }
    }

    override fun onPlaybackStateChanged(isPlaying: Boolean, isPreparing: Boolean) {
        when {
            isPreparing -> {
                binding.btnPlayStop.setBackgroundResource(R.drawable.bg_button_emerald)
                binding.pbPlayLoading.visibility = View.VISIBLE
                binding.pbPlayLoading.isIndeterminate = true
                binding.tvPlayLoadingHint.visibility = View.VISIBLE
                binding.tvPlayLoadingHint.text = getString(R.string.reading_connecting)
                binding.ivPlayStopIcon.visibility = View.GONE
                binding.tvPlayStopLabel.text = getString(R.string.reading_loading)
                keepScreenOn()
            }
            isPlaying -> {
                hideErrorBanner()
                binding.btnPlayStop.setBackgroundResource(R.drawable.bg_button_ruby)
                binding.pbPlayLoading.visibility = View.GONE
                binding.tvPlayLoadingHint.visibility = View.GONE
                binding.ivPlayStopIcon.visibility = View.VISIBLE
                binding.ivPlayStopIcon.setImageResource(R.drawable.ic_stop)
                binding.tvPlayStopLabel.text = getString(R.string.reading_stop)
                keepScreenOn()
            }
            else -> {
                binding.btnPlayStop.setBackgroundResource(R.drawable.bg_button_emerald)
                binding.pbPlayLoading.visibility = View.GONE
                binding.tvPlayLoadingHint.visibility = View.GONE
                binding.ivPlayStopIcon.visibility = View.VISIBLE
                binding.ivPlayStopIcon.setImageResource(R.drawable.ic_play)
                binding.tvPlayStopLabel.text = getString(R.string.reading_play)
                clearKeepScreenOn()
            }
        }
    }

    override fun onBufferingProgress(percent: Int, isStreaming: Boolean) {
        if (isFinishing || isDestroyed || !audioPlayer.isLoading) return
        if (percent > 0) {
            binding.pbPlayLoading.isIndeterminate = false
            binding.pbPlayLoading.progress = percent
            binding.tvPlayLoadingHint.text = getString(R.string.reading_streaming_pct, percent)
        } else {
            binding.pbPlayLoading.isIndeterminate = true
            binding.tvPlayLoadingHint.text = getString(R.string.reading_connecting)
        }
    }

    private fun refreshDownloadPromo() {
        val juzNum = currentJuzNumber
        if (promoDismissedForJuz == juzNum || AudioDownloadManager.currentState.isDownloading) {
            binding.layoutDownloadPromo.visibility = View.GONE
            return
        }
        val surahs = surahMap.values.toList()
        if (surahs.isEmpty()) return
        val reciterId = prefs.reciterId
        ioExecutor.execute {
            val missingBytes = AudioDownloadManager.requiredBytesForSurahs(this, reciterId, surahs)
            runOnUiThread {
                if (isFinishing || isDestroyed || juzNum != currentJuzNumber) return@runOnUiThread
                if (missingBytes > 0L && promoDismissedForJuz != juzNum && !AudioDownloadManager.currentState.isDownloading) {
                    val sizeStr = AudioDownloadManager.formatBytes(missingBytes)
                    binding.tvDownloadPromoTitle.text = getString(R.string.reading_promo_title, juzNum, sizeStr)
                    binding.tvDownloadPromoSub.text = getString(R.string.reading_promo_sub)
                    binding.btnDownloadPromoAction.text = getString(R.string.reading_promo_btn)
                    binding.layoutDownloadPromo.visibility = View.VISIBLE
                } else {
                    binding.layoutDownloadPromo.visibility = View.GONE
                }
            }
        }
    }

    override fun onActiveWordChanged(globalIndex: Int, wordIndex: Int) {
        activeGlobalIndex = globalIndex
        activeWordIndex = wordIndex
        activeWordFraction = 0.0f

        adapter.setActiveWord(globalIndex, wordIndex)
        updateTitleForGlobalIndex(globalIndex)

        binding.rvAyahs.post {
            repositionPointer(animate = false)
            autoScrollIfNeeded()
        }
    }

    override fun onWordProgress(globalIndex: Int, wordIndex: Int, wordFraction: Float) {
        if (globalIndex != activeGlobalIndex || wordIndex != activeWordIndex) return
        // Quantize to 1/32 steps: sub-pixel changes are invisible but cost a full pointer re-layout on old phones.
        val q = (wordFraction * 32f).toInt()
        if (q == lastProgressQuant && globalIndex == lastProgressGlobal && wordIndex == lastProgressWord) return
        lastProgressQuant = q
        lastProgressGlobal = globalIndex
        lastProgressWord = wordIndex
        activeWordFraction = wordFraction
        repositionPointer(animate = false)
    }

    override fun onSurahCompleted(completedSurahId: Int) {
        val idxInJuz = surahOrderInJuz.indexOf(completedSurahId)
        if (idxInJuz >= 0 && idxInJuz + 1 < surahOrderInJuz.size) {
            val nextSurahId = surahOrderInJuz[idxInJuz + 1]
            val firstAyah = ayahsBySurah[nextSurahId]?.firstOrNull() ?: return
            activeGlobalIndex = firstAyah.globalIndex
            activeWordIndex = 0
            adapter.setActiveWord(activeGlobalIndex, activeWordIndex)
            updateTitleForGlobalIndex(activeGlobalIndex)
            saveCurrentPosition()
            val pos = adapter.positionForGlobalIndex(activeGlobalIndex)
            if (pos != null) {
                (binding.rvAyahs.layoutManager as? LinearLayoutManager)
                    ?.scrollToPositionWithOffset(pos, (binding.readingViewport.height * 0.25f).toInt())
            }
            binding.rvAyahs.post {
                repositionPointer(animate = true)
                startPlaybackFromActiveWord()
            }
        } else if (currentJuzNumber < 30) {
            ioExecutor.execute {
                val nextJuz = db.getJuzInfo(currentJuzNumber + 1)
                if (nextJuz != null) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            loadJuz(nextJuz.juzNumber, nextJuz.startGlobalIndex, 0, autoPlay = true)
                        }
                    }
                }
            }
        }
    }

    override fun onPlaybackError(isOfflineNoFile: Boolean, message: String) {
        clearKeepScreenOn()
        binding.tvErrorMessage.text = if (isOfflineNoFile) {
            getString(R.string.reading_offline_error)
        } else {
            message.ifBlank { getString(R.string.reading_audio_error) }
        }
        binding.layoutErrorBanner.visibility = View.VISIBLE
    }

    override fun onPeriodicSave(globalIndex: Int, wordIndex: Int) {
        prefs.savePosition(globalIndex, wordIndex)
    }

    private fun hideErrorBanner() {
        binding.layoutErrorBanner.visibility = View.GONE
    }

    private fun saveCurrentPosition() {
        prefs.savePosition(activeGlobalIndex, activeWordIndex)
    }

    private fun repositionPointer(animate: Boolean) {
        val pos = adapter.positionForGlobalIndex(activeGlobalIndex) ?: run {
            binding.ivWordPointer.visibility = View.INVISIBLE
            return
        }
        val vh = binding.rvAyahs.findViewHolderForAdapterPosition(pos) as? AyahReadingAdapter.WordAnchorProvider
        if (vh == null) {
            binding.ivWordPointer.visibility = View.INVISIBLE
            return
        }

        // When playing, glide letter-by-letter with Tajweed elongation weights; when paused, rest cleanly at center
        val frac = if (audioPlayer.isPlaying) activeWordFraction else 0.5f
        val span = vh.getWordLetterAnchorInViewport(binding.readingViewport, activeGlobalIndex, activeWordIndex, frac)
        if (span == null) {
            binding.ivWordPointer.visibility = View.INVISIBLE
            return
        }

        val pointer = binding.ivWordPointer
        val ptrW = if (pointer.width > 0) pointer.width.toFloat() else (24f * resources.displayMetrics.density)
        val ptrH = if (pointer.height > 0) pointer.height.toFloat() else (16f * resources.displayMetrics.density)
        val gap = 2f * resources.displayMetrics.density

        val targetX = (span.x - ptrW / 2f).coerceIn(4f, (binding.readingViewport.width - ptrW - 4f).coerceAtLeast(4f))
        val targetY = span.topY - ptrH - gap

        if (targetY < -ptrH || targetY > binding.readingViewport.height) {
            pointer.animate().cancel()
            pointer.visibility = View.INVISIBLE
            return
        }

        val lineChanged = pointerInitialized && kotlin.math.abs(span.topY - lastPointerLineY) > 12f
        lastPointerLineY = span.topY

        pointer.animate().cancel()
        if (!pointerInitialized || pointer.visibility != View.VISIBLE) {
            pointer.translationX = targetX
            pointer.translationY = targetY
            pointer.visibility = View.VISIBLE
            pointerInitialized = true
        } else if (animate || lineChanged) {
            pointer.visibility = View.VISIBLE
            pointer.animate()
                .translationX(targetX)
                .translationY(targetY)
                .setDuration(if (lineChanged) 110L else ARROW_ANIM_MS)
                .setInterpolator(arrowInterpolator)
                .start()
        } else {
            // Smooth continuous 30fps glide along the line with the reciter's voice
            pointer.visibility = View.VISIBLE
            pointer.translationX = targetX
            pointer.translationY = targetY
        }
    }

    private fun autoScrollIfNeeded() {
        if (System.currentTimeMillis() < manualScrollPauseUntilMs) return
        val viewportH = binding.readingViewport.height
        if (viewportH <= 0) return

        val pos = adapter.positionForGlobalIndex(activeGlobalIndex) ?: return
        val vh = binding.rvAyahs.findViewHolderForAdapterPosition(pos) as? AyahReadingAdapter.WordAnchorProvider
        if (vh == null) {
            (binding.rvAyahs.layoutManager as? LinearLayoutManager)
                ?.scrollToPositionWithOffset(pos, (viewportH * TARGET_LINE_RATIO).toInt())
            binding.rvAyahs.post { repositionPointer(animate = false) }
            return
        }

        val span = vh.getWordLetterAnchorInViewport(binding.readingViewport, activeGlobalIndex, activeWordIndex, 0.5f) ?: return
        val lineY = span.topY
        val targetY = viewportH * TARGET_LINE_RATIO
        val deadzoneTop = viewportH * 0.20f
        val deadzoneBottom = viewportH * 0.48f

        if (lineY < deadzoneTop || lineY > deadzoneBottom) {
            if (kotlin.math.abs(lineY - lastAutoScrolledLineY) > 12f || lineY > viewportH * 0.65f) {
                lastAutoScrolledLineY = lineY
                val deltaY = (lineY - targetY).toInt()
                if (kotlin.math.abs(deltaY) > 16) {
                    binding.rvAyahs.smoothScrollBy(0, deltaY, scrollInterpolator, SCROLL_ANIM_MS)
                }
            }
        }
    }

    private fun formatPageSuffix(pageNumber: Int): String {
        return if (pageNumber == 0) "" else " • ${getString(R.string.reading_page_short, pageNumber)}"
    }

    /** O(1) lookup: ayahs of a juz are contiguous by globalIndex. */
    private fun findAyah(globalIndex: Int): AyahItem? {
        val first = juzAyahs.firstOrNull() ?: return null
        val candidate = juzAyahs.getOrNull(globalIndex - first.globalIndex)
        if (candidate != null && candidate.globalIndex == globalIndex) return candidate
        return juzAyahs.firstOrNull { it.globalIndex == globalIndex }
    }

    private fun setTitleIfChanged(newTitle: String) {
        if (binding.tvReadingTitle.text.toString() != newTitle) {
            binding.tvReadingTitle.text = newTitle
        }
    }

    private fun updateTitleForGlobalIndex(globalIndex: Int) {
        val ayah = findAyah(globalIndex) ?: return
        val surahName = TurkishSurahNames.get(ayah.surahId)
        val juzLabel = getString(R.string.home_juz_title, currentJuzNumber)
        setTitleIfChanged("$juzLabel • $surahName${formatPageSuffix(ayah.pageNumber)}")
    }

    private fun updateHeaderFromVisibleScroll() {
        if (audioPlayer.isPlaying) return
        val lm = binding.rvAyahs.layoutManager as? LinearLayoutManager ?: return
        val firstVisible = lm.findFirstVisibleItemPosition()
        if (firstVisible == RecyclerView.NO_POSITION) return
        val juzLabel = getString(R.string.home_juz_title, currentJuzNumber)
        when (val row = adapter.getRowAt(firstVisible)) {
            is ReadingRow.AyahRow -> {
                setTitleIfChanged("$juzLabel • ${TurkishSurahNames.get(row.ayah.surahId)}${formatPageSuffix(row.ayah.pageNumber)}")
            }
            is ReadingRow.PageDividerRow -> {
                setTitleIfChanged("$juzLabel • ${row.surahNameTr}${formatPageSuffix(row.pageNumber)}")
            }
            is ReadingRow.SurahHeaderRow -> {
                setTitleIfChanged("$juzLabel • ${TurkishSurahNames.get(row.surahId)}")
            }
            is ReadingRow.MushafPageRow -> {
                val firstSurah = row.ayahs.firstOrNull()?.surahId ?: 1
                setTitleIfChanged("$juzLabel • ${TurkishSurahNames.get(firstSurah)}${formatPageSuffix(row.pageNumber)}")
            }
            null -> Unit
        }
    }

    private fun keepScreenOn() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun clearKeepScreenOn() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        const val EXTRA_JUZ_NUMBER = "extra_juz_number"
        const val EXTRA_GLOBAL_INDEX = "extra_global_index"
        const val EXTRA_WORD_INDEX = "extra_word_index"

        private const val ARROW_ANIM_MS = 150L
        private const val SCROLL_ANIM_MS = 220
        private const val MANUAL_SCROLL_PAUSE_MS = 6000L
        private const val TARGET_LINE_RATIO = 0.35f
    }
}
