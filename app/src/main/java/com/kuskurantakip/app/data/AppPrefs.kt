package com.kuskurantakip.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.FontRes
import com.kuskurantakip.app.R
import java.util.Locale

class AppPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var hasSavedPosition: Boolean
        get() = prefs.getBoolean(KEY_HAS_SAVED, false)
        private set(value) = prefs.edit().putBoolean(KEY_HAS_SAVED, value).apply()

    var lastGlobalIndex: Int
        get() = prefs.getInt(KEY_LAST_GLOBAL_INDEX, 1).coerceIn(1, 6236)
        private set(value) = prefs.edit().putInt(KEY_LAST_GLOBAL_INDEX, value.coerceIn(1, 6236)).apply()

    var lastWordIndex: Int
        get() = prefs.getInt(KEY_LAST_WORD_INDEX, 0).coerceAtLeast(0)
        private set(value) = prefs.edit().putInt(KEY_LAST_WORD_INDEX, value.coerceAtLeast(0)).apply()

    fun savePosition(globalIndex: Int, wordIndex: Int) {
        prefs.edit()
            .putBoolean(KEY_HAS_SAVED, true)
            .putInt(KEY_LAST_GLOBAL_INDEX, globalIndex.coerceIn(1, 6236))
            .putInt(KEY_LAST_WORD_INDEX, wordIndex.coerceAtLeast(0))
            .apply()
    }

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()

    var themeMode: Int
        get() = prefs.getInt(KEY_THEME_MODE, THEME_LIGHT).coerceIn(THEME_LIGHT, THEME_SYSTEM)
        set(value) = prefs.edit().putInt(KEY_THEME_MODE, value.coerceIn(THEME_LIGHT, THEME_SYSTEM)).apply()

    // Default: Klasik Mushaf Sayfası
    var viewMode: Int
        get() = prefs.getInt(KEY_VIEW_MODE, VIEW_MUSHAF_PAGE).coerceIn(VIEW_AYAH_BY_AYAH, VIEW_MUSHAF_PAGE)
        set(value) = prefs.edit().putInt(KEY_VIEW_MODE, value.coerceIn(VIEW_AYAH_BY_AYAH, VIEW_MUSHAF_PAGE)).apply()

    // Default: Türkçe anlam kapalı
    var showTurkishMeal: Boolean
        get() = prefs.getBoolean(KEY_SHOW_MEAL, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_MEAL, value).apply()

    var mealFontSizeLevel: Int
        get() = prefs.getInt(KEY_MEAL_FONT_SIZE, MEAL_MEDIUM).coerceIn(MEAL_SMALL, MEAL_LARGE)
        set(value) = prefs.edit().putInt(KEY_MEAL_FONT_SIZE, value.coerceIn(MEAL_SMALL, MEAL_LARGE)).apply()

    // App UI Language: "" = System default (auto), or "tr","en","de","fr","id","ru","az","bs"
    var appLanguageTag: String
        get() {
            val saved = prefs.getString(KEY_APP_LANGUAGE, LANG_AUTO) ?: LANG_AUTO
            return if (saved in VALID_LANG_TAGS) saved else LANG_AUTO
        }
        set(value) {
            val clean = if (value in VALID_LANG_TAGS) value else LANG_AUTO
            prefs.edit().putString(KEY_APP_LANGUAGE, clean).apply()
        }

    fun effectiveLanguageCode(): String {
        val tag = appLanguageTag
        if (tag.isNotBlank()) return tag
        return when (Locale.getDefault().language.lowercase(Locale.US)) {
            "in", "id" -> LANG_ID
            "tr" -> LANG_TR
            "en" -> LANG_EN
            "de" -> LANG_DE
            "fr" -> LANG_FR
            "ru" -> LANG_RU
            "az" -> LANG_AZ
            "bs", "hr", "sr" -> LANG_BS
            "ar" -> LANG_AR
            "ur" -> LANG_UR
            "hi" -> LANG_HI
            "bn" -> LANG_BN
            "fa" -> LANG_FA
            "ha" -> LANG_HA
            "uz" -> LANG_UZ
            "ms" -> LANG_MS
            "kk" -> LANG_KK
            else -> LANG_TR
        }
    }

    fun appLanguageDisplayName(autoLabel: String = "Otomatik"): String = when (appLanguageTag) {
        LANG_TR -> "Türkçe"
        LANG_EN -> "English"
        LANG_AR -> "العربية"
        LANG_UR -> "اردو"
        LANG_HI -> "हिन्दी"
        LANG_BN -> "বাংলা"
        LANG_FA -> "فارسی"
        LANG_ID -> "Bahasa Indonesia"
        LANG_MS -> "Bahasa Melayu"
        LANG_DE -> "Deutsch"
        LANG_FR -> "Français"
        LANG_RU -> "Русский"
        LANG_UZ -> "Oʻzbekcha"
        LANG_KK -> "Қазақша"
        LANG_AZ -> "Azərbaycan"
        LANG_BS -> "Bosanski"
        LANG_HA -> "Hausa"
        else -> autoLabel
    }

    // Meal Source across 8 languages (3 Turkish + 7 international offline translations)
    var mealSourceId: Int
        get() {
            val fallback = defaultMealSourceForTag(appLanguageTag)
            val saved = prefs.getInt(KEY_MEAL_SOURCE, fallback)
            return if (saved in VALID_MEAL_SOURCES) saved else fallback
        }
        set(value) {
            val fallback = defaultMealSourceForTag(appLanguageTag)
            prefs.edit().putInt(
                KEY_MEAL_SOURCE,
                if (value in VALID_MEAL_SOURCES) value else fallback
            ).apply()
        }

    fun mealSourceDisplayName(): String = when (mealSourceId) {
        MEAL_SOURCE_ELMALILI -> "Elmalılı Hamdi Yazır"
        MEAL_SOURCE_PIRIS -> "Şaban Piriş"
        MEAL_SOURCE_EN_SAHIH -> "English (Sahih Int.)"
        MEAL_SOURCE_DE_BUBENHEIM -> "Deutsch (Bubenheim)"
        MEAL_SOURCE_FR_HAMIDULLAH -> "Français (Hamidullah)"
        MEAL_SOURCE_ID_KEMENAG -> "Bahasa Indonesia (Kemenag)"
        MEAL_SOURCE_RU_KULIEV -> "Русский (Кулиев)"
        MEAL_SOURCE_AZ_MUSAYEV -> "Azərbaycan (Musayev)"
        MEAL_SOURCE_BS_KORKUT -> "Bosanski (Korkut)"
        MEAL_SOURCE_AR_MUYASSAR -> "العربية (التفسير الميسر)"
        MEAL_SOURCE_UR_JUNAGARHI -> "اردو (جوناگڑھی)"
        MEAL_SOURCE_HI_AZIZUL -> "हिन्दी (अज़ीज़ुल हक़)"
        MEAL_SOURCE_BN_TAISIRUL -> "বাংলা (তাইসিরুল কুরআন)"
        MEAL_SOURCE_FA_ISLAMHOUSE -> "فارسی (IslamHouse)"
        MEAL_SOURCE_HA_GUMI -> "Hausa (Abubakar Gumi)"
        MEAL_SOURCE_UZ_SODIK -> "Oʻzbekcha (Muhammad Sodiq)"
        MEAL_SOURCE_MS_BASMEIH -> "Bahasa Melayu (Basmeih)"
        MEAL_SOURCE_KK_ALTAI -> "Қазақша (Халифа Алтай)"
        else -> "Diyanet İşleri"
    }

    fun mealFontSizeSp(): Float = when (mealFontSizeLevel) {
        MEAL_SMALL -> 15f
        MEAL_LARGE -> 22f
        else -> 18f
    }

    // 6 SIL OFL Arabic fonts: 0=Noto (default), 1=Scheherazade, 2=Harmattan, 3=Amiri Quran, 4=Amiri, 5=Lateef
    var fontFamily: Int
        get() = prefs.getInt(KEY_FONT_FAMILY_V2, FONT_NOTO_NASKH).coerceIn(FONT_NOTO_NASKH, FONT_LATEEF)
        set(value) = prefs.edit().putInt(KEY_FONT_FAMILY_V2, value.coerceIn(FONT_NOTO_NASKH, FONT_LATEEF)).apply()

    @FontRes
    fun fontResId(): Int = when (fontFamily) {
        FONT_SCHEHERAZADE -> R.font.scheherazade_new
        FONT_HARMATTAN -> R.font.harmattan
        FONT_AMIRI_QURAN -> R.font.amiri_quran
        FONT_AMIRI_REGULAR -> R.font.amiri_regular
        FONT_LATEEF -> R.font.lateef_regular
        else -> R.font.noto_naskh_arabic
    }

    fun lineSpacingMultiplier(): Float = when (fontFamily) {
        FONT_SCHEHERAZADE -> 1.28f
        FONT_HARMATTAN -> 1.32f
        FONT_AMIRI_QURAN -> 1.50f
        FONT_AMIRI_REGULAR -> 1.40f
        FONT_LATEEF -> 1.22f
        else -> 1.45f
    }

    fun fontDisplayName(ctx: Context): String = when (fontFamily) {
        FONT_SCHEHERAZADE -> ctx.getString(R.string.settings_font_scheherazade)
        FONT_HARMATTAN -> ctx.getString(R.string.settings_font_harmattan)
        FONT_AMIRI_QURAN -> ctx.getString(R.string.settings_font_amiri_quran)
        FONT_AMIRI_REGULAR -> ctx.getString(R.string.settings_font_amiri_regular)
        FONT_LATEEF -> ctx.getString(R.string.settings_font_lateef)
        else -> ctx.getString(R.string.settings_font_noto)
    }

    fun fontSizeDisplayName(ctx: Context): String = when (fontSizeLevel) {
        FONT_SMALL -> ctx.getString(R.string.settings_font_small)
        FONT_LARGE -> ctx.getString(R.string.settings_font_large)
        FONT_XLARGE -> ctx.getString(R.string.settings_font_xlarge)
        else -> ctx.getString(R.string.settings_font_normal)
    }

    fun viewModeDisplayName(ctx: Context): String =
        if (viewMode == VIEW_MUSHAF_PAGE) ctx.getString(R.string.settings_view_mushaf)
        else ctx.getString(R.string.settings_view_ayah)

    fun reciterDisplayName(): String = when (reciterId) {
        RECITER_ALAFASY -> "Mişari Raşid el-Afasi"
        RECITER_HUSARY -> "Mahmud Halil el-Husari"
        RECITER_ABDULBASET -> "Abdulbasit Abdussamed"
        RECITER_SUDAIS -> "Abdurrahman es-Sudeys"
        RECITER_SHURAIM -> "Suud eş-Şureym"
        else -> "Mahir el-Muaykili"
    }

    fun speedDisplayName(ctx: Context): String = when (speedLevel) {
        SPEED_SLOW -> ctx.getString(R.string.settings_speed_slow)
        SPEED_FAST -> ctx.getString(R.string.settings_speed_fast)
        else -> ctx.getString(R.string.settings_speed_normal)
    }

    fun themeDisplayName(ctx: Context): String = when (themeMode) {
        THEME_DARK -> ctx.getString(R.string.settings_theme_dark)
        THEME_SYSTEM -> ctx.getString(R.string.settings_theme_system)
        else -> ctx.getString(R.string.settings_theme_light)
    }

    // 4 font size levels: Küçük (24sp), Normal (30sp, default), Büyük (38sp), Çok Büyük (46sp)
    var fontSizeLevel: Int
        get() = prefs.getInt(KEY_FONT_SIZE_V2, FONT_NORMAL).coerceIn(FONT_SMALL, FONT_XLARGE)
        set(value) = prefs.edit().putInt(KEY_FONT_SIZE_V2, value.coerceIn(FONT_SMALL, FONT_XLARGE)).apply()

    fun fontSizeSp(): Float = when (fontSizeLevel) {
        FONT_SMALL -> 24f
        FONT_LARGE -> 38f
        FONT_XLARGE -> 46f
        else -> 30f
    }

    // Verified Hafs word-level reciters: 102 (Maher default, MP3Quran v4 99.9%), 7, 6, 2, 3, 10 (Quran.com QDC)
    var reciterId: Int
        get() {
            val saved = prefs.getInt(KEY_RECITER_ID, RECITER_MAHER)
            return if (saved in VALID_RECITERS) saved else RECITER_MAHER
        }
        set(value) = prefs.edit().putInt(KEY_RECITER_ID, if (value in VALID_RECITERS) value else RECITER_MAHER).apply()

    var audioMode: Int
        get() = prefs.getInt(KEY_AUDIO_MODE, AUDIO_STREAM)
        set(value) = prefs.edit().putInt(KEY_AUDIO_MODE, value).apply()

    // 3 playback speed levels: Yavaş (0.85x), Normal (1.0x), Hızlı (1.18x)
    var speedLevel: Int
        get() = prefs.getInt(KEY_SPEED_LEVEL, SPEED_NORMAL).coerceIn(SPEED_SLOW, SPEED_FAST)
        set(value) = prefs.edit().putInt(KEY_SPEED_LEVEL, value.coerceIn(SPEED_SLOW, SPEED_FAST)).apply()

    fun playbackSpeed(): Float = when (speedLevel) {
        SPEED_SLOW -> 0.85f
        SPEED_FAST -> 1.18f
        else -> 1.0f
    }

    companion object {
        private const val PREFS_NAME = "kus_kuran_takip_prefs"
        private const val KEY_HAS_SAVED = "has_saved_position"
        private const val KEY_LAST_GLOBAL_INDEX = "last_global_index"
        private const val KEY_LAST_WORD_INDEX = "last_word_index"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_VIEW_MODE = "view_mode"
        private const val KEY_SHOW_MEAL = "show_turkish_meal"
        private const val KEY_MEAL_FONT_SIZE = "meal_font_size"
        private const val KEY_MEAL_SOURCE = "meal_source_id"
        private const val KEY_FONT_FAMILY_V2 = "font_family_v2"
        private const val KEY_FONT_SIZE_V2 = "font_size_level_v2"
        private const val KEY_RECITER_ID = "reciter_id"
        private const val KEY_AUDIO_MODE = "audio_mode"
        private const val KEY_SPEED_LEVEL = "speed_level"
        private const val KEY_APP_LANGUAGE = "app_language_tag"

        const val LANG_AUTO = ""
        const val LANG_TR = "tr"
        const val LANG_EN = "en"
        const val LANG_DE = "de"
        const val LANG_FR = "fr"
        const val LANG_ID = "id"
        const val LANG_RU = "ru"
        const val LANG_AZ = "az"
        const val LANG_BS = "bs"
        const val LANG_AR = "ar"
        const val LANG_UR = "ur"
        const val LANG_HI = "hi"
        const val LANG_BN = "bn"
        const val LANG_FA = "fa"
        const val LANG_HA = "ha"
        const val LANG_UZ = "uz"
        const val LANG_MS = "ms"
        const val LANG_KK = "kk"

        private val VALID_LANG_TAGS = arrayOf(
            LANG_AUTO, LANG_TR, LANG_EN, LANG_DE, LANG_FR, LANG_ID, LANG_RU, LANG_AZ, LANG_BS,
            LANG_AR, LANG_UR, LANG_HI, LANG_BN, LANG_FA, LANG_HA, LANG_UZ, LANG_MS, LANG_KK
        )

        const val THEME_LIGHT = 0
        const val THEME_DARK = 1
        const val THEME_SYSTEM = 2

        const val VIEW_AYAH_BY_AYAH = 0
        const val VIEW_MUSHAF_PAGE = 1

        const val MEAL_SMALL = 0
        const val MEAL_MEDIUM = 1
        const val MEAL_LARGE = 2

        const val MEAL_SOURCE_DIYANET = 77
        const val MEAL_SOURCE_ELMALILI = 52
        const val MEAL_SOURCE_PIRIS = 112
        const val MEAL_SOURCE_EN_SAHIH = 20
        const val MEAL_SOURCE_DE_BUBENHEIM = 27
        const val MEAL_SOURCE_FR_HAMIDULLAH = 31
        const val MEAL_SOURCE_ID_KEMENAG = 33
        const val MEAL_SOURCE_RU_KULIEV = 45
        const val MEAL_SOURCE_AZ_MUSAYEV = 75
        const val MEAL_SOURCE_BS_KORKUT = 126
        const val MEAL_SOURCE_AR_MUYASSAR = 16
        const val MEAL_SOURCE_UR_JUNAGARHI = 54
        const val MEAL_SOURCE_HI_AZIZUL = 122
        const val MEAL_SOURCE_BN_TAISIRUL = 161
        const val MEAL_SOURCE_FA_ISLAMHOUSE = 135
        const val MEAL_SOURCE_HA_GUMI = 32
        const val MEAL_SOURCE_UZ_SODIK = 127
        const val MEAL_SOURCE_MS_BASMEIH = 39
        const val MEAL_SOURCE_KK_ALTAI = 113

        private val VALID_MEAL_SOURCES = intArrayOf(
            MEAL_SOURCE_DIYANET,
            MEAL_SOURCE_ELMALILI,
            MEAL_SOURCE_PIRIS,
            MEAL_SOURCE_EN_SAHIH,
            MEAL_SOURCE_DE_BUBENHEIM,
            MEAL_SOURCE_FR_HAMIDULLAH,
            MEAL_SOURCE_ID_KEMENAG,
            MEAL_SOURCE_RU_KULIEV,
            MEAL_SOURCE_AZ_MUSAYEV,
            MEAL_SOURCE_BS_KORKUT,
            MEAL_SOURCE_AR_MUYASSAR,
            MEAL_SOURCE_UR_JUNAGARHI,
            MEAL_SOURCE_HI_AZIZUL,
            MEAL_SOURCE_BN_TAISIRUL,
            MEAL_SOURCE_FA_ISLAMHOUSE,
            MEAL_SOURCE_HA_GUMI,
            MEAL_SOURCE_UZ_SODIK,
            MEAL_SOURCE_MS_BASMEIH,
            MEAL_SOURCE_KK_ALTAI
        )

        fun defaultMealSourceForTag(langTag: String): Int {
            val code = if (langTag.isNotBlank()) langTag.lowercase(Locale.US)
            else Locale.getDefault().language.lowercase(Locale.US)
            return when (code) {
                "tr" -> MEAL_SOURCE_DIYANET
                "en" -> MEAL_SOURCE_EN_SAHIH
                "de" -> MEAL_SOURCE_DE_BUBENHEIM
                "fr" -> MEAL_SOURCE_FR_HAMIDULLAH
                "in", "id" -> MEAL_SOURCE_ID_KEMENAG
                "ru" -> MEAL_SOURCE_RU_KULIEV
                "az" -> MEAL_SOURCE_AZ_MUSAYEV
                "bs", "hr", "sr" -> MEAL_SOURCE_BS_KORKUT
                "ar" -> MEAL_SOURCE_AR_MUYASSAR
                "ur" -> MEAL_SOURCE_UR_JUNAGARHI
                "hi" -> MEAL_SOURCE_HI_AZIZUL
                "bn" -> MEAL_SOURCE_BN_TAISIRUL
                "fa" -> MEAL_SOURCE_FA_ISLAMHOUSE
                "ha" -> MEAL_SOURCE_HA_GUMI
                "uz" -> MEAL_SOURCE_UZ_SODIK
                "ms" -> MEAL_SOURCE_MS_BASMEIH
                "kk" -> MEAL_SOURCE_KK_ALTAI
                else -> MEAL_SOURCE_DIYANET
            }
        }

        fun defaultMealSourceForLocale(): Int = defaultMealSourceForTag(LANG_AUTO)

        const val FONT_NOTO_NASKH = 0
        const val FONT_SCHEHERAZADE = 1
        const val FONT_HARMATTAN = 2
        const val FONT_AMIRI_QURAN = 3
        const val FONT_AMIRI_REGULAR = 4
        const val FONT_LATEEF = 5

        const val FONT_SMALL = 0
        const val FONT_NORMAL = 1
        const val FONT_LARGE = 2
        const val FONT_XLARGE = 3

        const val RECITER_MAHER = 102
        const val RECITER_ALAFASY = 7
        const val RECITER_HUSARY = 6
        const val RECITER_ABDULBASET = 2
        const val RECITER_SUDAIS = 3
        const val RECITER_SHURAIM = 10

        private val VALID_RECITERS = intArrayOf(
            RECITER_MAHER,
            RECITER_ALAFASY,
            RECITER_HUSARY,
            RECITER_ABDULBASET,
            RECITER_SUDAIS,
            RECITER_SHURAIM
        )

        const val AUDIO_STREAM = 0
        const val AUDIO_OFFLINE = 1

        const val SPEED_SLOW = 0
        const val SPEED_NORMAL = 1
        const val SPEED_FAST = 2
    }
}
