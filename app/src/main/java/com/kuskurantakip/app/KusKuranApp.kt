package com.kuskurantakip.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.kuskurantakip.app.data.AppPrefs

class KusKuranApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = AppPrefs(this)
        applyNightMode(prefs.themeMode)
    }

    companion object {
        fun applyNightMode(themeMode: Int) {
            val mode = when (themeMode) {
                AppPrefs.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
                AppPrefs.THEME_SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> AppCompatDelegate.MODE_NIGHT_NO
            }
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    }
}
