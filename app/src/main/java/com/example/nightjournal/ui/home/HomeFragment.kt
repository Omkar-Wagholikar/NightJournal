package com.nightjournal.app.ui.home

import android.content.Intent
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
import androidx.recyclerview.widget.LinearLayoutManager
import com.nightjournal.app.R
import com.nightjournal.app.databinding.FragmentHomeBinding
import com.nightjournal.app.ui.entry.NewEntryActivity
import com.nightjournal.app.utils.DateUtils
import com.nightjournal.app.utils.MoodUtils
import java.time.LocalDate
import java.time.YearMonth

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private val viewModel: HomeViewModel by viewModels()

    private lateinit var entryAdapter: EntryAdapter

    // Debounce token: coalesce rapid observer fires into a single calendar rebuild
    private val rebuildCalendarRunnable = Runnable {
        val b = _binding ?: return@Runnable
        val month = viewModel.currentMonth.value ?: YearMonth.now()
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
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        ViewCompat.setOnApplyWindowInsetsListener(binding.llHomeTopBar) { v, insets ->
            val statusBarHeight = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            ).top
            val basePadding = (18 * resources.displayMetrics.density).toInt()
            val baseTopPadding = (16 * resources.displayMetrics.density).toInt()
            val baseBottomPadding = (4 * resources.displayMetrics.density).toInt()
            v.setPadding(basePadding, baseTopPadding + statusBarHeight, basePadding, baseBottomPadding)
            insets
        }

        setupTodayHeader()
        setupEntriesList()
        observeViewModel()
        setupClickListeners()
    }

    private fun setupTodayHeader() {
        binding.tvDayOfWeek.text = viewModel.todayDayOfWeek
        binding.tvTodayDate.text = viewModel.todayDateLabel
    }

    private fun setupEntriesList() {
        entryAdapter = EntryAdapter { entry ->
            startActivity(Intent(requireContext(), NewEntryActivity::class.java).apply {
                putExtra(NewEntryActivity.EXTRA_ENTRY_ID, entry.id)
            })
        }
        binding.rvRecentEntries.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = entryAdapter
            isNestedScrollingEnabled = false
        }
    }

    private fun observeViewModel() {
        viewModel.currentMonth.observe(viewLifecycleOwner) { yearMonth ->
            binding.tvMonthYear.text = DateUtils.formatMonthYear(yearMonth)
            scheduleCalendarRebuild()
        }

        viewModel.moodMap.observe(viewLifecycleOwner) { scheduleCalendarRebuild() }

        viewModel.recentEntries.observe(viewLifecycleOwner) { entries ->
            entryAdapter.submitList(entries)
        }

        viewModel.todayEntry.observe(viewLifecycleOwner) { entry ->
            if (entry != null) {
                binding.tvTodayTitle.text = entry.title
                binding.tvTodaySnippet.text = entry.content.take(200)
                binding.tvTodayTitle.visibility = View.VISIBLE
                binding.tvTodaySnippet.visibility = View.VISIBLE
                binding.tvNoEntryToday.visibility = View.GONE
                binding.tvBeginWriting.visibility = View.GONE
            } else {
                binding.tvTodayTitle.visibility = View.GONE
                binding.tvTodaySnippet.visibility = View.GONE
                binding.tvNoEntryToday.visibility = View.VISIBLE
                binding.tvBeginWriting.visibility = View.VISIBLE
            }
        }

        viewModel.dayNavEvent.observe(viewLifecycleOwner) { event ->
            event ?: return@observe
            val intent = Intent(requireContext(), NewEntryActivity::class.java).apply {
                when (event) {
                    is HomeViewModel.DayNavEvent.OpenExisting ->
                        putExtra(NewEntryActivity.EXTRA_ENTRY_ID, event.entryId)
                    is HomeViewModel.DayNavEvent.CreateNew ->
                        putExtra(NewEntryActivity.EXTRA_DATE, event.date)
                }
            }
            startActivity(intent)
            viewModel.onDayNavHandled()
        }
    }

    private fun setupClickListeners() {
        binding.btnPrevMonth.setOnClickListener { viewModel.goToPrevMonth() }
        binding.btnNextMonth.setOnClickListener { viewModel.goToNextMonth() }

        binding.cardToday.setOnClickListener {
            viewModel.openDayEntry(LocalDate.now())
        }

        binding.btnSearch.setOnClickListener {
            requireActivity().findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(
                com.nightjournal.app.R.id.bottom_nav
            ).selectedItemId = com.nightjournal.app.R.id.nav_entries
            view?.postDelayed({
                val navHost = requireActivity().supportFragmentManager
                    .findFragmentById(com.nightjournal.app.R.id.nav_host_fragment)
                val entriesFragment = navHost?.childFragmentManager?.fragments
                    ?.filterIsInstance<EntriesFragment>()?.firstOrNull()
                entriesFragment?.focusSearch()
            }, 150)
        }

        binding.btnNotifications.setOnClickListener { /* TODO */ }
    }

    private fun buildCalendar(b: FragmentHomeBinding, month: YearMonth) {
        val ctx = requireContext()
        val container = b.llWeekRows
        container.removeAllViews()

        val today = LocalDate.now()
        val moodMap = viewModel.moodMap.value ?: emptyMap()

        val accentColor      = ContextCompat.getColor(ctx, R.color.accent)
        val textPrimaryColor = ContextCompat.getColor(ctx, R.color.text_primary)
        val textMutedColor   = ContextCompat.getColor(ctx, R.color.text_muted)
        val textHintColor    = ContextCompat.getColor(ctx, R.color.text_hint)
        val whiteColor       = ContextCompat.getColor(ctx, R.color.white)

        val rowHeightPx    = dpToPx(48)
        val dotSizePx      = dpToPx(7)
        val dotTopMarginPx = dpToPx(4)
        val todayBadgePadH = dpToPx(9)
        val todayBadgePadV = dpToPx(4)
        val todayBadgeRad  = dpToPx(12).toFloat()

        for (weekStart in viewModel.weeksForMonth(month)) {
            val rowLayout = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, rowHeightPx
                ).also { it.bottomMargin = dpToPx(4) }
                gravity = Gravity.CENTER_VERTICAL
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
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { viewModel.openDayEntry(day) }
                }

                val digitColor = when {
                    isToday    -> whiteColor
                    !isInMonth -> textMutedColor
                    isWeekend  -> textHintColor
                    else       -> textPrimaryColor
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

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroyView() {
        _binding?.llWeekRows?.removeCallbacks(rebuildCalendarRunnable)
        super.onDestroyView()
        _binding = null
    }
}
