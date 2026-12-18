package com.kuskurantakip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.kuskurantakip.app.R
import com.kuskurantakip.app.data.JuzInfo
import com.kuskurantakip.app.data.TurkishSurahNames
import com.kuskurantakip.app.databinding.ItemHomeResumeBinding
import com.kuskurantakip.app.databinding.ItemJuzRowBinding

class JuzListAdapter(
    private val onResumeClick: () -> Unit,
    private val onJuzClick: (JuzInfo) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    data class ResumeState(
        val hasSaved: Boolean,
        val juzNumber: Int,
        val surahId: Int,
        val ayahNumber: Int,
        val globalIndex: Int,
        val pageNumber: Int = 0
    )

    private var juzList: List<JuzInfo> = emptyList()
    private var resumeState: ResumeState = ResumeState(false, 1, 1, 1, 1, 0)

    fun submitData(juzs: List<JuzInfo>, resume: ResumeState) {
        juzList = juzs
        resumeState = resume
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = 1 + juzList.size

    override fun getItemViewType(position: Int): Int {
        return if (position == 0) TYPE_RESUME else TYPE_JUZ
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_RESUME) {
            ResumeVH(ItemHomeResumeBinding.inflate(inflater, parent, false))
        } else {
            JuzVH(ItemJuzRowBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is ResumeVH) {
            holder.bind(resumeState)
        } else if (holder is JuzVH) {
            val juz = juzList[position - 1]
            holder.bind(juz, resumeState)
        }
    }

    inner class ResumeVH(private val b: ItemHomeResumeBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(state: ResumeState) {
            val ctx = b.root.context
            if (state.hasSaved) {
                b.tvResumeLabel.text = ctx.getString(R.string.home_where_you_left)
                val surahName = TurkishSurahNames.get(state.surahId)
                val juzLabel = ctx.getString(R.string.home_juz_title, state.juzNumber)
                val pageSuffix = if (state.pageNumber > 0) " • ${ctx.getString(R.string.reading_page_short, state.pageNumber)}" else ""
                b.tvResumeLocation.text = "$juzLabel • $surahName ${state.ayahNumber}$pageSuffix"
                b.btnResume.text = ctx.getString(R.string.home_continue)
            } else {
                b.tvResumeLabel.text = ctx.getString(R.string.home_start_from_beginning)
                b.tvResumeLocation.text = ctx.getString(R.string.home_start_subtitle)
                b.btnResume.text = ctx.getString(R.string.home_start_from_beginning)
            }
            b.btnResume.setOnClickListener { onResumeClick() }
        }
    }

    inner class JuzVH(private val b: ItemJuzRowBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(juz: JuzInfo, state: ResumeState) {
            val ctx = b.root.context
            b.tvJuzNumber.text = ctx.getString(R.string.home_juz_title, juz.juzNumber)
            val startP = if (juz.juzNumber == 1) 1 else (juz.juzNumber - 1) * 20 + 1
            val endP = if (juz.juzNumber == 30) 604 else juz.juzNumber * 20
            val pageRange = ctx.getString(R.string.home_page_range, startP, endP)
            val startName = TurkishSurahNames.get(juz.startSurahId)
            val endName = TurkishSurahNames.get(juz.endSurahId)
            b.tvJuzRange.text = "$startName ${juz.startAyahNumber} – $endName ${juz.endAyahNumber} • $pageRange"

            val isCurrent = state.hasSaved && state.juzNumber == juz.juzNumber
            if (isCurrent) {
                b.juzRowContainer.setBackgroundResource(R.drawable.bg_juz_active)
                b.tvJuzNumber.setTextColor(ContextCompat.getColor(ctx, R.color.accent_emerald_text))
                b.tvHereBadge.visibility = View.VISIBLE
                b.pbJuzProgress.visibility = View.VISIBLE
                val doneInJuz = (state.globalIndex - juz.startGlobalIndex + 1).coerceIn(1, juz.ayahCount)
                val pct = ((doneInJuz * 100) / juz.ayahCount.coerceAtLeast(1)).coerceIn(3, 100)
                b.pbJuzProgress.progress = pct
                b.viewDivider.visibility = View.INVISIBLE
                val params = b.juzRowContainer.layoutParams as ViewGroup.MarginLayoutParams
                params.topMargin = dp(ctx, 6)
                params.bottomMargin = dp(ctx, 6)
                b.juzRowContainer.layoutParams = params
            } else {
                val outValue = android.util.TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                b.juzRowContainer.setBackgroundResource(outValue.resourceId)
                b.tvJuzNumber.setTextColor(ContextCompat.getColor(ctx, R.color.text_ink))
                b.tvHereBadge.visibility = View.GONE
                b.pbJuzProgress.visibility = View.GONE
                b.viewDivider.visibility = View.VISIBLE
                val params = b.juzRowContainer.layoutParams as ViewGroup.MarginLayoutParams
                params.topMargin = 0
                params.bottomMargin = 0
                b.juzRowContainer.layoutParams = params
            }

            b.juzRowContainer.setOnClickListener { onJuzClick(juz) }
        }

        private fun dp(ctx: android.content.Context, value: Int): Int {
            return (value * ctx.resources.displayMetrics.density).toInt()
        }
    }

    companion object {
        private const val TYPE_RESUME = 0
        private const val TYPE_JUZ = 1
    }
}
