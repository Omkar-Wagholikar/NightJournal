package com.nightjournal.app.ui.home

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.nightjournal.app.R
import com.nightjournal.app.data.JournalEntry
import com.nightjournal.app.databinding.FragmentEntriesBinding
import com.nightjournal.app.ui.entry.NewEntryActivity
import com.nightjournal.app.utils.DateUtils
import com.nightjournal.app.utils.MoodUtils
import com.nightjournal.app.utils.htmlToText
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

class EntriesFragment : Fragment() {

    private var _binding: FragmentEntriesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: HomeViewModel by viewModels()
    private lateinit var adapter: EntryAdapter
    private lateinit var layoutManager: LinearLayoutManager

    // Snapshot of the currently rendered list, used to map a position → month.
    private var currentEntries: List<JournalEntry> = emptyList()

    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentEntriesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutEntriesMonthNav) { v, insets ->
            val statusBarHeight = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            ).top
            val baseTopPadding = (16 * resources.displayMetrics.density).toInt()
            val baseBottomPadding = (12 * resources.displayMetrics.density).toInt()
            v.setPadding(0, baseTopPadding + statusBarHeight, 0, baseBottomPadding)
            insets
        }

        adapter = EntryAdapter { entry -> showEntryPreview(entry) }
        layoutManager = LinearLayoutManager(requireContext())
        binding.rvAllEntries.apply {
            layoutManager = this@EntriesFragment.layoutManager
            adapter = this@EntriesFragment.adapter
        }

        // Default the month label to "now" before any entries arrive
        binding.tvEntriesMonthYear.text = YearMonth.now().format(monthFmt)

        // Update the header whenever scroll position changes
        binding.rvAllEntries.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                updateMonthHeaderFromScroll()
            }
        })

        // Restore search query state across tab switches (TextWatcher won't fire
        // on this programmatic setText since it's installed below).
        val initialQuery = viewModel.searchQuery.value.orEmpty()
        binding.etSearch.setText(initialQuery)
        binding.btnClearSearch.visibility =
            if (initialQuery.isNotEmpty()) View.VISIBLE else View.GONE
        binding.layoutEntriesMonthNav.visibility =
            if (initialQuery.isEmpty()) View.VISIBLE else View.GONE

        viewModel.searchResults.observe(viewLifecycleOwner) { entries ->
            currentEntries = entries
            adapter.submitList(entries) {
                // Once the new list is committed, refresh the header from the
                // top visible position (which may have shifted).
                updateMonthHeaderFromScroll()
            }
            binding.tvEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                viewModel.setSearchQuery(query)
                binding.btnClearSearch.visibility =
                    if (query.isNotEmpty()) View.VISIBLE else View.GONE
                // Month nav doesn't make sense for search results
                binding.layoutEntriesMonthNav.visibility =
                    if (query.isEmpty()) View.VISIBLE else View.GONE
            }
        })

        binding.btnClearSearch.setOnClickListener {
            binding.etSearch.text?.clear()
        }

        // Chronological month nav (entries are sorted createdAt DESC).
        binding.btnEntriesPrevMonth.setOnClickListener { jumpToMonth(forward = false) }
        binding.btnEntriesNextMonth.setOnClickListener { jumpToMonth(forward = true) }
    }

    /** Picks the topmost visible entry's month and updates the header label. */
    private fun updateMonthHeaderFromScroll() {
        if (currentEntries.isEmpty()) return
        val pos = layoutManager.findFirstVisibleItemPosition()
        if (pos < 0 || pos >= currentEntries.size) return
        val month = monthOf(currentEntries[pos]) ?: return
        binding.tvEntriesMonthYear.text = month.format(monthFmt)
    }

    /**
     * Jumps to the first entry of the previous/next month relative to the
     * currently displayed header month.
     *
     * Entries are sorted newest-first. "Forward in time" = scroll UP the list
     * (smaller indices); "back in time" = scroll DOWN the list (larger indices).
     */
    private fun jumpToMonth(forward: Boolean) {
        if (currentEntries.isEmpty()) return
        val currentMonth = runCatching {
            YearMonth.parse(binding.tvEntriesMonthYear.text.toString(), monthFmt)
        }.getOrNull() ?: return

        val targetIndex = if (forward) {
            // Closest month STRICTLY AFTER current (the next chronological month
            // that has at least one entry). Picking minByOrNull gives the smallest
            // such month, which is the nearest one above the current.
            val nextMonth = currentEntries
                .mapNotNull(::monthOf)
                .filter { it.isAfter(currentMonth) }
                .minByOrNull { it }
            nextMonth?.let { m ->
                // Entries are DESC; the first item with this month is its newest entry
                currentEntries.indexOfFirst { monthOf(it) == m }.takeIf { it >= 0 }
            }
        } else {
            // Entries are DESC, so the first entry below current month in list
            // order is the closest earlier month with any entries.
            currentEntries.indexOfFirst { e ->
                val m = monthOf(e) ?: return@indexOfFirst false
                m.isBefore(currentMonth)
            }.takeIf { it >= 0 }
        }

        if (targetIndex != null && targetIndex >= 0) {
            layoutManager.scrollToPositionWithOffset(targetIndex, 0)
            binding.rvAllEntries.post { updateMonthHeaderFromScroll() }
        }
    }

    private fun monthOf(entry: JournalEntry): YearMonth? =
        runCatching { YearMonth.from(LocalDate.parse(entry.date)) }.getOrNull()

    private fun showEntryPreview(entry: JournalEntry) {
        val ctx = requireContext()
        val view = LayoutInflater.from(ctx).inflate(R.layout.dialog_entry_preview, null)

        val tvDate    = view.findViewById<TextView>(R.id.tv_preview_date)
        val tvMood    = view.findViewById<TextView>(R.id.tv_preview_mood)
        val tvTitle   = view.findViewById<TextView>(R.id.tv_preview_title)
        val tvContent = view.findViewById<TextView>(R.id.tv_preview_content)
        val btnEdit   = view.findViewById<TextView>(R.id.btn_preview_edit)
        val btnDelete = view.findViewById<TextView>(R.id.btn_preview_delete)

        tvDate.text = DateUtils.formatEntryMeta(entry.date, entry.createdAt)

        val mood = MoodUtils.fromName(entry.mood)
        val moodStyle = MoodUtils.getStyle(ctx, mood)
        tvMood.text = moodStyle.label
        tvMood.setTextColor(moodStyle.dotColor)
        tvMood.setBackgroundResource(R.drawable.bg_mood_dot)
        tvMood.backgroundTintList = android.content.res.ColorStateList.valueOf(moodStyle.bgColor)

        tvTitle.text = entry.title.ifBlank {
            entry.content.lines().firstOrNull()?.take(60) ?: "Untitled"
        }
        tvContent.text = entry.content.htmlToText().trim()

        val dialog = AlertDialog.Builder(ctx).setView(view).create()

        btnEdit.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(ctx, NewEntryActivity::class.java).apply {
                putExtra(NewEntryActivity.EXTRA_ENTRY_ID, entry.id)
            })
        }
        btnDelete.setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Delete entry?")
                .setMessage("This entry will be permanently removed.")
                .setPositiveButton("Delete") { _, _ ->
                    viewModel.deleteEntry(entry)
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        dialog.window?.setBackgroundDrawableResource(R.drawable.bg_dialog_rounded)
        dialog.show()
    }

    /** Called by HomeFragment's search button to focus the search field. */
    fun focusSearch() {
        binding.etSearch.requestFocus()
        binding.etSearch.postDelayed({
            val imm = requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(binding.etSearch, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }, 100)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
