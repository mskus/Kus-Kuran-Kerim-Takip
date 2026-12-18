package com.kuskurantakip.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.kuskurantakip.app.data.AppPrefs
import com.kuskurantakip.app.data.JuzInfo
import com.kuskurantakip.app.data.LocaleHelper
import com.kuskurantakip.app.data.QuranDatabase
import com.kuskurantakip.app.databinding.ActivityMainBinding
import com.kuskurantakip.app.ui.JuzListAdapter
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPrefs
    private lateinit var db: QuranDatabase
    private lateinit var adapter: JuzListAdapter

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var hasScrolledToSaved = false
    private var appliedLangTag: String = ""
    private var currentResumeState: JuzListAdapter.ResumeState =
        JuzListAdapter.ResumeState(false, 1, 1, 1, 1, 0)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPrefs(this)
        appliedLangTag = prefs.appLanguageTag
        if (!prefs.onboardingCompleted) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = QuranDatabase.getInstance(this)

        adapter = JuzListAdapter(
            onResumeClick = {
                val state = currentResumeState
                openReading(
                    juzNumber = state.juzNumber,
                    globalIndex = state.globalIndex,
                    wordIndex = if (state.hasSaved) prefs.lastWordIndex else 0
                )
            },
            onJuzClick = { juz ->
                val state = currentResumeState
                if (state.hasSaved && state.juzNumber == juz.juzNumber) {
                    openReading(juz.juzNumber, state.globalIndex, prefs.lastWordIndex)
                } else {
                    openReading(juz.juzNumber, juz.startGlobalIndex, 0)
                }
            }
        )

        binding.btnHomeDownload.setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java).apply {
                putExtra(SettingsActivity.EXTRA_FOCUS_DOWNLOADS, true)
            }
            startActivity(intent)
        }
        binding.btnHomeSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.rvJuzList.setHasFixedSize(true)
        binding.rvJuzList.setItemViewCacheSize(4)
        binding.rvJuzList.layoutManager = LinearLayoutManager(this)
        binding.rvJuzList.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        if (appliedLangTag != prefs.appLanguageTag) {
            recreate()
            return
        }
        loadHomeData()
    }

    private fun loadHomeData() {
        ioExecutor.execute {
            val juzList: List<JuzInfo> = db.getAllJuz()
            val hasSaved = prefs.hasSavedPosition
            val savedGlobal = prefs.lastGlobalIndex
            val summary = if (hasSaved) db.getAyahSummaryByGlobalIndex(savedGlobal) else null

            val resume = if (hasSaved && summary != null) {
                JuzListAdapter.ResumeState(
                    hasSaved = true,
                    juzNumber = summary.juzNumber,
                    surahId = summary.surahId,
                    ayahNumber = summary.ayahNumber,
                    globalIndex = summary.globalIndex,
                    pageNumber = summary.pageNumber
                )
            } else {
                JuzListAdapter.ResumeState(
                    hasSaved = false,
                    juzNumber = 1,
                    surahId = 1,
                    ayahNumber = 1,
                    globalIndex = 1,
                    pageNumber = 0
                )
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                currentResumeState = resume
                adapter.submitData(juzList, resume)

                if (!hasScrolledToSaved && resume.hasSaved && resume.juzNumber > 2) {
                    hasScrolledToSaved = true
                    val targetPos = resume.juzNumber // position 0 is resume header, juz N is at index N
                    (binding.rvJuzList.layoutManager as? LinearLayoutManager)
                        ?.scrollToPositionWithOffset(targetPos, 160)
                }
            }
        }
    }

    private fun openReading(juzNumber: Int, globalIndex: Int, wordIndex: Int) {
        val intent = Intent(this, ReadingActivity::class.java).apply {
            putExtra(ReadingActivity.EXTRA_JUZ_NUMBER, juzNumber)
            putExtra(ReadingActivity.EXTRA_GLOBAL_INDEX, globalIndex)
            putExtra(ReadingActivity.EXTRA_WORD_INDEX, wordIndex)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdown()
    }
}
