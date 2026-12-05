package com.kuskurantakip.app.ui

import android.annotation.SuppressLint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.RecyclerView
import com.kuskurantakip.app.R
import com.kuskurantakip.app.data.AyahItem
import com.kuskurantakip.app.data.ReadingRow
import com.kuskurantakip.app.data.TurkishSurahNames
import com.kuskurantakip.app.databinding.ItemAyahBinding
import com.kuskurantakip.app.databinding.ItemMushafPageBinding
import com.kuskurantakip.app.databinding.ItemPageDividerBinding
import com.kuskurantakip.app.databinding.ItemSurahHeaderBinding
import kotlin.math.abs

class AyahReadingAdapter(
    private val onWordTapped: (AyahItem, Int) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    data class WordSpanAnchor(
        val x: Float,
        val topY: Float
    )

    interface WordAnchorProvider {
        fun getWordLetterAnchorInViewport(
            viewport: ViewGroup,
            globalIndex: Int,
            wordIndex: Int,
            wordFraction: Float
        ): WordSpanAnchor?
    }

    private data class PageWordSpan(
        val ayah: AyahItem,
        val wordIndex: Int,
        val charRange: IntRange
    )

    private var rows: List<ReadingRow> = emptyList()
    private val globalIndexToPosition = HashMap<Int, Int>()

    var fontSizeSp: Float = 30f
        private set

    var fontResId: Int = R.font.noto_naskh_arabic
        private set

    var lineSpacingMult: Float = 1.05f
        private set

    var showTurkishMeal: Boolean = false
        private set

    var mealFontSizeSp: Float = 18f
        private set

    var activeGlobalIndex: Int = -1
        private set

    var activeWordIndex: Int = 0
        private set

    fun submitRows(
        newRows: List<ReadingRow>,
        fontSp: Float,
        fontRes: Int,
        lineMult: Float,
        showMeal: Boolean,
        mealSp: Float
    ) {
        rows = newRows
        fontSizeSp = fontSp
        fontResId = fontRes
        lineSpacingMult = lineMult
        showTurkishMeal = showMeal
        mealFontSizeSp = mealSp
        globalIndexToPosition.clear()
        newRows.forEachIndexed { idx, row ->
            when (row) {
                is ReadingRow.AyahRow -> globalIndexToPosition[row.ayah.globalIndex] = idx
                is ReadingRow.MushafPageRow -> {
                    for (a in row.ayahs) {
                        globalIndexToPosition[a.globalIndex] = idx
                    }
                }
                is ReadingRow.SurahHeaderRow -> Unit
                is ReadingRow.PageDividerRow -> Unit
            }
        }
        notifyDataSetChanged()
    }

    fun setActiveWord(globalIndex: Int, wordIndex: Int) {
        val prevGlobal = activeGlobalIndex
        val prevWord = activeWordIndex
        if (prevGlobal == globalIndex && prevWord == wordIndex) return

        activeGlobalIndex = globalIndex
        activeWordIndex = wordIndex

        val prevPos = globalIndexToPosition[prevGlobal]
        val newPos = globalIndexToPosition[globalIndex]
        if (prevPos != null && prevPos != newPos) {
            notifyItemChanged(prevPos, PAYLOAD_HIGHLIGHT)
        }
        if (newPos != null) {
            notifyItemChanged(newPos, PAYLOAD_HIGHLIGHT)
        }
    }

    fun positionForGlobalIndex(globalIndex: Int): Int? = globalIndexToPosition[globalIndex]

    fun getRowAt(position: Int): ReadingRow? = rows.getOrNull(position)

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int {
        return when (rows[position]) {
            is ReadingRow.SurahHeaderRow -> TYPE_SURAH_HEADER
            is ReadingRow.AyahRow -> TYPE_AYAH
            is ReadingRow.MushafPageRow -> TYPE_MUSHAF_PAGE
            is ReadingRow.PageDividerRow -> TYPE_PAGE_DIVIDER
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_SURAH_HEADER -> SurahHeaderVH(ItemSurahHeaderBinding.inflate(inflater, parent, false))
            TYPE_MUSHAF_PAGE -> MushafPageVH(ItemMushafPageBinding.inflate(inflater, parent, false))
            TYPE_PAGE_DIVIDER -> PageDividerVH(ItemPageDividerBinding.inflate(inflater, parent, false))
            else -> AyahVH(ItemAyahBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is ReadingRow.SurahHeaderRow -> (holder as SurahHeaderVH).bind(row)
            is ReadingRow.AyahRow -> (holder as AyahVH).bind(row.ayah)
            is ReadingRow.MushafPageRow -> (holder as MushafPageVH).bind(row)
            is ReadingRow.PageDividerRow -> (holder as PageDividerVH).bind(row)
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.isNotEmpty()) {
            when (holder) {
                is AyahVH -> {
                    val row = rows[position] as? ReadingRow.AyahRow
                    if (row != null) {
                        holder.updateHighlightOnly(row.ayah)
                        return
                    }
                }
                is MushafPageVH -> {
                    val row = rows[position] as? ReadingRow.MushafPageRow
                    if (row != null) {
                        holder.updateHighlightOnly(row)
                        return
                    }
                }
            }
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    private fun resolveTypeface(view: View): Typeface? {
        fontCache[fontResId]?.let { return it }
        val loaded = ResourcesCompat.getFont(view.context, fontResId)
        if (loaded != null) {
            fontCache[fontResId] = loaded
        }
        return loaded
    }

    inner class PageDividerVH(private val b: ItemPageDividerBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: ReadingRow.PageDividerRow) {
            b.tvDividerPageLabel.text = if (row.pageNumber == 0) {
                "Fâtiha • Giriş"
            } else {
                b.root.context.getString(R.string.reading_page_label, row.pageNumber)
            }
        }
    }

    inner class SurahHeaderVH(private val b: ItemSurahHeaderBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: ReadingRow.SurahHeaderRow) {
            val tf = resolveTypeface(b.root)
            b.tvSurahArabic.typeface = tf
            b.tvBismillah.typeface = tf
            b.tvSurahArabic.text = row.nameArabic
            b.tvSurahTurkish.text = "${row.surahId}. ${row.nameTr} Suresi"
            b.tvBismillah.visibility = if (row.showBismillah) View.VISIBLE else View.GONE
            b.tvBismillah.setTextSize(TypedValue.COMPLEX_UNIT_SP, (fontSizeSp * 0.92f).coerceAtLeast(26f))
            b.tvBismillah.setLineSpacing(0f, lineSpacingMult)
        }
    }

    inner class AyahVH(private val b: ItemAyahBinding) :
        RecyclerView.ViewHolder(b.root), WordAnchorProvider {

        private var boundAyah: AyahItem? = null
        private var wordRanges: List<IntRange> = emptyList()
        private var baseSpannable: SpannableStringBuilder = SpannableStringBuilder()
        private var activeBgSpan: BackgroundColorSpan? = null
        private var activeFgSpan: ForegroundColorSpan? = null

        private val highlightColor = ContextCompat.getColor(b.root.context, R.color.highlight_gold)
        private val inkColor = ContextCompat.getColor(b.root.context, R.color.highlight_text)
        private val ayahNumColor = ContextCompat.getColor(b.root.context, R.color.accent_emerald_text)
        private val touchSlop = ViewConfiguration.get(b.root.context).scaledTouchSlop

        private val tempPath = Path()
        private val tempRectF = RectF()
        private val tempRect = Rect()
        private var downX = 0f
        private var downY = 0f

        init {
            @SuppressLint("ClickableViewAccessibility")
            b.tvAyahText.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (abs(event.x - downX) <= touchSlop && abs(event.y - downY) <= touchSlop) {
                            handleTap(event.x, event.y)
                            view.performClick()
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        fun bind(ayah: AyahItem) {
            boundAyah = ayah
            b.tvAyahText.typeface = resolveTypeface(b.root)
            b.tvAyahText.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
            b.tvAyahText.setLineSpacing(0f, lineSpacingMult)

            val sb = SpannableStringBuilder()
            val ranges = ArrayList<IntRange>(ayah.words.size)
            for (i in ayah.words.indices) {
                if (i > 0) sb.append(' ')
                val start = sb.length
                sb.append(ayah.words[i])
                ranges.add(start until sb.length)
            }
            sb.append(" ")
            val numStart = sb.length
            sb.append("﴿")
            sb.append(TurkishSurahNames.toArabicIndic(ayah.ayahNumber))
            sb.append("﴾")
            sb.setSpan(ForegroundColorSpan(ayahNumColor), numStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

            baseSpannable = sb
            wordRanges = ranges
            activeBgSpan = null
            activeFgSpan = null

            applyHighlightToSpannable(ayah)
            b.tvAyahText.setText(baseSpannable, TextView.BufferType.SPANNABLE)

            if (showTurkishMeal && ayah.translationTr.isNotBlank()) {
                b.tvTranslationTr.visibility = View.VISIBLE
                b.tvTranslationTr.setTextSize(TypedValue.COMPLEX_UNIT_SP, mealFontSizeSp)
                b.tvTranslationTr.text = "${ayah.ayahNumber}. ${ayah.translationTr}"
            } else {
                b.tvTranslationTr.visibility = View.GONE
            }
        }

        fun updateHighlightOnly(ayah: AyahItem) {
            if (boundAyah?.globalIndex != ayah.globalIndex) {
                bind(ayah)
                return
            }
            applyHighlightToSpannable(ayah)
            b.tvAyahText.setText(baseSpannable, TextView.BufferType.SPANNABLE)
        }

        private fun applyHighlightToSpannable(ayah: AyahItem) {
            activeBgSpan?.let { baseSpannable.removeSpan(it) }
            activeFgSpan?.let { baseSpannable.removeSpan(it) }
            activeBgSpan = null
            activeFgSpan = null

            if (ayah.globalIndex == activeGlobalIndex && activeWordIndex in wordRanges.indices) {
                val range = wordRanges[activeWordIndex]
                val bg = BackgroundColorSpan(highlightColor)
                val fg = ForegroundColorSpan(inkColor)
                baseSpannable.setSpan(bg, range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                baseSpannable.setSpan(fg, range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                activeBgSpan = bg
                activeFgSpan = fg
            }
        }

        private fun handleTap(touchX: Float, touchY: Float) {
            val ayah = boundAyah ?: return
            val layout = b.tvAyahText.layout ?: return
            if (wordRanges.isEmpty()) return

            val x = (touchX - b.tvAyahText.totalPaddingLeft + b.tvAyahText.scrollX).coerceAtLeast(0f)
            val y = (touchY - b.tvAyahText.totalPaddingTop + b.tvAyahText.scrollY).toInt().coerceAtLeast(0)
            val line = layout.getLineForVertical(y)
            val offset = layout.getOffsetForHorizontal(line, x)

            var tappedIdx = -1
            for (i in wordRanges.indices) {
                val r = wordRanges[i]
                if (offset in r.first..(r.last + 1)) {
                    tappedIdx = i
                    break
                }
            }
            if (tappedIdx < 0) {
                var bestDist = Int.MAX_VALUE
                for (i in wordRanges.indices) {
                    val r = wordRanges[i]
                    val dist = abs(offset - (r.first + r.last) / 2)
                    if (dist < bestDist) {
                        bestDist = dist
                        tappedIdx = i
                    }
                }
            }
            if (tappedIdx in ayah.words.indices) {
                onWordTapped(ayah, tappedIdx)
            }
        }

        override fun getWordLetterAnchorInViewport(
            viewport: ViewGroup,
            globalIndex: Int,
            wordIndex: Int,
            wordFraction: Float
        ): WordSpanAnchor? {
            if (boundAyah?.globalIndex != globalIndex || wordIndex !in wordRanges.indices) return null
            return computeTajweedLetterAnchor(
                b.tvAyahText,
                viewport,
                wordRanges[wordIndex],
                wordFraction,
                tempPath,
                tempRectF,
                tempRect
            )
        }
    }

    inner class MushafPageVH(private val b: ItemMushafPageBinding) :
        RecyclerView.ViewHolder(b.root), WordAnchorProvider {

        private var boundPageNumber: Int = -1
        private var pageSpans: List<PageWordSpan> = emptyList()
        private val spanLookup = HashMap<Long, IntRange>()
        private var baseSpannable: SpannableStringBuilder = SpannableStringBuilder()
        private var activeBgSpan: BackgroundColorSpan? = null
        private var activeFgSpan: ForegroundColorSpan? = null

        private val highlightColor = ContextCompat.getColor(b.root.context, R.color.highlight_gold)
        private val inkColor = ContextCompat.getColor(b.root.context, R.color.highlight_text)
        private val emeraldColor = ContextCompat.getColor(b.root.context, R.color.accent_emerald_text)
        private val touchSlop = ViewConfiguration.get(b.root.context).scaledTouchSlop

        private val tempPath = Path()
        private val tempRectF = RectF()
        private val tempRect = Rect()
        private var downX = 0f
        private var downY = 0f

        init {
            @SuppressLint("ClickableViewAccessibility")
            b.tvMushafPageText.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (abs(event.x - downX) <= touchSlop && abs(event.y - downY) <= touchSlop) {
                            handleTap(event.x, event.y)
                            view.performClick()
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        fun bind(row: ReadingRow.MushafPageRow) {
            boundPageNumber = row.pageNumber
            b.tvPageSurahName.text = row.surahNamesInPage
            if (row.pageNumber == 0) {
                b.tvPageNumber.text = "Giriş"
                b.tvPageFooterNumber.text = "— Fâtiha —"
            } else {
                val pageText = b.root.context.getString(R.string.reading_page_label, row.pageNumber)
                b.tvPageNumber.text = pageText
                b.tvPageFooterNumber.text = "— ${row.pageNumber} —"
            }

            b.tvMushafPageText.typeface = resolveTypeface(b.root)
            b.tvMushafPageText.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
            b.tvMushafPageText.setLineSpacing(0f, lineSpacingMult)

            val sb = SpannableStringBuilder()
            val spans = ArrayList<PageWordSpan>(256)
            spanLookup.clear()

            for (aIdx in row.ayahs.indices) {
                val ayah = row.ayahs[aIdx]
                if (ayah.ayahNumber == 1) {
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    val hdrStart = sb.length
                    sb.append("﴿ ")
                    sb.append(TurkishSurahNames.get(ayah.surahId))
                    sb.append(" Suresi ﴾")
                    sb.setSpan(ForegroundColorSpan(emeraldColor), hdrStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.append("\n")
                    if (ayah.surahId != 1 && ayah.surahId != 9) {
                        sb.append(b.root.context.getString(R.string.reading_bismillah))
                        sb.append("\n")
                    }
                } else if (sb.isNotEmpty() && sb.last() != '\n') {
                    sb.append(" ")
                }

                for (wIdx in ayah.words.indices) {
                    if (wIdx > 0) sb.append(' ')
                    val start = sb.length
                    sb.append(ayah.words[wIdx])
                    val range = start until sb.length
                    spans.add(PageWordSpan(ayah, wIdx, range))
                    spanLookup[packKey(ayah.globalIndex, wIdx)] = range
                }
                sb.append(" ")
                val numStart = sb.length
                sb.append("﴿")
                sb.append(TurkishSurahNames.toArabicIndic(ayah.ayahNumber))
                sb.append("﴾")
                sb.setSpan(ForegroundColorSpan(emeraldColor), numStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            baseSpannable = sb
            pageSpans = spans
            activeBgSpan = null
            activeFgSpan = null

            applyHighlightToSpannable()
            b.tvMushafPageText.text = baseSpannable

            if (showTurkishMeal) {
                val mealSb = StringBuilder()
                for (a in row.ayahs) {
                    if (a.translationTr.isNotBlank()) {
                        if (mealSb.isNotEmpty()) mealSb.append("\n\n")
                        mealSb.append(a.ayahNumber).append(". ").append(a.translationTr)
                    }
                }
                if (mealSb.isNotEmpty()) {
                    b.layoutPageMeal.visibility = View.VISIBLE
                    b.tvPageMeal.setTextSize(TypedValue.COMPLEX_UNIT_SP, mealFontSizeSp)
                    b.tvPageMeal.text = mealSb.toString()
                } else {
                    b.layoutPageMeal.visibility = View.GONE
                }
            } else {
                b.layoutPageMeal.visibility = View.GONE
            }
        }

        fun updateHighlightOnly(row: ReadingRow.MushafPageRow) {
            if (boundPageNumber != row.pageNumber) {
                bind(row)
                return
            }
            applyHighlightToSpannable()
            b.tvMushafPageText.text = baseSpannable
        }

        private fun applyHighlightToSpannable() {
            activeBgSpan?.let { baseSpannable.removeSpan(it) }
            activeFgSpan?.let { baseSpannable.removeSpan(it) }
            activeBgSpan = null
            activeFgSpan = null

            val range = spanLookup[packKey(activeGlobalIndex, activeWordIndex)] ?: return
            val bg = BackgroundColorSpan(highlightColor)
            val fg = ForegroundColorSpan(inkColor)
            baseSpannable.setSpan(bg, range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            baseSpannable.setSpan(fg, range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            activeBgSpan = bg
            activeFgSpan = fg
        }

        private fun handleTap(touchX: Float, touchY: Float) {
            val layout = b.tvMushafPageText.layout ?: return
            if (pageSpans.isEmpty()) return

            val x = (touchX - b.tvMushafPageText.totalPaddingLeft + b.tvMushafPageText.scrollX).coerceAtLeast(0f)
            val y = (touchY - b.tvMushafPageText.totalPaddingTop + b.tvMushafPageText.scrollY).toInt().coerceAtLeast(0)
            val line = layout.getLineForVertical(y)
            val offset = layout.getOffsetForHorizontal(line, x)

            var tapped: PageWordSpan? = null
            for (s in pageSpans) {
                if (offset in s.charRange.first..(s.charRange.last + 1)) {
                    tapped = s
                    break
                }
            }
            if (tapped == null) {
                var bestDist = Int.MAX_VALUE
                for (s in pageSpans) {
                    val dist = abs(offset - (s.charRange.first + s.charRange.last) / 2)
                    if (dist < bestDist) {
                        bestDist = dist
                        tapped = s
                    }
                }
            }
            tapped?.let { onWordTapped(it.ayah, it.wordIndex) }
        }

        override fun getWordLetterAnchorInViewport(
            viewport: ViewGroup,
            globalIndex: Int,
            wordIndex: Int,
            wordFraction: Float
        ): WordSpanAnchor? {
            val range = spanLookup[packKey(globalIndex, wordIndex)] ?: return null
            return computeTajweedLetterAnchor(
                b.tvMushafPageText,
                viewport,
                range,
                wordFraction,
                tempPath,
                tempRectF,
                tempRect
            )
        }

        private fun packKey(globalIndex: Int, wordIndex: Int): Long {
            return (globalIndex.toLong() shl 16) or (wordIndex.toLong() and 0xFFFFL)
        }
    }

    private fun isArabicDiacritic(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x064B..0x065F) || code == 0x0670 || (code in 0x06D6..0x06ED) || code == 0x0640
    }

    /**
     * Maps wordFraction (0..1) through Arabic Tajweed phonetic letter weights
     * (elongations / maddah / shadda linger longer) and computes the exact visual X
     * of the active letter inside Android's RTL Layout engine.
     */
    private fun computeTajweedLetterAnchor(
        tv: TextView,
        viewport: ViewGroup,
        range: IntRange,
        wordFraction: Float,
        tempPath: Path,
        tempRectF: RectF,
        tempRect: Rect
    ): WordSpanAnchor? {
        val layout = tv.layout ?: return null
        val text = tv.text ?: return null
        val start = range.first.coerceIn(0, text.length)
        val endExclusive = (range.last + 1).coerceIn(start, text.length)
        if (start >= endExclusive) return null

        val line = layout.getLineForOffset(start)
        val lineVisibleEnd = layout.getLineVisibleEnd(line)
        val safeEnd = endExclusive.coerceAtMost(lineVisibleEnd).coerceAtLeast((start + 1).coerceAtMost(text.length))

        // Word visual bounding box in TextView coordinates
        tempPath.reset()
        layout.getSelectionPath(start, safeEnd, tempPath)
        tempPath.computeBounds(tempRectF, true)
        if (tempRectF.isEmpty) {
            val x1 = layout.getPrimaryHorizontal(start)
            val x2 = if (safeEnd < layout.getLineEnd(line)) layout.getPrimaryHorizontal(safeEnd) else layout.getLineLeft(line)
            tempRectF.set(minOf(x1, x2), layout.getLineTop(line).toFloat(), maxOf(x1, x2), layout.getLineBottom(line).toFloat())
        }
        val wordLeft = tempRectF.left
        val wordRight = tempRectF.right

        // Group word characters into Arabic grapheme clusters (base letter + attached harakat)
        val clusterStarts = IntArray(safeEnd - start + 1)
        val clusterWeights = FloatArray(safeEnd - start)
        var clusterCount = 0
        var i = start
        var totalWeight = 0f

        while (i < safeEnd) {
            val cStart = i
            val base = text[i]
            var w = if (base == '\u0671') 0.35f else 1.0f // Hamzat wasl is brief
            if (base == 'ا' || base == 'و' || base == 'ي' || base == 'ى') {
                w += 1.0f
            }
            i++
            while (i < safeEnd && isArabicDiacritic(text[i])) {
                when (text[i]) {
                    '\u0653' -> w += 3.8f // Maddah (~4-6 counts elongation)
                    '\u0670' -> w += 1.6f // Dagger alif (madd)
                    '\u0651' -> w += 1.0f // Shadda (gemination)
                }
                i++
            }
            clusterStarts[clusterCount] = cStart
            clusterWeights[clusterCount] = w
            totalWeight += w
            clusterCount++
        }
        clusterStarts[clusterCount] = safeEnd

        val f = wordFraction.coerceIn(0f, 1f)
        val targetLocalX: Float = if (clusterCount <= 1 || totalWeight <= 0f) {
            wordRight + (wordLeft - wordRight) * f
        } else {
            val targetW = f * totalWeight
            var acc = 0f
            var activeIdx = clusterCount - 1
            var subFrac = 1f
            for (c in 0 until clusterCount) {
                val cw = clusterWeights[c]
                if (targetW <= acc + cw || c == clusterCount - 1) {
                    activeIdx = c
                    subFrac = ((targetW - acc) / cw.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                    break
                }
                acc += cw
            }
            val cStart = clusterStarts[activeIdx]
            val cEnd = clusterStarts[activeIdx + 1]
            val xRight = layout.getPrimaryHorizontal(cStart).coerceIn(wordLeft, wordRight)
            val xLeft = if (cEnd < layout.getLineEnd(line)) {
                layout.getPrimaryHorizontal(cEnd).coerceIn(wordLeft, wordRight)
            } else {
                wordLeft
            }
            val hi = maxOf(xRight, xLeft)
            val lo = minOf(xRight, xLeft)
            (hi + (lo - hi) * subFrac).coerceIn(wordLeft, wordRight)
        }

        val localX = (targetLocalX + tv.totalPaddingLeft).toInt()
        val localTopY = (layout.getLineTop(line) + tv.totalPaddingTop).toInt()
        tempRect.set(localX, localTopY, localX + 1, localTopY + 1)
        try {
            viewport.offsetDescendantRectToMyCoords(tv, tempRect)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return WordSpanAnchor(x = tempRect.left.toFloat(), topY = tempRect.top.toFloat())
    }

    companion object {
        private val fontCache = HashMap<Int, Typeface>(4)
        private const val TYPE_SURAH_HEADER = 0
        private const val TYPE_AYAH = 1
        private const val TYPE_MUSHAF_PAGE = 2
        private const val TYPE_PAGE_DIVIDER = 3
        private const val PAYLOAD_HIGHLIGHT = "highlight"
    }
}
