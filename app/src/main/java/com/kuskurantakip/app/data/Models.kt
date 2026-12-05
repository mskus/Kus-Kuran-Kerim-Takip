package com.kuskurantakip.app.data

data class ReciterInfo(
    val id: Int,
    val name: String,
    val subtitle: String
)

data class SurahInfo(
    val id: Int,
    val nameArabic: String,
    val nameTr: String,
    val versesCount: Int,
    val bismillahPre: Boolean,
    val audioUrl: String,
    val audioSizeBytes: Long,
    val audioDurationMs: Long
)

data class JuzInfo(
    val juzNumber: Int,
    val startGlobalIndex: Int,
    val endGlobalIndex: Int,
    val startSurahId: Int,
    val startAyahNumber: Int,
    val endSurahId: Int,
    val endAyahNumber: Int,
    val ayahCount: Int
) {
    fun pageRangeLabel(): String {
        return when (juzNumber) {
            1 -> "S. 1–20"
            30 -> "S. 581–604"
            else -> {
                val startPage = (juzNumber - 1) * 20 + 1
                val endPage = juzNumber * 20
                "S. $startPage–$endPage"
            }
        }
    }

    fun rangeLabel(): String {
        val startName = TurkishSurahNames.get(startSurahId)
        val endName = TurkishSurahNames.get(endSurahId)
        return "$startName $startAyahNumber – $endName $endAyahNumber • ${pageRangeLabel()}"
    }
}

data class WordSegment(
    val wordIndex: Int, // 0-based
    val startMs: Int,
    val endMs: Int
)

data class AyahItem(
    val globalIndex: Int,
    val surahId: Int,
    val ayahNumber: Int,
    val juzNumber: Int,
    val pageNumber: Int,
    val textUthmani: String,
    val words: List<String>,
    val translationTr: String,
    val timestampFrom: Int,
    val timestampTo: Int,
    val segments: List<WordSegment>,
    val timingStatus: Int // 1 = verified exact, 2 = partial interpolated, 0 = missing
) {
    fun startMsForWord(wordIndex: Int): Int {
        if (segments.isEmpty()) return timestampFrom
        val clamped = wordIndex.coerceIn(0, segments.lastIndex)
        return segments[clamped].startMs
    }
}

sealed class ReadingRow {
    data class SurahHeaderRow(
        val surahId: Int,
        val nameArabic: String,
        val nameTr: String,
        val showBismillah: Boolean
    ) : ReadingRow()

    data class PageDividerRow(
        val pageNumber: Int,
        val surahNameTr: String
    ) : ReadingRow()

    data class AyahRow(
        val ayah: AyahItem
    ) : ReadingRow()

    data class MushafPageRow(
        val pageNumber: Int,
        val juzNumber: Int,
        val ayahs: List<AyahItem>,
        val surahNamesInPage: String
    ) : ReadingRow()
}
