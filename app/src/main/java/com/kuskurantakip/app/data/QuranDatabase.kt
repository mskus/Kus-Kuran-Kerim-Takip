package com.kuskurantakip.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream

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

    fun getAyahsForJuz(
        juzNumber: Int,
        reciterId: Int = AppPrefs.RECITER_MAHER,
        mealSourceId: Int = AppPrefs.MEAL_SOURCE_DIYANET
    ): List<AyahItem> {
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
        private const val DB_ASSET_VERSION = 10

        @Volatile
        private var instance: QuranDatabase? = null

        fun getInstance(context: Context): QuranDatabase {
            return instance ?: synchronized(this) {
                instance ?: QuranDatabase(context).also { instance = it }
            }
        }
    }
}
