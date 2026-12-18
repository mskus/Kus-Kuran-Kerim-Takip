package com.kuskurantakip.app

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.kuskurantakip.app.audio.AudioDownloadManager
import com.kuskurantakip.app.data.AppPrefs
import com.kuskurantakip.app.data.LocaleHelper
import com.kuskurantakip.app.data.QuranDatabase
import com.kuskurantakip.app.data.SurahInfo
import com.kuskurantakip.app.databinding.ActivitySettingsBinding
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class SettingsActivity : AppCompatActivity(), AudioDownloadManager.Listener {

    private enum class Section {
        HUB, TYPOGRAPHY, MEAL, AUDIO, DOWNLOADS, THEME, LANGUAGE, CREDITS
    }

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPrefs
    private lateinit var db: QuranDatabase

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val sampleAudioExecutor = Executors.newSingleThreadExecutor()
    private val sampleGen = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var samplePlayer: MediaPlayer? = null
    private val stopSampleRunnable = Runnable { stopSampleAudio() }

    private var currentSection: Section = Section.HUB
    private var currentJuzSurahs: List<SurahInfo> = emptyList()
    private var allSurahs: List<SurahInfo> = emptyList()
    private var currentJuzNumber: Int = 1

    private var cachedDownloadedCount: Int = 0
    private var cachedDownloadedBytes: Long = 0L
    private var cachedAllRecitersBytes: Long = 0L
    private var cachedJuzNeedBytes: Long = 0L
    private var cachedAllNeedBytes: Long = 0L
    private var lastCompletedSurahsSeen: Int = -1

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPrefs(this)
        db = QuranDatabase.getInstance(this)

        val focusDownloads = intent.getBooleanExtra(EXTRA_FOCUS_DOWNLOADS, false)
        val restoredOrdinal = savedInstanceState?.getInt(STATE_SECTION, -1) ?: -1

        currentSection = when {
            restoredOrdinal in Section.entries.indices -> Section.entries[restoredOrdinal]
            focusDownloads -> {
                prefs.audioMode = AppPrefs.AUDIO_OFFLINE
                Section.DOWNLOADS
            }
            else -> Section.HUB
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackNavigation()
            }
        })

        setupControls()
        renderAllSelections()
        showSection(currentSection)
        loadSurahSizes()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SECTION, currentSection.ordinal)
    }

    override fun onStart() {
        super.onStart()
        AudioDownloadManager.addListener(this)
        refreshDownloadStats()
    }

    override fun onPause() {
        super.onPause()
        stopSampleAudio()
    }

    override fun onStop() {
        super.onStop()
        AudioDownloadManager.removeListener(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopSampleAudio()
        ioExecutor.shutdown()
        sampleAudioExecutor.shutdown()
    }

    private fun handleBackNavigation() {
        stopSampleAudio()
        if (currentSection != Section.HUB) {
            showSection(Section.HUB)
        } else {
            finish()
        }
    }

    private fun showSection(section: Section) {
        currentSection = section
        stopSampleAudio()

        binding.panelHub.visibility = if (section == Section.HUB) View.VISIBLE else View.GONE
        binding.panelTypography.visibility = if (section == Section.TYPOGRAPHY) View.VISIBLE else View.GONE
        binding.panelMeal.visibility = if (section == Section.MEAL) View.VISIBLE else View.GONE
        binding.panelAudio.visibility = if (section == Section.AUDIO) View.VISIBLE else View.GONE
        binding.panelDownloadsScreen.visibility = if (section == Section.DOWNLOADS) View.VISIBLE else View.GONE
        binding.panelTheme.visibility = if (section == Section.THEME) View.VISIBLE else View.GONE
        binding.panelLanguage.visibility = if (section == Section.LANGUAGE) View.VISIBLE else View.GONE
        binding.panelCredits.visibility = if (section == Section.CREDITS) View.VISIBLE else View.GONE

        binding.tvSettingsTitle.setText(
            when (section) {
                Section.HUB -> R.string.settings_title
                Section.TYPOGRAPHY -> R.string.settings_cat_typography
                Section.MEAL -> R.string.settings_cat_meal
                Section.AUDIO -> R.string.settings_cat_audio
                Section.DOWNLOADS -> R.string.settings_cat_downloads
                Section.THEME -> R.string.settings_cat_theme
                Section.LANGUAGE -> R.string.settings_cat_language
                Section.CREDITS -> R.string.settings_cat_credits
            }
        )

        binding.btnBackToReading.text = if (section == Section.HUB) {
            getString(R.string.settings_back_button)
        } else {
            getString(R.string.settings_back_to_settings)
        }

        if (section == Section.HUB) {
            updateHubSummaries()
        }
        binding.scrollSettings.scrollTo(0, 0)
    }

    private fun setupControls() {
        binding.btnTopBack.setOnClickListener { handleBackNavigation() }
        binding.btnBackToReading.setOnClickListener { handleBackNavigation() }

        // Quick Controls at top of Hub
        binding.btnQuickSizeSmall.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_SMALL; renderFontSelection(); updateHubSummaries() }
        binding.btnQuickSizeNormal.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_NORMAL; renderFontSelection(); updateHubSummaries() }
        binding.btnQuickSizeLarge.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_LARGE; renderFontSelection(); updateHubSummaries() }
        binding.btnQuickSizeXLarge.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_XLARGE; renderFontSelection(); updateHubSummaries() }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            binding.groupQuickSpeed.visibility = View.VISIBLE
            binding.btnQuickSpeedSlow.setOnClickListener { prefs.speedLevel = AppPrefs.SPEED_SLOW; renderSpeedSelection(); updateHubSummaries() }
            binding.btnQuickSpeedNormal.setOnClickListener { prefs.speedLevel = AppPrefs.SPEED_NORMAL; renderSpeedSelection(); updateHubSummaries() }
            binding.btnQuickSpeedFast.setOnClickListener { prefs.speedLevel = AppPrefs.SPEED_FAST; renderSpeedSelection(); updateHubSummaries() }
        } else {
            binding.groupQuickSpeed.visibility = View.GONE
        }

        // Hub category rows
        binding.catTypography.setOnClickListener { showSection(Section.TYPOGRAPHY) }
        binding.catMeal.setOnClickListener { showSection(Section.MEAL) }
        binding.catAudio.setOnClickListener { showSection(Section.AUDIO) }
        binding.catDownloads.setOnClickListener { showSection(Section.DOWNLOADS) }
        binding.catTheme.setOnClickListener { showSection(Section.THEME) }
        binding.catLanguage.setOnClickListener { showSection(Section.LANGUAGE) }
        binding.catCredits.setOnClickListener { showSection(Section.CREDITS) }

        // App Language selection (auto-syncs default meal translation to selected language)
        binding.optLangAuto.setOnClickListener { selectAppLanguage(AppPrefs.LANG_AUTO) }
        binding.optLangTr.setOnClickListener { selectAppLanguage(AppPrefs.LANG_TR) }
        binding.optLangEn.setOnClickListener { selectAppLanguage(AppPrefs.LANG_EN) }
        binding.optLangDe.setOnClickListener { selectAppLanguage(AppPrefs.LANG_DE) }
        binding.optLangFr.setOnClickListener { selectAppLanguage(AppPrefs.LANG_FR) }
        binding.optLangId.setOnClickListener { selectAppLanguage(AppPrefs.LANG_ID) }
        binding.optLangRu.setOnClickListener { selectAppLanguage(AppPrefs.LANG_RU) }
        binding.optLangAz.setOnClickListener { selectAppLanguage(AppPrefs.LANG_AZ) }
        binding.optLangBs.setOnClickListener { selectAppLanguage(AppPrefs.LANG_BS) }
        binding.optLangAr.setOnClickListener { selectAppLanguage(AppPrefs.LANG_AR) }
        binding.optLangUr.setOnClickListener { selectAppLanguage(AppPrefs.LANG_UR) }
        binding.optLangHi.setOnClickListener { selectAppLanguage(AppPrefs.LANG_HI) }
        binding.optLangBn.setOnClickListener { selectAppLanguage(AppPrefs.LANG_BN) }
        binding.optLangFa.setOnClickListener { selectAppLanguage(AppPrefs.LANG_FA) }
        binding.optLangHa.setOnClickListener { selectAppLanguage(AppPrefs.LANG_HA) }
        binding.optLangUz.setOnClickListener { selectAppLanguage(AppPrefs.LANG_UZ) }
        binding.optLangMs.setOnClickListener { selectAppLanguage(AppPrefs.LANG_MS) }
        binding.optLangKk.setOnClickListener { selectAppLanguage(AppPrefs.LANG_KK) }

        // Typography: Font Size
        binding.btnFontSmall.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_SMALL; renderFontSelection() }
        binding.btnFontNormal.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_NORMAL; renderFontSelection() }
        binding.btnFontLarge.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_LARGE; renderFontSelection() }
        binding.btnFontXLarge.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_XLARGE; renderFontSelection() }

        // Typography: 6 Fonts + Show More
        binding.btnFontNoto.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_NOTO_NASKH; renderFontSelection() }
        binding.btnFontScheherazade.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_SCHEHERAZADE; renderFontSelection() }
        binding.btnFontHarmattan.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_HARMATTAN; renderFontSelection() }
        binding.btnFontAmiriQuran.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_AMIRI_QURAN; renderFontSelection() }
        binding.btnFontAmiriRegular.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_AMIRI_REGULAR; renderFontSelection() }
        binding.btnFontLateef.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_LATEEF; renderFontSelection() }
        binding.btnToggleMoreFonts.setOnClickListener {
            val showing = binding.groupMoreFonts.visibility == View.VISIBLE
            binding.groupMoreFonts.visibility = if (showing) View.GONE else View.VISIBLE
            binding.btnToggleMoreFonts.setText(
                if (showing) R.string.settings_show_more_fonts else R.string.settings_show_less_fonts
            )
        }

        // Typography: View Mode
        binding.optionViewMushaf.setOnClickListener { prefs.viewMode = AppPrefs.VIEW_MUSHAF_PAGE; renderViewModeSelection(); renderMealSelection() }
        binding.optionViewAyah.setOnClickListener { prefs.viewMode = AppPrefs.VIEW_AYAH_BY_AYAH; renderViewModeSelection(); renderMealSelection() }

        // Meal + Meal View Mode + Meal Source + Meal Font Size
        binding.btnMealOff.setOnClickListener { prefs.showTurkishMeal = false; renderMealSelection() }
        binding.btnMealOn.setOnClickListener { prefs.showTurkishMeal = true; renderMealSelection() }
        binding.btnMealViewMushaf.setOnClickListener { prefs.viewMode = AppPrefs.VIEW_MUSHAF_PAGE; renderViewModeSelection(); renderMealSelection() }
        binding.btnMealViewAyah.setOnClickListener { prefs.viewMode = AppPrefs.VIEW_AYAH_BY_AYAH; renderViewModeSelection(); renderMealSelection() }
        binding.optMealSourceDiyanet.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_DIYANET; renderMealSelection() }
        binding.optMealSourceElmalili.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_ELMALILI; renderMealSelection() }
        binding.optMealSourcePiris.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_PIRIS; renderMealSelection() }
        binding.optMealSourceEn.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_EN_SAHIH; renderMealSelection() }
        binding.optMealSourceDe.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_DE_BUBENHEIM; renderMealSelection() }
        binding.optMealSourceFr.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_FR_HAMIDULLAH; renderMealSelection() }
        binding.optMealSourceId.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_ID_KEMENAG; renderMealSelection() }
        binding.optMealSourceRu.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_RU_KULIEV; renderMealSelection() }
        binding.optMealSourceAz.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_AZ_MUSAYEV; renderMealSelection() }
        binding.optMealSourceBs.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_BS_KORKUT; renderMealSelection() }
        binding.optMealSourceAr.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_AR_MUYASSAR; renderMealSelection() }
        binding.optMealSourceUr.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_UR_JUNAGARHI; renderMealSelection() }
        binding.optMealSourceHi.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_HI_AZIZUL; renderMealSelection() }
        binding.optMealSourceBn.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_BN_TAISIRUL; renderMealSelection() }
        binding.optMealSourceFa.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_FA_ISLAMHOUSE; renderMealSelection() }
        binding.optMealSourceHa.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_HA_GUMI; renderMealSelection() }
        binding.optMealSourceUz.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_UZ_SODIK; renderMealSelection() }
        binding.optMealSourceMs.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_MS_BASMEIH; renderMealSelection() }
        binding.optMealSourceKk.setOnClickListener { prefs.mealSourceId = AppPrefs.MEAL_SOURCE_KK_ALTAI; renderMealSelection() }
        binding.btnToggleMoreMeals.setOnClickListener {
            val showing = binding.groupMoreMeals.visibility == View.VISIBLE
            binding.groupMoreMeals.visibility = if (showing) View.GONE else View.VISIBLE
            binding.btnToggleMoreMeals.setText(
                if (showing) R.string.settings_show_more_meals else R.string.settings_show_less_meals
            )
        }
        binding.btnMealSmall.setOnClickListener { prefs.mealFontSizeLevel = AppPrefs.MEAL_SMALL; renderMealSelection() }
        binding.btnMealMedium.setOnClickListener { prefs.mealFontSizeLevel = AppPrefs.MEAL_MEDIUM; renderMealSelection() }
        binding.btnMealLarge.setOnClickListener { prefs.mealFontSizeLevel = AppPrefs.MEAL_LARGE; renderMealSelection() }

        // Audio: 6 Reciters + Show More + Live Sample
        binding.optionReciterMaher.setOnClickListener { selectReciterAndPreview(AppPrefs.RECITER_MAHER) }
        binding.optionReciterAlafasy.setOnClickListener { selectReciterAndPreview(AppPrefs.RECITER_ALAFASY) }
        binding.optionReciterHusary.setOnClickListener { selectReciterAndPreview(AppPrefs.RECITER_HUSARY) }
        binding.optionReciterAbdulbaset.setOnClickListener { selectReciterAndPreview(AppPrefs.RECITER_ABDULBASET) }
        binding.optionReciterSudais.setOnClickListener { selectReciterAndPreview(AppPrefs.RECITER_SUDAIS) }
        binding.optionReciterShuraim.setOnClickListener { selectReciterAndPreview(AppPrefs.RECITER_SHURAIM) }
        binding.btnToggleMoreReciters.setOnClickListener {
            val showing = binding.groupMoreReciters.visibility == View.VISIBLE
            binding.groupMoreReciters.visibility = if (showing) View.GONE else View.VISIBLE
            binding.btnToggleMoreReciters.setText(
                if (showing) R.string.settings_show_more_reciters else R.string.settings_show_less_reciters
            )
        }
        binding.tvSettingsSampleStatus.setOnClickListener { stopSampleAudio() }

        // Audio: Playback Speed (also plays live sample at chosen speed!)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            binding.groupSpeed.visibility = View.VISIBLE
            binding.btnSpeedSlow.setOnClickListener { selectSpeedAndPreview(AppPrefs.SPEED_SLOW) }
            binding.btnSpeedNormal.setOnClickListener { selectSpeedAndPreview(AppPrefs.SPEED_NORMAL) }
            binding.btnSpeedFast.setOnClickListener { selectSpeedAndPreview(AppPrefs.SPEED_FAST) }
        } else {
            binding.groupSpeed.visibility = View.GONE
        }

        // Downloads
        binding.optionStream.setOnClickListener { prefs.audioMode = AppPrefs.AUDIO_STREAM; renderAudioModeSelection() }
        binding.optionOffline.setOnClickListener {
            prefs.audioMode = AppPrefs.AUDIO_OFFLINE
            renderAudioModeSelection()
            refreshDownloadStats()
        }
        binding.btnDownloadCurrentJuz.setOnClickListener {
            if (currentJuzSurahs.isNotEmpty()) requestDownload(currentJuzSurahs)
        }
        binding.btnDownloadAll.setOnClickListener {
            if (allSurahs.isNotEmpty()) requestDownload(allSurahs)
        }
        binding.btnCancelDownload.setOnClickListener { AudioDownloadManager.cancelDownloads() }
        binding.btnDeleteDownloads.setOnClickListener { confirmDeleteDownloads() }

        // Theme
        binding.btnThemeLight.setOnClickListener { selectTheme(AppPrefs.THEME_LIGHT) }
        binding.btnThemeDark.setOnClickListener { selectTheme(AppPrefs.THEME_DARK) }
        binding.btnThemeSystem.setOnClickListener { selectTheme(AppPrefs.THEME_SYSTEM) }
    }

    private fun selectTheme(mode: Int) {
        if (prefs.themeMode == mode) return
        prefs.themeMode = mode
        renderThemeSelection()
        KusKuranApp.applyNightMode(mode)
    }

    private fun selectReciterAndPreview(reciterId: Int) {
        val changed = prefs.reciterId != reciterId
        prefs.reciterId = reciterId
        renderReciterSelection()
        if (changed) {
            loadSurahSizes()
            refreshDownloadStats()
        }
        playOfflineSample(reciterId)
    }

    private fun selectSpeedAndPreview(speedLevel: Int) {
        prefs.speedLevel = speedLevel
        renderSpeedSelection()
        playOfflineSample(prefs.reciterId)
    }

    private fun playOfflineSample(reciterId: Int) {
        val gen = sampleGen.incrementAndGet()
        mainHandler.removeCallbacks(stopSampleRunnable)
        val rawRes = OnboardingActivity.rawSampleResFor(reciterId)
        val speed = prefs.playbackSpeed()
        val volWarning = lowVolumeWarningText()
        binding.tvSettingsSampleStatus.visibility = View.VISIBLE
        binding.tvSettingsSampleStatus.text = volWarning ?: getString(R.string.onboarding_sample_playing)

        sampleAudioExecutor.execute {
            releaseSamplePlayerSync()
            if (gen != sampleGen.get() || isFinishing || isDestroyed) return@execute
            try {
                val mp = MediaPlayer.create(applicationContext, rawRes) ?: return@execute
                if (gen != sampleGen.get() || isFinishing || isDestroyed) {
                    try { mp.release() } catch (_: Exception) {}
                    return@execute
                }
                samplePlayer = mp
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        mp.playbackParams = mp.playbackParams.setSpeed(speed)
                    } catch (_: Exception) {
                    }
                }
                mp.setOnCompletionListener { stopSampleAudio() }
                mp.start()
                mainHandler.post {
                    if (gen == sampleGen.get() && !isFinishing && !isDestroyed) {
                        mainHandler.postDelayed(stopSampleRunnable, 30_000L)
                    }
                }
            } catch (_: Exception) {
                releaseSamplePlayerSync()
                mainHandler.post {
                    if (gen == sampleGen.get() && ::binding.isInitialized) {
                        binding.tvSettingsSampleStatus.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun releaseSamplePlayerSync() {
        val mp = samplePlayer
        samplePlayer = null
        if (mp != null) {
            try { if (mp.isPlaying) mp.stop() } catch (_: Exception) {}
            try { mp.release() } catch (_: Exception) {}
        }
    }

    private fun lowVolumeWarningText(): String? {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return when {
            current == 0 -> getString(R.string.reading_volume_muted)
            current * 100 / max <= 15 -> getString(R.string.reading_volume_low)
            else -> null
        }
    }

    private fun stopSampleAudio() {
        sampleGen.incrementAndGet()
        mainHandler.removeCallbacks(stopSampleRunnable)
        if (::binding.isInitialized) {
            binding.tvSettingsSampleStatus.visibility = View.GONE
        }
        if (!sampleAudioExecutor.isShutdown) {
            sampleAudioExecutor.execute { releaseSamplePlayerSync() }
        } else {
            releaseSamplePlayerSync()
        }
    }

    private fun renderAllSelections() {
        renderFontSelection()
        renderViewModeSelection()
        renderMealSelection()
        renderReciterSelection()
        renderAudioModeSelection()
        renderSpeedSelection()
        renderThemeSelection()
        renderLanguageSelection()
        prioritizeDeviceLanguageMealOption()
        updateHubSummaries()
    }

    private fun selectAppLanguage(langTag: String) {
        if (prefs.appLanguageTag == langTag) return
        prefs.appLanguageTag = langTag
        val newMealId = AppPrefs.defaultMealSourceForTag(langTag)
        prefs.mealSourceId = newMealId
        if (newMealId != AppPrefs.MEAL_SOURCE_DIYANET) {
            ioExecutor.execute { db.ensureMealCached(newMealId) }
        }
        // Recreate immediately so LocaleHelper.wrap applies the chosen language across all views
        recreate()
    }

    private fun renderLanguageSelection() {
        val tag = prefs.appLanguageTag
        binding.optLangAuto.isSelected = tag == AppPrefs.LANG_AUTO
        binding.optLangTr.isSelected = tag == AppPrefs.LANG_TR
        binding.optLangEn.isSelected = tag == AppPrefs.LANG_EN
        binding.optLangDe.isSelected = tag == AppPrefs.LANG_DE
        binding.optLangFr.isSelected = tag == AppPrefs.LANG_FR
        binding.optLangId.isSelected = tag == AppPrefs.LANG_ID
        binding.optLangRu.isSelected = tag == AppPrefs.LANG_RU
        binding.optLangAz.isSelected = tag == AppPrefs.LANG_AZ
        binding.optLangBs.isSelected = tag == AppPrefs.LANG_BS
        binding.optLangAr.isSelected = tag == AppPrefs.LANG_AR
        binding.optLangUr.isSelected = tag == AppPrefs.LANG_UR
        binding.optLangHi.isSelected = tag == AppPrefs.LANG_HI
        binding.optLangBn.isSelected = tag == AppPrefs.LANG_BN
        binding.optLangFa.isSelected = tag == AppPrefs.LANG_FA
        binding.optLangHa.isSelected = tag == AppPrefs.LANG_HA
        binding.optLangUz.isSelected = tag == AppPrefs.LANG_UZ
        binding.optLangMs.isSelected = tag == AppPrefs.LANG_MS
        binding.optLangKk.isSelected = tag == AppPrefs.LANG_KK
    }

    /**
     * Promotes the device/app language's native meal option to the very top of the meal source list
     * when the active language is non-Turkish, so users immediately see their own language first.
     */
    private fun prioritizeDeviceLanguageMealOption() {
        val lang = prefs.effectiveLanguageCode()
        if (lang == AppPrefs.LANG_TR) return
        val preferredView: View = when (lang) {
            AppPrefs.LANG_EN -> binding.optMealSourceEn
            AppPrefs.LANG_DE -> binding.optMealSourceDe
            AppPrefs.LANG_FR -> binding.optMealSourceFr
            AppPrefs.LANG_ID -> binding.optMealSourceId
            AppPrefs.LANG_RU -> binding.optMealSourceRu
            AppPrefs.LANG_AZ -> binding.optMealSourceAz
            AppPrefs.LANG_BS -> binding.optMealSourceBs
            AppPrefs.LANG_AR -> binding.optMealSourceAr
            AppPrefs.LANG_UR -> binding.optMealSourceUr
            AppPrefs.LANG_HI -> binding.optMealSourceHi
            AppPrefs.LANG_BN -> binding.optMealSourceBn
            AppPrefs.LANG_FA -> binding.optMealSourceFa
            AppPrefs.LANG_HA -> binding.optMealSourceHa
            AppPrefs.LANG_UZ -> binding.optMealSourceUz
            AppPrefs.LANG_MS -> binding.optMealSourceMs
            AppPrefs.LANG_KK -> binding.optMealSourceKk
            else -> return
        }
        val targetParent = binding.optMealSourceDiyanet.parent as? android.view.ViewGroup ?: return
        val currentParent = preferredView.parent as? android.view.ViewGroup ?: return
        val insertIndex = targetParent.indexOfChild(binding.optMealSourceDiyanet)
        if (insertIndex < 0) return
        if (currentParent === targetParent && targetParent.indexOfChild(preferredView) == insertIndex) return
        currentParent.removeView(preferredView)
        targetParent.addView(preferredView, insertIndex)
    }

    private fun updateHubSummaries() {
        binding.tvHubTypographySummary.text =
            "${prefs.fontSizeDisplayName(this)} • ${prefs.fontDisplayName(this)} • ${prefs.viewModeDisplayName(this)}"

        binding.tvHubMealSummary.text = if (prefs.showTurkishMeal) {
            "${getString(R.string.settings_meal_on)} • ${prefs.mealSourceDisplayName()} • ${prefs.viewModeDisplayName(this)}"
        } else {
            getString(R.string.settings_meal_off)
        }

        binding.tvHubAudioSummary.text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            "${prefs.reciterDisplayName()} • ${prefs.speedDisplayName(this)}"
        } else {
            prefs.reciterDisplayName()
        }

        binding.tvHubDownloadsSummary.text = if (prefs.audioMode == AppPrefs.AUDIO_OFFLINE) {
            "${getString(R.string.settings_audio_offline)} • ${cachedDownloadedCount}/114"
        } else {
            "${getString(R.string.settings_audio_stream)} • ${cachedDownloadedCount}/114"
        }

        binding.tvHubThemeSummary.text = prefs.themeDisplayName(this)
        binding.tvHubLanguageSummary.text = prefs.appLanguageDisplayName(getString(R.string.settings_language_auto))
    }

    private fun renderThemeSelection() {
        val tm = prefs.themeMode
        binding.btnThemeLight.isSelected = tm == AppPrefs.THEME_LIGHT
        binding.btnThemeDark.isSelected = tm == AppPrefs.THEME_DARK
        binding.btnThemeSystem.isSelected = tm == AppPrefs.THEME_SYSTEM
    }

    private fun renderViewModeSelection() {
        val isMushaf = prefs.viewMode == AppPrefs.VIEW_MUSHAF_PAGE
        binding.optionViewMushaf.isSelected = isMushaf
        binding.optionViewAyah.isSelected = !isMushaf
        binding.previewSettingsMushaf.visibility = if (isMushaf) View.VISIBLE else View.GONE
        binding.previewSettingsAyah.visibility = if (isMushaf) View.GONE else View.VISIBLE
    }

    private fun renderMealSelection() {
        val on = prefs.showTurkishMeal
        val isMushaf = prefs.viewMode == AppPrefs.VIEW_MUSHAF_PAGE
        val srcId = prefs.mealSourceId

        binding.btnMealOff.isSelected = !on
        binding.btnMealOn.isSelected = on
        binding.btnMealViewMushaf.isSelected = isMushaf
        binding.btnMealViewAyah.isSelected = !isMushaf
        binding.panelMealSize.visibility = if (on) View.VISIBLE else View.GONE

        binding.optMealSourceDiyanet.isSelected = srcId == AppPrefs.MEAL_SOURCE_DIYANET
        binding.optMealSourceElmalili.isSelected = srcId == AppPrefs.MEAL_SOURCE_ELMALILI
        binding.optMealSourcePiris.isSelected = srcId == AppPrefs.MEAL_SOURCE_PIRIS
        binding.optMealSourceEn.isSelected = srcId == AppPrefs.MEAL_SOURCE_EN_SAHIH
        binding.optMealSourceDe.isSelected = srcId == AppPrefs.MEAL_SOURCE_DE_BUBENHEIM
        binding.optMealSourceFr.isSelected = srcId == AppPrefs.MEAL_SOURCE_FR_HAMIDULLAH
        binding.optMealSourceId.isSelected = srcId == AppPrefs.MEAL_SOURCE_ID_KEMENAG
        binding.optMealSourceRu.isSelected = srcId == AppPrefs.MEAL_SOURCE_RU_KULIEV
        binding.optMealSourceAz.isSelected = srcId == AppPrefs.MEAL_SOURCE_AZ_MUSAYEV
        binding.optMealSourceBs.isSelected = srcId == AppPrefs.MEAL_SOURCE_BS_KORKUT
        binding.optMealSourceAr.isSelected = srcId == AppPrefs.MEAL_SOURCE_AR_MUYASSAR
        binding.optMealSourceUr.isSelected = srcId == AppPrefs.MEAL_SOURCE_UR_JUNAGARHI
        binding.optMealSourceHi.isSelected = srcId == AppPrefs.MEAL_SOURCE_HI_AZIZUL
        binding.optMealSourceBn.isSelected = srcId == AppPrefs.MEAL_SOURCE_BN_TAISIRUL
        binding.optMealSourceFa.isSelected = srcId == AppPrefs.MEAL_SOURCE_FA_ISLAMHOUSE
        binding.optMealSourceHa.isSelected = srcId == AppPrefs.MEAL_SOURCE_HA_GUMI
        binding.optMealSourceUz.isSelected = srcId == AppPrefs.MEAL_SOURCE_UZ_SODIK
        binding.optMealSourceMs.isSelected = srcId == AppPrefs.MEAL_SOURCE_MS_BASMEIH
        binding.optMealSourceKk.isSelected = srcId == AppPrefs.MEAL_SOURCE_KK_ALTAI

        // Auto-expand other languages if a non-Turkish meal is currently active
        if (srcId != AppPrefs.MEAL_SOURCE_DIYANET &&
            srcId != AppPrefs.MEAL_SOURCE_ELMALILI &&
            srcId != AppPrefs.MEAL_SOURCE_PIRIS &&
            binding.groupMoreMeals.visibility != View.VISIBLE
        ) {
            binding.groupMoreMeals.visibility = View.VISIBLE
            binding.btnToggleMoreMeals.setText(R.string.settings_show_less_meals)
        }

        val mLevel = prefs.mealFontSizeLevel
        binding.btnMealSmall.isSelected = mLevel == AppPrefs.MEAL_SMALL
        binding.btnMealMedium.isSelected = mLevel == AppPrefs.MEAL_MEDIUM
        binding.btnMealLarge.isSelected = mLevel == AppPrefs.MEAL_LARGE

        // Sample Fatiha 1 & 2 text for active meal source
        val (tr1, tr2) = when (srcId) {
            AppPrefs.MEAL_SOURCE_ELMALILI -> Pair(
                "Rahmân ve Rahîm olan Allah'ın ismiyle.",
                "Hamd o âlemlerin Rabbi,"
            )
            AppPrefs.MEAL_SOURCE_PIRIS -> Pair(
                "Rahman ve Rahim Allah’ın adıyla...",
                "Hamd, alemlerin Rab'bi Allah'a mahsustur."
            )
            AppPrefs.MEAL_SOURCE_EN_SAHIH -> Pair(
                "In the name of Allāh, the Entirely Merciful, the Especially Merciful.",
                "[All] praise is [due] to Allāh, Lord of the worlds -"
            )
            AppPrefs.MEAL_SOURCE_DE_BUBENHEIM -> Pair(
                "Im Namen Allahs, des Allerbarmers, des Barmherzigen.",
                "Alles Lob gehört Allah, dem Herrn der Welten,"
            )
            AppPrefs.MEAL_SOURCE_FR_HAMIDULLAH -> Pair(
                "Au nom d’Allah, le Tout Miséricordieux, le Très Miséricordieux.",
                "Louange à Allah, Seigneur de l’univers."
            )
            AppPrefs.MEAL_SOURCE_ID_KEMENAG -> Pair(
                "Dengan nama Allah Yang Maha Pengasih, Maha Penyayang.",
                "Segala puji bagi Allah, Tuhan seluruh alam,"
            )
            AppPrefs.MEAL_SOURCE_RU_KULIEV -> Pair(
                "Во имя Аллаха, Милостивого, Милосердного!",
                "Хвала Аллаху, Господу миров,"
            )
            AppPrefs.MEAL_SOURCE_AZ_MUSAYEV -> Pair(
                "Mərhəmətli və Rəhmli Allahın adı ilə!",
                "Həmd olsun aləmlərin Rəbbi Allaha,"
            )
            AppPrefs.MEAL_SOURCE_BS_KORKUT -> Pair(
                "U ime Allaha, Milostivog, Samilosnog!",
                "Tebe, Allaha, Gospodara svjetova, hvalimo,"
            )
            AppPrefs.MEAL_SOURCE_AR_MUYASSAR -> Pair(
                "أبتدئ قراءة القرآن باسم الله مستعيناً به، اللهِ عَلَمٌ على الرب تبارك وتعالى.",
                "الثناء على الله بصفاته التي كلُّها أوصاف كمال."
            )
            AppPrefs.MEAL_SOURCE_UR_JUNAGARHI -> Pair(
                "شروع کرتا ہوں اللہ تعالیٰ کے نام سے جو بڑا مہربان نہایت رحم والا ہے۔",
                "سب تعریف اللہ تعالیٰ کے لیے ہے جو تمام جہانوں کا پالنے والا ہے۔"
            )
            AppPrefs.MEAL_SOURCE_HI_AZIZUL -> Pair(
                "अल्लाह के नाम से, जो अत्यंत दयावान्, असीम दया वाला है।",
                "सब प्रशंसा अल्लाह के लिए है, जो समस्त संसार का पालनहार है।"
            )
            AppPrefs.MEAL_SOURCE_BN_TAISIRUL -> Pair(
                "পরম করুণাময় অসীম দয়াময় আল্লাহর নামে।",
                "সমস্ত প্রশংসা আল্লাহর জন্য, যিনি সকল সৃষ্টির প্রতিপালক।"
            )
            AppPrefs.MEAL_SOURCE_FA_ISLAMHOUSE -> Pair(
                "به نام الله بخشندۀ مهربان",
                "ستایش مخصوص الله، پروردگار جهانیان است."
            )
            AppPrefs.MEAL_SOURCE_HA_GUMI -> Pair(
                "Da sũnan Allah, Mai rahama, Mai jin ƙai.",
                "Gõdiya ta tabbata ga Allah, Ubangijin halittu."
            )
            AppPrefs.MEAL_SOURCE_UZ_SODIK -> Pair(
                "Меҳрибон ва раҳмли Аллоҳнинг номи билан бошлайман.",
                "Барча ҳамду санолар оламларнинг Робби Аллоҳга бўлсин."
            )
            AppPrefs.MEAL_SOURCE_MS_BASMEIH -> Pair(
                "Dengan nama Allah, Yang Maha Pemurah, lagi Maha Mengasihani.",
                "Segala puji tertentu bagi Allah, Tuhan yang memelihara sekalian alam."
            )
            AppPrefs.MEAL_SOURCE_KK_ALTAI -> Pair(
                "Аса Қайырымды, ерекше Мейірімді Аллаһтың атымен.",
                "Барлық мақтау бүкіл әлемнің Раббысы Аллаһқа тән."
            )
            else -> Pair(
                "Rahman ve Rahim olan Allah'ın adıyla:",
                "Hamd, Alemlerin Rabbi Allah'a mahsustur."
            )
        }

        val mealSp = prefs.mealFontSizeSp()
        binding.tvMealPreviewHeading.text =
            "${getString(R.string.settings_live_preview_label)} • ${prefs.viewModeDisplayName(this)}"

        binding.previewMealMushaf.visibility = if (isMushaf) View.VISIBLE else View.GONE
        binding.previewMealAyah.visibility = if (isMushaf) View.GONE else View.VISIBLE

        binding.dividerMealMushaf.visibility = if (on) View.VISIBLE else View.GONE
        binding.tvMealMushafTr.visibility = if (on) View.VISIBLE else View.GONE
        binding.tvMealMushafTr.text = "1. $tr1\n2. $tr2"
        binding.tvMealMushafTr.setTextSize(TypedValue.COMPLEX_UNIT_SP, mealSp)

        binding.tvMealAyah1Tr.visibility = if (on) View.VISIBLE else View.GONE
        binding.tvMealAyah1Tr.text = tr1
        binding.tvMealAyah1Tr.setTextSize(TypedValue.COMPLEX_UNIT_SP, mealSp)

        binding.tvMealAyah2Tr.visibility = if (on) View.VISIBLE else View.GONE
        binding.tvMealAyah2Tr.text = tr2
        binding.tvMealAyah2Tr.setTextSize(TypedValue.COMPLEX_UNIT_SP, mealSp)
    }

    private fun renderFontSelection() {
        val level = prefs.fontSizeLevel
        binding.btnFontSmall.isSelected = level == AppPrefs.FONT_SMALL
        binding.btnFontNormal.isSelected = level == AppPrefs.FONT_NORMAL
        binding.btnFontLarge.isSelected = level == AppPrefs.FONT_LARGE
        binding.btnFontXLarge.isSelected = level == AppPrefs.FONT_XLARGE

        binding.btnQuickSizeSmall.isSelected = level == AppPrefs.FONT_SMALL
        binding.btnQuickSizeNormal.isSelected = level == AppPrefs.FONT_NORMAL
        binding.btnQuickSizeLarge.isSelected = level == AppPrefs.FONT_LARGE
        binding.btnQuickSizeXLarge.isSelected = level == AppPrefs.FONT_XLARGE

        val fam = prefs.fontFamily
        binding.btnFontNoto.isSelected = fam == AppPrefs.FONT_NOTO_NASKH
        binding.btnFontScheherazade.isSelected = fam == AppPrefs.FONT_SCHEHERAZADE
        binding.btnFontHarmattan.isSelected = fam == AppPrefs.FONT_HARMATTAN
        binding.btnFontAmiriQuran.isSelected = fam == AppPrefs.FONT_AMIRI_QURAN
        binding.btnFontAmiriRegular.isSelected = fam == AppPrefs.FONT_AMIRI_REGULAR
        binding.btnFontLateef.isSelected = fam == AppPrefs.FONT_LATEEF

        if (fam >= AppPrefs.FONT_AMIRI_QURAN) {
            binding.groupMoreFonts.visibility = View.VISIBLE
            binding.btnToggleMoreFonts.setText(R.string.settings_show_less_fonts)
        }

        val tf = ResourcesCompat.getFont(this, prefs.fontResId())
        val sp = prefs.fontSizeSp()
        val lineMult = prefs.lineSpacingMultiplier()

        binding.tvFontPreviewMushaf.typeface = tf
        binding.tvFontPreviewMushaf.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        binding.tvFontPreviewMushaf.setLineSpacing(0f, lineMult)

        binding.tvFontPreviewAyah1.typeface = tf
        binding.tvFontPreviewAyah1.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        binding.tvFontPreviewAyah1.setLineSpacing(0f, lineMult)

        binding.tvMealMushafArabic.typeface = tf
        binding.tvMealMushafArabic.setLineSpacing(0f, lineMult)
        binding.tvMealAyah1Arabic.typeface = tf
        binding.tvMealAyah1Arabic.setLineSpacing(0f, lineMult)
        binding.tvMealAyah2Arabic.typeface = tf
        binding.tvMealAyah2Arabic.setLineSpacing(0f, lineMult)

        binding.tvThemePreviewAyah.typeface = tf
        binding.tvThemePreviewAyah.setLineSpacing(0f, lineMult)
    }

    private fun renderReciterSelection() {
        val rid = prefs.reciterId
        binding.optionReciterMaher.isSelected = rid == AppPrefs.RECITER_MAHER
        binding.optionReciterAlafasy.isSelected = rid == AppPrefs.RECITER_ALAFASY
        binding.optionReciterHusary.isSelected = rid == AppPrefs.RECITER_HUSARY
        binding.optionReciterAbdulbaset.isSelected = rid == AppPrefs.RECITER_ABDULBASET
        binding.optionReciterSudais.isSelected = rid == AppPrefs.RECITER_SUDAIS
        binding.optionReciterShuraim.isSelected = rid == AppPrefs.RECITER_SHURAIM

        if (rid == AppPrefs.RECITER_ABDULBASET || rid == AppPrefs.RECITER_SUDAIS || rid == AppPrefs.RECITER_SHURAIM) {
            binding.groupMoreReciters.visibility = View.VISIBLE
            binding.btnToggleMoreReciters.setText(R.string.settings_show_less_reciters)
        }
    }

    private fun renderAudioModeSelection() {
        val isOffline = prefs.audioMode == AppPrefs.AUDIO_OFFLINE
        binding.optionStream.isSelected = !isOffline
        binding.optionOffline.isSelected = isOffline
        binding.panelDownloads.visibility = if (isOffline) View.VISIBLE else View.GONE
    }

    private fun renderSpeedSelection() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val s = prefs.speedLevel
        binding.btnSpeedSlow.isSelected = s == AppPrefs.SPEED_SLOW
        binding.btnSpeedNormal.isSelected = s == AppPrefs.SPEED_NORMAL
        binding.btnSpeedFast.isSelected = s == AppPrefs.SPEED_FAST

        binding.btnQuickSpeedSlow.isSelected = s == AppPrefs.SPEED_SLOW
        binding.btnQuickSpeedNormal.isSelected = s == AppPrefs.SPEED_NORMAL
        binding.btnQuickSpeedFast.isSelected = s == AppPrefs.SPEED_FAST
    }

    private fun loadSurahSizes() {
        val reciterId = prefs.reciterId
        ioExecutor.execute {
            val summary = db.getAyahSummaryByGlobalIndex(prefs.lastGlobalIndex)
            val juzNum = summary?.juzNumber ?: 1
            val juzSurahs = db.getSurahsInJuz(juzNum, reciterId)
            val all = db.getAllSurahs(reciterId)
            val stats = AudioDownloadManager.getStats(this, reciterId)
            val totalAllBytes = AudioDownloadManager.getAllDownloadedBytes(this)
            val juzNeed = AudioDownloadManager.requiredBytesForSurahs(this, reciterId, juzSurahs)
            val allNeed = AudioDownloadManager.requiredBytesForSurahs(this, reciterId, all)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                currentJuzNumber = juzNum
                currentJuzSurahs = juzSurahs
                allSurahs = all
                cachedDownloadedCount = stats.downloadedCount
                cachedDownloadedBytes = stats.totalBytes
                cachedAllRecitersBytes = totalAllBytes
                cachedJuzNeedBytes = juzNeed
                cachedAllNeedBytes = allNeed
                applyDownloadStatsUi()
            }
        }
    }

    private fun applyDownloadStatsUi() {
        binding.tvDownloadStats.text = getString(
            R.string.settings_downloaded_status,
            cachedDownloadedCount,
            AudioDownloadManager.formatBytes(cachedDownloadedBytes)
        )
        binding.btnDeleteDownloads.isEnabled = cachedAllRecitersBytes > 0L
        binding.btnDeleteDownloads.alpha = if (cachedAllRecitersBytes > 0L) 1.0f else 0.45f

        binding.btnDownloadCurrentJuz.text = if (cachedJuzNeedBytes == 0L && currentJuzSurahs.isNotEmpty()) {
            "${currentJuzNumber}. Cüz indirildi"
        } else {
            "${getString(R.string.settings_download_current_juz)} (${AudioDownloadManager.formatBytes(cachedJuzNeedBytes)})"
        }

        binding.btnDownloadAll.text = if (cachedAllNeedBytes == 0L && allSurahs.isNotEmpty()) {
            "Tüm Kur'an indirildi"
        } else {
            "${getString(R.string.settings_download_all)} (${AudioDownloadManager.formatBytes(cachedAllNeedBytes)})"
        }
        updateHubSummaries()
    }

    private fun refreshDownloadStats() {
        val rid = prefs.reciterId
        val juzList = currentJuzSurahs
        val allList = allSurahs
        ioExecutor.execute {
            val stats = AudioDownloadManager.getStats(this, rid)
            val totalAllBytes = AudioDownloadManager.getAllDownloadedBytes(this)
            val juzNeed = AudioDownloadManager.requiredBytesForSurahs(this, rid, juzList)
            val allNeed = AudioDownloadManager.requiredBytesForSurahs(this, rid, allList)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                cachedDownloadedCount = stats.downloadedCount
                cachedDownloadedBytes = stats.totalBytes
                cachedAllRecitersBytes = totalAllBytes
                cachedJuzNeedBytes = juzNeed
                cachedAllNeedBytes = allNeed
                applyDownloadStatsUi()
            }
        }
    }

    private fun requestDownload(surahs: List<SurahInfo>) {
        val rid = prefs.reciterId
        ioExecutor.execute {
            val neededBytes = AudioDownloadManager.requiredBytesForSurahs(this, rid, surahs)
            val availableBytes = AudioDownloadManager.getAvailableBytes(this)
            val netType = AudioDownloadManager.getNetworkType(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (neededBytes <= 0L) {
                    refreshDownloadStats()
                    return@runOnUiThread
                }
                val requiredWithBuffer = neededBytes + 50L * 1024L * 1024L
                if (availableBytes < requiredWithBuffer) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.dialog_storage_title)
                        .setMessage(
                            getString(
                                R.string.dialog_storage_msg,
                                AudioDownloadManager.formatBytes(neededBytes),
                                AudioDownloadManager.formatBytes(availableBytes)
                            )
                        )
                        .setPositiveButton(R.string.dialog_ok, null)
                        .show()
                    return@runOnUiThread
                }
                when (netType) {
                    AudioDownloadManager.NetworkType.OFFLINE -> {
                        AlertDialog.Builder(this)
                            .setTitle(R.string.dialog_no_internet_title)
                            .setMessage(R.string.dialog_no_internet_msg)
                            .setPositiveButton(R.string.dialog_ok, null)
                            .show()
                    }
                    AudioDownloadManager.NetworkType.MOBILE_METERED -> {
                        AlertDialog.Builder(this)
                            .setTitle(R.string.dialog_mobile_data_title)
                            .setMessage(
                                getString(
                                    R.string.dialog_mobile_data_msg,
                                    AudioDownloadManager.formatBytes(neededBytes)
                                )
                            )
                            .setPositiveButton(R.string.dialog_continue) { _, _ ->
                                AudioDownloadManager.startDownload(this, rid, surahs)
                            }
                            .setNegativeButton(R.string.dialog_cancel, null)
                            .show()
                    }
                    AudioDownloadManager.NetworkType.WIFI_OR_UNMETERED -> {
                        AudioDownloadManager.startDownload(this, rid, surahs)
                    }
                }
            }
        }
    }

    private fun confirmDeleteDownloads() {
        val totalBytes = cachedAllRecitersBytes
        if (totalBytes <= 0L) return

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(
                getString(
                    R.string.dialog_delete_msg,
                    AudioDownloadManager.formatBytes(totalBytes)
                )
            )
            .setPositiveButton(R.string.dialog_delete_confirm) { _, _ ->
                AudioDownloadManager.deleteAllDownloadsAsync(this) {
                    if (!isFinishing && !isDestroyed) {
                        refreshDownloadStats()
                    }
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    override fun onProgressChanged(state: AudioDownloadManager.ProgressState) {
        if (isFinishing || isDestroyed) return
        if (state.isDownloading) {
            binding.layoutDownloadProgress.visibility = View.VISIBLE
            binding.tvDownloadProgressLabel.text = getString(
                R.string.settings_downloading_progress,
                state.completedSurahs,
                state.totalSurahs,
                state.percent,
                state.formattedEta()
            )
            binding.pbDownload.progress = state.percent
            binding.btnDownloadCurrentJuz.isEnabled = false
            binding.btnDownloadAll.isEnabled = false
            // Only scan disk stats when a full surah actually finishes downloading!
            if (state.completedSurahs != lastCompletedSurahsSeen) {
                lastCompletedSurahsSeen = state.completedSurahs
                refreshDownloadStats()
            }
        } else {
            lastCompletedSurahsSeen = -1
            binding.layoutDownloadProgress.visibility = View.GONE
            binding.btnDownloadCurrentJuz.isEnabled = true
            binding.btnDownloadAll.isEnabled = true
            state.errorMessage?.let { err ->
                AlertDialog.Builder(this)
                    .setTitle(R.string.dialog_no_internet_title)
                    .setMessage(err)
                    .setPositiveButton(R.string.dialog_ok, null)
                    .show()
            }
            refreshDownloadStats()
        }
    }

    companion object {
        const val EXTRA_FOCUS_DOWNLOADS = "extra_focus_downloads"
        private const val STATE_SECTION = "state_settings_section"
    }
}
