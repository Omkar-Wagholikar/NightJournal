package com.nightjournal.app.ui.recap

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.nightjournal.app.R
import com.nightjournal.app.data.Mood
import com.nightjournal.app.databinding.FragmentWeeklyRecapBinding
import com.nightjournal.app.utils.MoodUtils
import java.time.LocalDate
import java.time.YearMonth

class WeeklyRecapFragment : Fragment() {

    private var _binding: FragmentWeeklyRecapBinding? = null
    private val binding get() = _binding!!
    private val viewModel: WeeklyRecapViewModel by viewModels()

    // Debounce token: coalesce rapid observer fires into a single calendar rebuild
    private val rebuildCalendarRunnable = Runnable {
        val b = _binding ?: return@Runnable
        val month = viewModel.calendarMonth.value ?: YearMonth.now()
        b.tvCalMonthYear.text = viewModel.calendarMonthLabel
        buildCalendar(b, month)
    }

    private fun scheduleCalendarRebuild() {
        _binding?.llWeekRows?.let { container ->
            container.removeCallbacks(rebuildCalendarRunnable)
            container.post(rebuildCalendarRunnable)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentWeeklyRecapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        ViewCompat.setOnApplyWindowInsetsListener(binding.llRecapRoot) { v, insets ->
            val statusBarHeight = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            ).top
            val basePadding = (14 * resources.displayMetrics.density).toInt()
            v.setPadding(basePadding, basePadding + statusBarHeight, basePadding, basePadding)
            insets
        }

        binding.btnRegenerate.setOnClickListener { viewModel.generateRecap() }
        binding.btnCalPrevMonth.setOnClickListener { viewModel.prevMonth() }
        binding.btnCalNextMonth.setOnClickListener { viewModel.nextMonth() }

        viewModel.weekLabel.observe(viewLifecycleOwner) { label ->
            binding.tvWeekLabel.text = label
        }

        viewModel.calendarMonth.observe(viewLifecycleOwner) { scheduleCalendarRebuild() }
        viewModel.selectedWeekStart.observe(viewLifecycleOwner) { scheduleCalendarRebuild() }
        viewModel.moodMap.observe(viewLifecycleOwner) { scheduleCalendarRebuild() }

        viewModel.weekStats.observe(viewLifecycleOwner) { stats ->
            renderStats(
                stats,
                labelView = binding.tvWeekStatsLabel,
                entriesView = binding.tvWeekEntries,
                avgView = binding.tvWeekAvg,
                stabilityView = binding.tvWeekStability,
                stabilityLabelView = binding.tvWeekStabilityLabel,
                distributionRow = binding.llWeekDistribution,
                statRow = binding.llWeekStatRow,
                noEntriesView = binding.tvWeekNoEntries,
                rangePrefix = "Week of "
            )
        }

        viewModel.monthStats.observe(viewLifecycleOwner) { stats ->
            renderStats(
                stats,
                labelView = binding.tvMonthStatsLabel,
                entriesView = binding.tvMonthEntries,
                avgView = binding.tvMonthAvg,
                stabilityView = binding.tvMonthStability,
                stabilityLabelView = binding.tvMonthStabilityLabel,
                distributionRow = binding.llMonthDistribution,
                statRow = binding.llMonthStatRow,
                noEntriesView = binding.tvMonthNoEntries,
                rangePrefix = ""
            )
        }

        viewModel.recap.observe(viewLifecycleOwner) { text ->
            if (text.isNotBlank()) {
                binding.tvRecapText.text = text
                binding.tvRecapText.visibility = View.VISIBLE
            }
        }

        viewModel.state.observe(viewLifecycleOwner) { state ->
            binding.layoutLoading.visibility = View.GONE
            binding.tvRecapText.visibility = View.GONE
            binding.tvNoEntries.visibility = View.GONE
            binding.tvError.visibility = View.GONE
            binding.tvRecapIdle.visibility = View.GONE

            when (state) {
                WeeklyRecapViewModel.RecapState.LOADING -> {
                    binding.layoutLoading.visibility = View.VISIBLE
                    val current = viewModel.recap.value.orEmpty()
                    if (current.isNotBlank()) {
                        binding.tvRecapText.text = current
                        binding.tvRecapText.visibility = View.VISIBLE
                    }
                }
                WeeklyRecapViewModel.RecapState.DONE -> {
                    binding.tvRecapText.text = viewModel.recap.value
                    binding.tvRecapText.visibility = View.VISIBLE
                }
                WeeklyRecapViewModel.RecapState.NO_ENTRIES -> {
                    binding.tvNoEntries.visibility = View.VISIBLE
                }
                WeeklyRecapViewModel.RecapState.ERROR -> {
                    binding.tvError.visibility = View.VISIBLE
                }
                WeeklyRecapViewModel.RecapState.IDLE -> {
                    binding.tvRecapIdle.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun buildCalendar(b: FragmentWeeklyRecapBinding, month: YearMonth) {
        val ctx = requireContext()
        val container = b.llWeekRows
        container.removeAllViews()

        val today = LocalDate.now()
        val selectedWeekStart = viewModel.selectedWeekStart.value ?: today
        val moodMap = viewModel.moodMap.value ?: emptyMap()

        val accentColor      = ContextCompat.getColor(ctx, R.color.accent)
        val accentDimColor   = ContextCompat.getColor(ctx, R.color.accent_dim)
        val textPrimaryColor = ContextCompat.getColor(ctx, R.color.text_primary)
        val textMutedColor   = ContextCompat.getColor(ctx, R.color.text_muted)
        val textHintColor    = ContextCompat.getColor(ctx, R.color.text_hint)
        val whiteColor       = ContextCompat.getColor(ctx, R.color.white)

        val rowHeightPx     = dpToPx(48)
        val dotSizePx       = dpToPx(7)
        val dotTopMarginPx  = dpToPx(4)
        val todayBadgePadH  = dpToPx(9)
        val todayBadgePadV  = dpToPx(4)
        val todayBadgeRad   = dpToPx(12).toFloat()
        val rowCornerRad    = dpToPx(18).toFloat()
        val rowStrokePx     = dpToPx(1).coerceAtLeast(1)

        for (weekStart in viewModel.weeksForMonth(month)) {
            val isSelected = weekStart == selectedWeekStart

            val rowLayout = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, rowHeightPx
                ).also { it.bottomMargin = dpToPx(4) }
                gravity = Gravity.CENTER_VERTICAL

                if (isSelected) {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        setColor(accentDimColor)
                        cornerRadius = rowCornerRad
                        setStroke(rowStrokePx, accentColor)
                    }
                }

                setOnClickListener { viewModel.selectWeek(weekStart) }
            }

            for (dayOffset in 0L..6L) {
                val day = weekStart.plusDays(dayOffset)
                val isInMonth = day.month == month.month && day.year == month.year
                val isToday   = day == today
                val isWeekend = dayOffset >= 5L
                val moodName  = moodMap[day.toString()]

                val cellLayout = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                }

                val digitColor = when {
                    isToday              -> whiteColor
                    !isInMonth           -> textMutedColor
                    isWeekend            -> textHintColor
                    else                 -> textPrimaryColor
                }

                val dayText = TextView(ctx).apply {
                    text = day.dayOfMonth.toString()
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(digitColor)
                    if (isToday) {
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            setColor(accentColor)
                            cornerRadius = todayBadgeRad
                        }
                        setPadding(todayBadgePadH, todayBadgePadV, todayBadgePadH, todayBadgePadV)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                cellLayout.addView(dayText)

                if (moodName != null) {
                    val mood     = MoodUtils.fromName(moodName)
                    val dotColor = MoodUtils.getStyle(ctx, mood).dotColor
                    val dot = View(ctx).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(dotColor)
                        }
                        layoutParams = LinearLayout.LayoutParams(dotSizePx, dotSizePx).also {
                            it.topMargin = dotTopMarginPx
                        }
                    }
                    cellLayout.addView(dot)
                }

                rowLayout.addView(cellLayout)
            }

            container.addView(rowLayout)
        }
    }

    private fun renderStats(
        stats: WeeklyRecapViewModel.MoodStats?,
        labelView: TextView,
        entriesView: TextView,
        avgView: TextView,
        stabilityView: TextView,
        stabilityLabelView: TextView,
        distributionRow: LinearLayout,
        statRow: LinearLayout,
        noEntriesView: TextView,
        rangePrefix: String
    ) {
        if (stats == null) return
        labelView.text = "$rangePrefix${stats.rangeLabel}"

        if (stats.entryCount == 0) {
            statRow.visibility = View.GONE
            distributionRow.visibility = View.GONE
            noEntriesView.visibility = View.VISIBLE
            return
        }

        statRow.visibility = View.VISIBLE
        distributionRow.visibility = View.VISIBLE
        noEntriesView.visibility = View.GONE

        entriesView.text = stats.entryCount.toString()
        avgView.text = stats.avgValue?.let { formatSigned(it) } ?: "—"

        if (stats.stabilityScore != null) {
            stabilityView.text = "${stats.stabilityScore}%"
            stabilityLabelView.text = stats.stabilityCategory.orEmpty()
            stabilityLabelView.visibility = View.VISIBLE
        } else {
            stabilityView.text = "—"
            stabilityLabelView.text = "need 2+ entries"
            stabilityLabelView.visibility = View.VISIBLE
        }

        buildDistribution(distributionRow, stats.counts)
    }

    private fun buildDistribution(row: LinearLayout, counts: Map<Mood, Int>) {
        val ctx = requireContext()
        row.removeAllViews()
        for (mood in MoodUtils.allMoods()) {
            val n = counts[mood] ?: 0
            if (n == 0) continue

            val chip = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.marginEnd = dpToPx(12) }
            }

            val dot = View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(MoodUtils.getStyle(ctx, mood).dotColor)
                }
                layoutParams = LinearLayout.LayoutParams(dpToPx(8), dpToPx(8)).also {
                    it.marginEnd = dpToPx(5)
                }
            }
            val text = TextView(ctx).apply {
                text = "${mood.label} $n"
                textSize = 11f
                setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            }
            chip.addView(dot)
            chip.addView(text)
            row.addView(chip)
        }
    }

    private fun formatSigned(v: Double): String {
        val rounded = (v * 10).toInt() / 10.0
        return when {
            rounded > 0  -> "+%.1f".format(rounded)
            rounded < 0  -> "%.1f".format(rounded)
            else         -> "0.0"
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroyView() {
        // Cancel any pending rebuild before nulling the binding
        _binding?.llWeekRows?.removeCallbacks(rebuildCalendarRunnable)
        super.onDestroyView()
        _binding = null
    }
}
