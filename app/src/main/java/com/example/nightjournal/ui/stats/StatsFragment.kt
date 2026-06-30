package com.example.nightjournal.ui.stats

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.GridLayoutManager
import com.example.nightjournal.R
import com.example.nightjournal.databinding.FragmentStatsBinding
import com.example.nightjournal.ui.stats.StatsViewModel.Period
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

class StatsFragment : Fragment() {

    private var _binding: FragmentStatsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: StatsViewModel by viewModels()

    private lateinit var calendarAdapter: StatsCalendarAdapter
    private lateinit var gridAdapter: ActivityButtonGridAdapter

    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentStatsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupCalendar()
        setupButtonGrid()
        setupPeriodChips()
        setupMonthNav()
        observeViewModel()
    }

    private fun setupCalendar() {
        calendarAdapter = StatsCalendarAdapter(emptyList(), emptySet(), 0xFF6366F1.toInt())
        binding.rvStatsCalendar.apply {
            layoutManager = GridLayoutManager(requireContext(), 7)
            adapter = calendarAdapter
            isNestedScrollingEnabled = false
        }
    }

    private fun setupButtonGrid() {
        gridAdapter = ActivityButtonGridAdapter { button ->
            viewModel.selectButton(button)
        }
        binding.rvButtonGrid.apply {
            layoutManager = GridLayoutManager(requireContext(), 3)
            adapter = gridAdapter
            isNestedScrollingEnabled = false
        }
    }

    private fun setupPeriodChips() {
        binding.chipWeek.setOnClickListener { viewModel.setPeriod(Period.WEEK) }
        binding.chipMonth.setOnClickListener { viewModel.setPeriod(Period.MONTH) }
        binding.chipYear.setOnClickListener { viewModel.setPeriod(Period.YEAR) }
    }

    private fun setupMonthNav() {
        binding.btnStatsPrevMonth.setOnClickListener { viewModel.prevMonth() }
        binding.btnStatsNextMonth.setOnClickListener { viewModel.nextMonth() }
    }

    private fun observeViewModel() {
        viewModel.displayMonth.observe(viewLifecycleOwner) { month ->
            binding.tvStatsMonthYear.text = month.format(monthFmt)
            updateCalendarDays(month)
        }

        viewModel.activeDates.observe(viewLifecycleOwner) { dates ->
            val month = viewModel.displayMonth.value ?: YearMonth.now()
            val highlightColor = viewModel.selectedButton.value
                ?.let { runCatching { Color.parseColor(it.color) }.getOrDefault(0xFF6366F1.toInt()) }
                ?: 0xFF6366F1.toInt()
            calendarAdapter.update(buildDaysList(month), dates, highlightColor)
        }

        viewModel.periodCount.observe(viewLifecycleOwner) { count ->
            val periodLabel = when (viewModel.period.value) {
                Period.WEEK  -> "this week"
                Period.YEAR  -> "this year"
                else         -> "this month"
            }
            val btnName = viewModel.selectedButton.value?.label ?: "activity"
            binding.tvStatsCount.text = "$count"
            binding.tvStatsLabel.text = "days $btnName $periodLabel"
        }

        viewModel.allButtons.observe(viewLifecycleOwner) { buttons ->
            gridAdapter.submitList(buttons)
            if (viewModel.selectedButton.value == null && buttons.isNotEmpty()) {
                viewModel.selectButton(buttons.first())
                gridAdapter.setSelected(buttons.first().id)
            }
        }

        viewModel.selectedButton.observe(viewLifecycleOwner) { button ->
            if (button != null) {
                gridAdapter.setSelected(button.id)
                val count = viewModel.periodCount.value ?: 0
                val periodLabel = when (viewModel.period.value) {
                    Period.WEEK  -> "this week"
                    Period.YEAR  -> "this year"
                    else         -> "this month"
                }
                binding.tvStatsCount.text = "$count"
                binding.tvStatsLabel.text = "days ${button.label} $periodLabel"
            } else {
                binding.tvStatsCount.text = "—"
                binding.tvStatsLabel.text = "select a button below"
            }
        }

        viewModel.period.observe(viewLifecycleOwner) { period ->
            listOf(
                binding.chipWeek to Period.WEEK,
                binding.chipMonth to Period.MONTH,
                binding.chipYear to Period.YEAR
            ).forEach { (chip, p) ->
                val active = period == p
                chip.setTextColor(
                    if (active) 0xFFE2E2F0.toInt() else 0xFF8888A8.toInt()
                )
                chip.background = if (active) {
                    android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = chip.context.resources.displayMetrics.density * 14
                        setColor(0x336366F1.toInt())
                    }
                } else {
                    android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = chip.context.resources.displayMetrics.density * 14
                        setColor(0x00000000)
                        setStroke(1, 0xFF2A2A38.toInt())
                    }
                }
            }
        }
    }

    private fun updateCalendarDays(month: YearMonth) {
        val activeDates = viewModel.activeDates.value ?: emptySet()
        val highlightColor = viewModel.selectedButton.value
            ?.let { runCatching { Color.parseColor(it.color) }.getOrDefault(0xFF6366F1.toInt()) }
            ?: 0xFF6366F1.toInt()
        calendarAdapter.update(buildDaysList(month), activeDates, highlightColor)
    }

    private fun buildDaysList(month: YearMonth): List<LocalDate?> {
        val firstOfMonth = month.atDay(1)
        val startDow = firstOfMonth.dayOfWeek.value % 7  // Sunday=0
        val daysInMonth = month.lengthOfMonth()
        val total = startDow + daysInMonth
        val cells = if (total % 7 == 0) total else total + (7 - total % 7)

        return (0 until cells).map { i ->
            val dayNum = i - startDow + 1
            if (dayNum in 1..daysInMonth) month.atDay(dayNum) else null
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
