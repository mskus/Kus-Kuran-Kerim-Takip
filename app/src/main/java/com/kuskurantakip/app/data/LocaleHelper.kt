package com.kuskurantakip.app.data

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * Reliable per-app locale wrapper that works consistently across Android 7 through Android 16,
 * independent of OEM LocaleManager quirks.
 */
object LocaleHelper {

    fun wrap(base: Context): Context {
        val prefs = base.getSharedPreferences("kus_kuran_takip_prefs", Context.MODE_PRIVATE)
        val tag = prefs.getString("app_language_tag", "") ?: ""
        if (tag.isBlank()) {
            return base
        }
        val locale = localeForTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    fun localeForTag(tag: String): Locale {
        return when (tag.lowercase(Locale.US)) {
            "id", "in" -> Locale.forLanguageTag("id")
            else -> Locale.forLanguageTag(tag)
        }
    }
}
