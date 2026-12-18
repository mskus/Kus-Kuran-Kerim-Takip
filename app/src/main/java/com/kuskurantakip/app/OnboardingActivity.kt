package com.kuskurantakip.app

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.kuskurantakip.app.data.AppPrefs
import com.kuskurantakip.app.data.LocaleHelper
import com.kuskurantakip.app.databinding.ActivityOnboardingBinding
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var prefs: AppPrefs
    private var currentStep = 0 // 0..4

    private val sampleAudioExecutor = Executors.newSingleThreadExecutor()
    private val sampleGen = AtomicInteger(0)
    @Volatile
    private var samplePlayer: MediaPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stopSampleRunnable = Runnable { stopSampleAudio() }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPrefs(this)
        setupClicks()
        renderStep()
    }

    override fun onPause() {
        super.onPause()
        stopSampleAudio()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopSampleAudio()
        sampleAudioExecutor.shutdown()
    }

    private fun setupClicks() {
        binding.btnSkip.setOnClickListener { finishOnboarding() }

        binding.btnPrevStep.setOnClickListener {
            if (currentStep > 0) {
                stopSampleAudio()
                currentStep--
                renderStep()
            }
        }
        binding.btnNextStep.setOnClickListener {
            stopSampleAudio()
            if (currentStep < 4) {
                currentStep++
                renderStep()
            } else {
                finishOnboarding()
            }
        }

        // Step 1: Font size (4 levels)
        binding.btnObSizeSmall.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_SMALL; renderSelections() }
        binding.btnObSizeNormal.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_NORMAL; renderSelections() }
        binding.btnObSizeLarge.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_LARGE; renderSelections() }
        binding.btnObSizeXLarge.setOnClickListener { prefs.fontSizeLevel = AppPrefs.FONT_XLARGE; renderSelections() }

        // Step 2: 6 Arabic Fonts (3 shown + Show More)
        binding.btnObFontNoto.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_NOTO_NASKH; renderSelections() }
        binding.btnObFontScheherazade.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_SCHEHERAZADE; renderSelections() }
        binding.btnObFontHarmattan.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_HARMATTAN; renderSelections() }
        binding.btnObFontAmiriQuran.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_AMIRI_QURAN; renderSelections() }
        binding.btnObFontAmiriRegular.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_AMIRI_REGULAR; renderSelections() }
        binding.btnObFontLateef.setOnClickListener { prefs.fontFamily = AppPrefs.FONT_LATEEF; renderSelections() }
        binding.btnObToggleMoreFonts.setOnClickListener {
            val showing = binding.groupObMoreFonts.visibility == View.VISIBLE
            binding.groupObMoreFonts.visibility = if (showing) View.GONE else View.VISIBLE
            binding.btnObToggleMoreFonts.setText(
                if (showing) R.string.settings_show_more_fonts else R.string.settings_show_less_fonts
            )
        }

        // Step 3: View Mode
        binding.optObMushaf.setOnClickListener { prefs.viewMode = AppPrefs.VIEW_MUSHAF_PAGE; renderSelections() }
        binding.optObAyah.setOnClickListener { prefs.viewMode = AppPrefs.VIEW_AYAH_BY_AYAH; renderSelections() }

        // Step 4: Turkish Meal
        binding.btnObMealOff.setOnClickListener { prefs.showTurkishMeal = false; renderSelections() }
        binding.btnObMealOn.setOnClickListener { prefs.showTurkishMeal = true; renderSelections() }

        // Step 5: 6 verified word-level reciters (Maher first + Show More)
        binding.optObMaher.setOnClickListener { selectAndPreviewReciter(AppPrefs.RECITER_MAHER) }
        binding.optObAlafasy.setOnClickListener { selectAndPreviewReciter(AppPrefs.RECITER_ALAFASY) }
        binding.optObHusary.setOnClickListener { selectAndPreviewReciter(AppPrefs.RECITER_HUSARY) }
        binding.optObAbdulbaset.setOnClickListener { selectAndPreviewReciter(AppPrefs.RECITER_ABDULBASET) }
        binding.optObSudais.setOnClickListener { selectAndPreviewReciter(AppPrefs.RECITER_SUDAIS) }
        binding.optObShuraim.setOnClickListener { selectAndPreviewReciter(AppPrefs.RECITER_SHURAIM) }
        binding.btnObToggleMoreReciters.setOnClickListener {
            val showing = binding.groupObMoreReciters.visibility == View.VISIBLE
            binding.groupObMoreReciters.visibility = if (showing) View.GONE else View.VISIBLE
            binding.btnObToggleMoreReciters.setText(
                if (showing) R.string.settings_show_more_reciters else R.string.settings_show_less_reciters
            )
        }
        binding.tvSampleStatus.setOnClickListener { stopSampleAudio() }
    }

    private fun selectAndPreviewReciter(reciterId: Int) {
        prefs.reciterId = reciterId
        renderSelections()
        playOfflineSample(reciterId)
    }

    private fun renderStep() {
        binding.tvStepCounter.text = getString(R.string.onboarding_step_counter, currentStep + 1)
        binding.pbStep.progress = currentStep + 1

        binding.panelPreview.visibility = if (currentStep == 0 || currentStep == 1) View.VISIBLE else View.GONE
        binding.stepFontSize.visibility = if (currentStep == 0) View.VISIBLE else View.GONE
        binding.stepFontFamily.visibility = if (currentStep == 1) View.VISIBLE else View.GONE
        binding.stepViewMode.visibility = if (currentStep == 2) View.VISIBLE else View.GONE
        binding.stepMeal.visibility = if (currentStep == 3) View.VISIBLE else View.GONE
        binding.stepReciter.visibility = if (currentStep == 4) View.VISIBLE else View.GONE

        when (currentStep) {
            0 -> {
                binding.tvStepQuestion.text = getString(R.string.onboarding_q1)
                binding.tvStepHint.text = getString(R.string.onboarding_h1)
            }
            1 -> {
                binding.tvStepQuestion.text = getString(R.string.onboarding_q2)
                binding.tvStepHint.text = getString(R.string.onboarding_h2)
            }
            2 -> {
                binding.tvStepQuestion.text = getString(R.string.onboarding_q3)
                binding.tvStepHint.text = getString(R.string.onboarding_h3)
            }
            3 -> {
                binding.tvStepQuestion.text = getString(R.string.onboarding_q4)
                binding.tvStepHint.text = getString(R.string.onboarding_h4)
            }
            4 -> {
                binding.tvStepQuestion.text = getString(R.string.onboarding_q5)
                binding.tvStepHint.text = getString(R.string.onboarding_h5)
            }
        }

        binding.btnPrevStep.visibility = if (currentStep > 0) View.VISIBLE else View.GONE
        binding.btnNextStep.text = if (currentStep == 4) {
            getString(R.string.onboarding_finish)
        } else {
            getString(R.string.onboarding_next)
        }

        renderSelections()
    }

    private fun renderSelections() {
        binding.btnObSizeSmall.isSelected = prefs.fontSizeLevel == AppPrefs.FONT_SMALL
        binding.btnObSizeNormal.isSelected = prefs.fontSizeLevel == AppPrefs.FONT_NORMAL
        binding.btnObSizeLarge.isSelected = prefs.fontSizeLevel == AppPrefs.FONT_LARGE
        binding.btnObSizeXLarge.isSelected = prefs.fontSizeLevel == AppPrefs.FONT_XLARGE

        binding.btnObFontNoto.isSelected = prefs.fontFamily == AppPrefs.FONT_NOTO_NASKH
        binding.btnObFontScheherazade.isSelected = prefs.fontFamily == AppPrefs.FONT_SCHEHERAZADE
        binding.btnObFontHarmattan.isSelected = prefs.fontFamily == AppPrefs.FONT_HARMATTAN
        binding.btnObFontAmiriQuran.isSelected = prefs.fontFamily == AppPrefs.FONT_AMIRI_QURAN
        binding.btnObFontAmiriRegular.isSelected = prefs.fontFamily == AppPrefs.FONT_AMIRI_REGULAR
        binding.btnObFontLateef.isSelected = prefs.fontFamily == AppPrefs.FONT_LATEEF

        val isMushaf = prefs.viewMode == AppPrefs.VIEW_MUSHAF_PAGE
        binding.optObMushaf.isSelected = isMushaf
        binding.optObAyah.isSelected = !isMushaf
        binding.previewViewMushaf.visibility = if (isMushaf) View.VISIBLE else View.GONE
        binding.previewViewAyah.visibility = if (isMushaf) View.GONE else View.VISIBLE

        val mealOn = prefs.showTurkishMeal
        binding.btnObMealOff.isSelected = !mealOn
        binding.btnObMealOn.isSelected = mealOn
        binding.tvMealSampleTr.visibility = if (mealOn) View.VISIBLE else View.GONE

        val rid = prefs.reciterId
        binding.optObMaher.isSelected = rid == AppPrefs.RECITER_MAHER
        binding.optObAlafasy.isSelected = rid == AppPrefs.RECITER_ALAFASY
        binding.optObHusary.isSelected = rid == AppPrefs.RECITER_HUSARY
        binding.optObAbdulbaset.isSelected = rid == AppPrefs.RECITER_ABDULBASET
        binding.optObSudais.isSelected = rid == AppPrefs.RECITER_SUDAIS
        binding.optObShuraim.isSelected = rid == AppPrefs.RECITER_SHURAIM

        val tf = ResourcesCompat.getFont(this, prefs.fontResId())
        val lineMult = prefs.lineSpacingMultiplier()
        binding.tvPreviewAyah.typeface = tf
        binding.tvPreviewAyah.setTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.fontSizeSp())
        binding.tvPreviewAyah.setLineSpacing(0f, lineMult)
        binding.tvViewSampleMushaf.typeface = tf
        binding.tvViewSampleMushaf.setLineSpacing(0f, lineMult)
        binding.tvViewSampleAyah1.typeface = tf
        binding.tvViewSampleAyah1.setLineSpacing(0f, lineMult)
        binding.tvViewSampleAyah2.typeface = tf
        binding.tvViewSampleAyah2.setLineSpacing(0f, lineMult)
        binding.tvMealSampleAyah.typeface = tf
        binding.tvMealSampleAyah.setLineSpacing(0f, lineMult)
    }

    private fun playOfflineSample(reciterId: Int) {
        val gen = sampleGen.incrementAndGet()
        mainHandler.removeCallbacks(stopSampleRunnable)
        val rawRes = rawSampleResFor(reciterId)
        val volWarning = lowVolumeWarningText()
        binding.tvSampleStatus.visibility = View.VISIBLE
        binding.tvSampleStatus.text = volWarning ?: getString(R.string.onboarding_sample_playing)

        sampleAudioExecutor.execute {
            releaseSamplePlayerSync()
            if (gen != sampleGen.get() || isFinishing || isDestroyed) return@execute
            try {
                val mp = MediaPlayer.create(applicationContext, rawRes)
                if (mp == null) {
                    mainHandler.post {
                        if (gen == sampleGen.get() && ::binding.isInitialized) {
                            binding.tvSampleStatus.visibility = View.VISIBLE
                            binding.tvSampleStatus.text = getString(R.string.onboarding_sample_error)
                        }
                    }
                    return@execute
                }
                if (gen != sampleGen.get() || isFinishing || isDestroyed) {
                    try { mp.release() } catch (_: Exception) {}
                    return@execute
                }
                samplePlayer = mp
                mp.setOnCompletionListener { stopSampleAudio() }
                mp.start()
                mainHandler.post {
                    if (gen == sampleGen.get() && !isFinishing && !isDestroyed) {
                        mainHandler.postDelayed(stopSampleRunnable, SAMPLE_DURATION_MS)
                    }
                }
            } catch (_: Exception) {
                releaseSamplePlayerSync()
                mainHandler.post {
                    if (gen == sampleGen.get() && ::binding.isInitialized) {
                        binding.tvSampleStatus.visibility = View.VISIBLE
                        binding.tvSampleStatus.text = getString(R.string.onboarding_sample_error)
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
            binding.tvSampleStatus.visibility = View.GONE
        }
        if (!sampleAudioExecutor.isShutdown) {
            sampleAudioExecutor.execute { releaseSamplePlayerSync() }
        } else {
            releaseSamplePlayerSync()
        }
    }

    private fun finishOnboarding() {
        stopSampleAudio()
        prefs.onboardingCompleted = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        private const val SAMPLE_DURATION_MS = 30_000L

        fun rawSampleResFor(reciterId: Int): Int = when (reciterId) {
            AppPrefs.RECITER_ALAFASY -> R.raw.sample_reciter_7
            AppPrefs.RECITER_HUSARY -> R.raw.sample_reciter_6
            AppPrefs.RECITER_ABDULBASET -> R.raw.sample_reciter_2
            AppPrefs.RECITER_SUDAIS -> R.raw.sample_reciter_3
            AppPrefs.RECITER_SHURAIM -> R.raw.sample_reciter_10
            else -> R.raw.sample_reciter_102
        }
    }
}
