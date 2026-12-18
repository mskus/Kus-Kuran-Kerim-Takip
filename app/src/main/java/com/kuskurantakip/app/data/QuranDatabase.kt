package com.kuskurantakip.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class QuranDatabase private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val dbFile: File = appContext.getDatabasePath(DB_NAME)

    @Volatile
    private var db: SQLiteDatabase? = null

    @Synchronized
    private fun openReadOnly(): SQLiteDatabase {
        db?.let { if (it.isOpen) return it }
        ensureCopied()
        val opened = SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        // Low-RAM optimization for older Android 5+ devices (~1MB SQLite page cache)
        try {
            opened.rawQuery("PRAGMA cache_size = -1000", null).close()
            opened.rawQuery("PRAGMA temp_store = MEMORY", null).close()
        } catch (_: Exception) {
        }
        db = opened
        return opened
    }

    private fun ensureCopied() {
        val prefs = appContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        val installedVersion = prefs.getInt(KEY_DB_VERSION, 0)
        if (dbFile.exists() && dbFile.length() > 0 && installedVersion == DB_ASSET_VERSION) {
            return
        }
        dbFile.parentFile?.mkdirs()
        val tmp = File(dbFile.parentFile, "$DB_NAME.tmp")
        appContext.assets.open(DB_NAME).use { input ->
            FileOutputStream(tmp).use { output ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    output.write(buffer, 0, n)
                }
                output.flush()
            }
        }
        if (dbFile.exists()) dbFile.delete()
        if (!tmp.renameTo(dbFile)) {
            tmp.copyTo(dbFile, overwrite = true)
            tmp.delete()
        }
        prefs.edit().putInt(KEY_DB_VERSION, DB_ASSET_VERSION).apply()
    }

    fun getAllJuz(): List<JuzInfo> {
        val result = ArrayList<JuzInfo>(30)
        val cursor = openReadOnly().rawQuery(
            "SELECT juz_number, start_global_index, end_global_index, start_surah_id, start_ayah_number, end_surah_id, end_ayah_number, ayah_count FROM juz_meta ORDER BY juz_number ASC",
            null
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                result.add(
                    JuzInfo(
                        juzNumber = c.getInt(0),
                        startGlobalIndex = c.getInt(1),
                        endGlobalIndex = c.getInt(2),
                        startSurahId = c.getInt(3),
                        startAyahNumber = c.getInt(4),
                        endSurahId = c.getInt(5),
                        endAyahNumber = c.getInt(6),
                        ayahCount = c.getInt(7)
                    )
                )
            }
        }
        return result
    }

    fun getJuzInfo(juzNumber: Int): JuzInfo? {
        val cursor = openReadOnly().rawQuery(
            "SELECT juz_number, start_global_index, end_global_index, start_surah_id, start_ayah_number, end_surah_id, end_ayah_number, ayah_count FROM juz_meta WHERE juz_number = ?",
            arrayOf(juzNumber.toString())
        )
        cursor.use { c ->
            if (c.moveToFirst()) {
                return JuzInfo(
                    juzNumber = c.getInt(0),
                    startGlobalIndex = c.getInt(1),
                    endGlobalIndex = c.getInt(2),
                    startSurahId = c.getInt(3),
                    startAyahNumber = c.getInt(4),
                    endSurahId = c.getInt(5),
                    endAyahNumber = c.getInt(6),
                    ayahCount = c.getInt(7)
                )
            }
        }
        return null
    }

    fun getAllSurahs(reciterId: Int = AppPrefs.RECITER_ALAFASY): List<SurahInfo> {
        val result = ArrayList<SurahInfo>(114)
        val cursor = openReadOnly().rawQuery(
            """
            SELECT s.id, s.name_arabic, s.name_tr, s.verses_count, s.bismillah_pre,
                   COALESCE(rs.audio_url, s.audio_url),
                   COALESCE(rs.audio_size_bytes, s.audio_size_bytes),
                   COALESCE(rs.audio_duration_ms, s.audio_duration_ms)
            FROM surahs s
            LEFT JOIN reciter_surahs rs ON rs.surah_id = s.id AND rs.reciter_id = ?
            ORDER BY s.id ASC
            """.trimIndent(),
            arrayOf(reciterId.toString())
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                result.add(
                    SurahInfo(
                        id = id,
                        nameArabic = c.getString(1),
                        nameTr = TurkishSurahNames.get(id),
                        versesCount = c.getInt(3),
                        bismillahPre = c.getInt(4) == 1,
                        audioUrl = c.getString(5),
                        audioSizeBytes = c.getLong(6),
                        audioDurationMs = c.getLong(7)
                    )
                )
            }
        }
        return result
    }

    fun getSurahsInJuz(juzNumber: Int, reciterId: Int = AppPrefs.RECITER_ALAFASY): List<SurahInfo> {
        val result = ArrayList<SurahInfo>()
        val cursor = openReadOnly().rawQuery(
            """
            SELECT DISTINCT s.id, s.name_arabic, s.name_tr, s.verses_count, s.bismillah_pre,
                   COALESCE(rs.audio_url, s.audio_url),
                   COALESCE(rs.audio_size_bytes, s.audio_size_bytes),
                   COALESCE(rs.audio_duration_ms, s.audio_duration_ms)
            FROM surahs s
            INNER JOIN ayahs a ON a.surah_id = s.id
            LEFT JOIN reciter_surahs rs ON rs.surah_id = s.id AND rs.reciter_id = ?
            WHERE a.juz_number = ?
            ORDER BY s.id ASC
            """.trimIndent(),
            arrayOf(reciterId.toString(), juzNumber.toString())
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                result.add(
                    SurahInfo(
                        id = id,
                        nameArabic = c.getString(1),
                        nameTr = TurkishSurahNames.get(id),
                        versesCount = c.getInt(3),
                        bismillahPre = c.getInt(4) == 1,
                        audioUrl = c.getString(5),
                        audioSizeBytes = c.getLong(6),
                        audioDurationMs = c.getLong(7)
                    )
                )
            }
        }
        return result
    }

    fun getAyahSummaryByGlobalIndex(globalIndex: Int): AyahSummary? {
        val cursor = openReadOnly().rawQuery(
            "SELECT global_index, surah_id, ayah_number, juz_number, page_number FROM ayahs WHERE global_index = ?",
            arrayOf(globalIndex.toString())
        )
        cursor.use { c ->
            if (c.moveToFirst()) {
                return AyahSummary(
                    globalIndex = c.getInt(0),
                    surahId = c.getInt(1),
                    ayahNumber = c.getInt(2),
                    juzNumber = c.getInt(3),
                    pageNumber = c.getInt(4)
                )
            }
        }
        return null
    }

    @Synchronized
    private fun openReadWrite(): SQLiteDatabase {
        db?.let { if (it.isOpen && !it.isReadOnly) return it }
        db?.let { if (it.isOpen) it.close() }
        ensureCopied()
        val opened = SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READWRITE
        )
        try {
            opened.rawQuery("PRAGMA cache_size = -1000", null).close()
            opened.rawQuery("PRAGMA temp_store = MEMORY", null).close()
        } catch (_: Exception) {
        }
        db = opened
        return opened
    }

    /**
     * Ensures the requested translation is cached locally in ayah_translations.
     * Turkish Diyanet (77) and English Sahih Int. (20) are pre-bundled offline;
     * all other 17 translations are fetched once on demand (~0.4s) and persisted offline.
     */
    fun ensureMealCached(mealSourceId: Int) {
        if (mealSourceId == AppPrefs.MEAL_SOURCE_DIYANET) return
        val existingCount = try {
            openReadOnly().rawQuery(
                "SELECT COUNT(*) FROM ayah_translations WHERE translation_id = ?",
                arrayOf(mealSourceId.toString())
            ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        } catch (_: Exception) {
            0
        }
        if (existingCount >= 6236) return

        val texts = try {
            fetchRemoteTranslation(mealSourceId)
        } catch (_: Exception) {
            null
        } ?: return
        if (texts.size != 6236) return

        synchronized(this) {
            val rw = openReadWrite()
            rw.beginTransaction()
            try {
                val stmt = rw.compileStatement(
                    "INSERT OR REPLACE INTO ayah_translations (translation_id, global_index, text) VALUES (?, ?, ?)"
                )
                for (i in 0 until 6236) {
                    stmt.clearBindings()
                    stmt.bindLong(1, mealSourceId.toLong())
                    stmt.bindLong(2, (i + 1).toLong())
                    stmt.bindString(3, texts[i])
                    stmt.executeInsert()
                }
                rw.setTransactionSuccessful()
            } finally {
                rw.endTransaction()
            }
        }
    }

    private fun fetchRemoteTranslation(mealSourceId: Int): List<String>? {
        val urlStr = if (mealSourceId == AppPrefs.MEAL_SOURCE_AR_MUYASSAR) {
            "https://api.alquran.cloud/v1/quran/ar.muyassar"
        } else {
            "https://api.quran.com/api/v4/quran/translations/$mealSourceId"
        }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "KusKuranTakip/1.3")
        }
        val body = try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }

        val result = ArrayList<String>(6236)
        val root = JSONObject(body)
        if (mealSourceId == AppPrefs.MEAL_SOURCE_AR_MUYASSAR) {
            val surahs = root.getJSONObject("data").getJSONArray("surahs")
            for (s in 0 until surahs.length()) {
                val ayahs = surahs.getJSONObject(s).getJSONArray("ayahs")
                for (a in 0 until ayahs.length()) {
                    result.add(cleanHtml(ayahs.getJSONObject(a).optString("text", "")))
                }
            }
        } else {
            val arr = root.getJSONArray("translations")
            for (i in 0 until arr.length()) {
                result.add(cleanHtml(arr.getJSONObject(i).optString("text", "")))
            }
        }
        return result
    }

    private fun cleanHtml(raw: String): String {
        val noSup = SUP_REGEX.replace(raw, "")
        val noTags = TAG_REGEX.replace(noSup, "")
        return noTags.replace(WS_REGEX, " ").trim()
    }

    fun getAyahsForJuz(
        juzNumber: Int,
        reciterId: Int = AppPrefs.RECITER_MAHER,
        mealSourceId: Int = AppPrefs.MEAL_SOURCE_DIYANET
    ): List<AyahItem> {
        if (mealSourceId != AppPrefs.MEAL_SOURCE_DIYANET) {
            ensureMealCached(mealSourceId)
        }
        val result = ArrayList<AyahItem>(256)
        val cursor = if (mealSourceId == AppPrefs.MEAL_SOURCE_DIYANET) {
            openReadOnly().rawQuery(
                """
                SELECT a.global_index, a.surah_id, a.ayah_number, a.juz_number, a.page_number,
                       a.text_uthmani, a.words_json, a.translation_tr,
                       COALESCE(rt.timestamp_from, 0), COALESCE(rt.timestamp_to, 0),
                       COALESCE(rt.segments_json, '[]'), COALESCE(rt.timing_status, 0)
                FROM ayahs a
                LEFT JOIN reciter_timings rt ON rt.global_index = a.global_index AND rt.reciter_id = ?
                WHERE a.juz_number = ?
                ORDER BY a.global_index ASC
                """.trimIndent(),
                arrayOf(reciterId.toString(), juzNumber.toString())
            )
        } else {
            openReadOnly().rawQuery(
                """
                SELECT a.global_index, a.surah_id, a.ayah_number, a.juz_number, a.page_number,
                       a.text_uthmani, a.words_json, COALESCE(at.text, a.translation_tr),
                       COALESCE(rt.timestamp_from, 0), COALESCE(rt.timestamp_to, 0),
                       COALESCE(rt.segments_json, '[]'), COALESCE(rt.timing_status, 0)
                FROM ayahs a
                LEFT JOIN ayah_translations at ON at.global_index = a.global_index AND at.translation_id = ?
                LEFT JOIN reciter_timings rt ON rt.global_index = a.global_index AND rt.reciter_id = ?
                WHERE a.juz_number = ?
                ORDER BY a.global_index ASC
                """.trimIndent(),
                arrayOf(mealSourceId.toString(), reciterId.toString(), juzNumber.toString())
            )
        }
        cursor.use { c ->
            while (c.moveToNext()) {
                val wordsJson = JSONArray(c.getString(6))
                val words = ArrayList<String>(wordsJson.length())
                for (i in 0 until wordsJson.length()) {
                    words.add(wordsJson.getString(i))
                }
                val segsJson = JSONArray(c.getString(10))
                val segments = ArrayList<WordSegment>(segsJson.length())
                for (i in 0 until segsJson.length()) {
                    val arr = segsJson.getJSONArray(i)
                    if (arr.length() >= 3) {
                        val wIdx = (arr.getInt(0) - 1).coerceAtLeast(0)
                        segments.add(WordSegment(wIdx, arr.getInt(1), arr.getInt(2)))
                    }
                }
                result.add(
                    AyahItem(
                        globalIndex = c.getInt(0),
                        surahId = c.getInt(1),
                        ayahNumber = c.getInt(2),
                        juzNumber = c.getInt(3),
                        pageNumber = c.getInt(4),
                        textUthmani = c.getString(5),
                        words = words,
                        translationTr = c.getString(7),
                        timestampFrom = c.getInt(8),
                        timestampTo = c.getInt(9),
                        segments = segments,
                        timingStatus = c.getInt(11)
                    )
                )
            }
        }
        return result
    }

    data class AyahSummary(
        val globalIndex: Int,
        val surahId: Int,
        val ayahNumber: Int,
        val juzNumber: Int,
        val pageNumber: Int
    )

    companion object {
        private const val DB_NAME = "quran.db"
        private const val META_PREFS = "quran_db_meta"
        private const val KEY_DB_VERSION = "db_asset_version"
        private const val DB_ASSET_VERSION = 11
        private val SUP_REGEX = Regex("<sup[^>]*>.*?</sup>", RegexOption.DOT_MATCHES_ALL)
        private val TAG_REGEX = Regex("<[^>]+>")
        private val WS_REGEX = Regex("\\s+")

        @Volatile
        private var instance: QuranDatabase? = null

        fun getInstance(context: Context): QuranDatabase {
            return instance ?: synchronized(this) {
                instance ?: QuranDatabase(context).also { instance = it }
            }
        }
    }
}
