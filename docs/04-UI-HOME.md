# 4. UI Layer — Home & Calendar

## HomeFragment

**File:** `ui/home/HomeFragment.kt`  
**Layout:** `fragment_home.xml`  
**ViewModel:** `HomeViewModel` (shared with `EntriesFragment`)

The start destination of the navigation graph. It is the first screen the user sees and acts as the entry point to the rest of the app.

### Layout Structure

```
fragment_home.xml (ScrollView or NestedScrollView)
├── Month navigation bar (horizontal LinearLayout)
│   ├── ibPrevMonth  (ImageButton — left arrow)
│   ├── tvMonthTitle (TextView — "April 2026")
│   └── ibNextMonth  (ImageButton — right arrow)
├── rvCalendar (RecyclerView — 7-column grid)
├── moodLegend (horizontal LinearLayout — programmatically filled)
├── tvSectionHeader ("Recent Entries" text)
└── rvRecentEntries (RecyclerView — vertical list)
```

### Fragment Lifecycle and Binding

```kotlin
class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    // ViewModel shared between HomeFragment and EntriesFragment
    // by viewModels() gives a ViewModel scoped to THIS fragment
    // Note: since they share the same Activity, both fragments get the same VM
    // instance via by activityViewModels() if that were used. Currently each
    // fragment gets the same Activity-scoped ViewModel automatically.
    private val viewModel: HomeViewModel by viewModels()

    private lateinit var calendarAdapter: CalendarAdapter
    private lateinit var entryAdapter: EntryAdapter

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupCalendar()        // creates CalendarAdapter, wires to RecyclerView
        setupEntriesList()     // creates EntryAdapter, wires to RecyclerView
        setupMoodLegend()      // programmatically builds 5 mood TextViews
        observeViewModel()     // sets up all LiveData observers
        setupClickListeners()  // wires month nav and search button
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null        // prevent memory leak
    }
}
```

### Calendar Setup

```kotlin
private fun setupCalendar() {
    calendarAdapter = CalendarAdapter(emptyList(), emptyMap()) { date ->
        viewModel.openDayEntry(date)      // lambda: what happens on day tap
    }
    binding.rvCalendar.apply {
        layoutManager = GridLayoutManager(requireContext(), 7)   // 7 columns = days of week
        adapter = calendarAdapter
        isNestedScrollingEnabled = false   // the parent ScrollView handles scrolling
    }
}
```

**Why `GridLayoutManager(context, 7)`?** A 7-column grid naturally maps to a calendar week. Each item is one day tile. Empty cells (nulls for days before the 1st of the month) are set to `INVISIBLE` in the adapter.

### Entries List Setup

```kotlin
private fun setupEntriesList() {
    entryAdapter = EntryAdapter { entry ->
        startActivity(
            Intent(requireContext(), NewEntryActivity::class.java).apply {
                putExtra(NewEntryActivity.EXTRA_ENTRY_ID, entry.id)
            }
        )
    }
    binding.rvRecentEntries.apply {
        layoutManager = LinearLayoutManager(requireContext())
        adapter = entryAdapter
        isNestedScrollingEnabled = false   // parent ScrollView handles scrolling
    }
}
```

Both RecyclerViews have `isNestedScrollingEnabled = false` because they live inside a parent scrollable container. If enabled, they would consume scroll events independently, causing only a few items to be visible.

### Mood Legend Setup (Programmatic Views)

The mood legend is built in code rather than XML because it needs dynamic colors from the theme:

```kotlin
private fun setupMoodLegend() {
    val density = resources.displayMetrics.density
    val cornerPx = 8f * density       // 8dp corner radius in pixels

    MoodUtils.allMoods().forEachIndexed { index, mood ->
        val style = MoodUtils.getStyle(requireContext(), mood)
        val tile = TextView(requireContext()).apply {
            text = mood.label              // "rad", "good", "meh", "bad", "awful"
            gravity = Gravity.CENTER
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(style.dotColor)   // mood-specific foreground color
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerPx
                setColor(style.bgColor)    // mood-specific background color
            }
            layoutParams = LinearLayout.LayoutParams(0, (32 * density).toInt()).apply {
                weight = 1f                // equal-width tiles using weight
                if (index > 0) marginStart = (4 * density).toInt()   // 4dp gap between tiles
            }
        }
        binding.moodLegend.addView(tile)
    }
}
```

**Note on `GradientDrawable`:** This is used to create rounded rectangle backgrounds programmatically. `setColor()` sets the fill; `cornerRadius` rounds the corners.

### ViewModel Observation

```kotlin
private fun observeViewModel() {
    // Update month title text
    viewModel.currentMonth.observe(viewLifecycleOwner) { month ->
        binding.tvMonthTitle.text = DateUtils.formatMonthYear(month)
    }

    // Update calendar grid whenever mood map changes
    viewModel.moodMap.observe(viewLifecycleOwner) { moodMap ->
        val month = viewModel.currentMonth.value ?: return@observe
        val days = DateUtils.calendarDaysForMonth(month)
        calendarAdapter.update(days, moodMap)
    }

    // Update recent entries list
    viewModel.recentEntries.observe(viewLifecycleOwner) { entries ->
        entryAdapter.submitList(entries)
    }

    // Handle one-shot day navigation events
    viewModel.dayNavEvent.observe(viewLifecycleOwner) { event ->
        when (event) {
            is HomeViewModel.DayNavEvent.OpenExisting -> {
                startActivity(Intent(requireContext(), NewEntryActivity::class.java).apply {
                    putExtra(NewEntryActivity.EXTRA_ENTRY_ID, event.entryId)
                })
                viewModel.onDayNavHandled()   // clear event to prevent re-navigation on rotation
            }
            is HomeViewModel.DayNavEvent.CreateNew -> {
                startActivity(Intent(requireContext(), NewEntryActivity::class.java).apply {
                    putExtra(NewEntryActivity.EXTRA_DATE, event.date)
                })
                viewModel.onDayNavHandled()
            }
            null -> { /* already handled */ }
        }
    }
}
```

**Why `onDayNavHandled()`?** Without clearing the event, if the screen rotates while the NewEntryActivity is open, the HomeFragment would re-observe the still-set `dayNavEvent` LiveData and navigate again. Setting it to null prevents this. This is the "single-live-event" pattern.

### Click Listeners

```kotlin
private fun setupClickListeners() {
    binding.ibPrevMonth.setOnClickListener { viewModel.goToPrevMonth() }
    binding.ibNextMonth.setOnClickListener { viewModel.goToNextMonth() }

    binding.ibSearch.setOnClickListener {
        // Switch to Entries tab and open the search field
        val entriesFragment = parentFragmentManager.fragments
            .filterIsInstance<EntriesFragment>()
            .firstOrNull()
        entriesFragment?.focusSearch()
        // Also switch bottom nav tab
        (requireActivity() as MainActivity).let {
            it.binding.bottomNav.selectedItemId = R.id.nav_entries
        }
    }
}
```

---

## HomeViewModel

**File:** `ui/home/HomeViewModel.kt`

```kotlin
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = JournalRepository(application)
    ...
}
```

This ViewModel is shared between `HomeFragment` and `EntriesFragment`. Because both fragments are in the same Activity, `by viewModels()` in each fragment resolves to the same ViewModel instance (Activity-scoped by default).

### State Managed

| Property | Type | Source | Purpose |
|----------|------|--------|---------|
| `recentEntries` | `LiveData<List<JournalEntry>>` | `dao.getRecentEntries()` | Last 10 entries for home screen |
| `allEntries` | `LiveData<List<JournalEntry>>` | `dao.getAllEntries()` | All entries for Entries tab |
| `_currentMonth` | `MutableLiveData<YearMonth>` | In-memory | Currently displayed calendar month |
| `_moodMap` | `MutableLiveData<Map<String, String>>` | DB query result | date→mood for calendar coloring |
| `_searchQuery` | `MutableLiveData<String>` | User input | Current search text |
| `searchResults` | `LiveData<List<JournalEntry>>` | `switchMap` derived | Search results or all entries |
| `_dayNavEvent` | `MutableLiveData<DayNavEvent?>` | DB lookup result | One-shot navigation trigger |

### Month Navigation Implementation

```kotlin
fun goToPrevMonth() {
    _currentMonth.value = _currentMonth.value?.minusMonths(1)
    loadMoodMapForCurrentMonth()
}

fun goToNextMonth() {
    _currentMonth.value = _currentMonth.value?.plusMonths(1)
    loadMoodMapForCurrentMonth()
}

private fun loadMoodMapForCurrentMonth() {
    val month = _currentMonth.value ?: return
    viewModelScope.launch {
        val start = month.atDay(1).toString()          // "2026-04-01"
        val end   = month.atEndOfMonth().toString()    // "2026-04-30"
        _moodMap.postValue(repository.parseMoodMapForMonth(start, end))
    }
}
```

`postValue()` is used instead of `value =` because `loadMoodMapForCurrentMonth` is called inside a coroutine that may be on a background dispatcher. `postValue()` safely enqueues the update on the main thread.

### Auto-Refresh Pattern

```kotlin
private val entriesObserver = Observer<List<JournalEntry>> {
    loadMoodMapForCurrentMonth()    // reloads mood map whenever entries change
}

init {
    allEntries.observeForever(entriesObserver)
}

override fun onCleared() {
    super.onCleared()
    allEntries.removeObserver(entriesObserver)   // prevent leak when VM is destroyed
}
```

This means the calendar always reflects the current state of entries. After the user saves an entry in `NewEntryActivity`, Room invalidates the `getAllEntries()` LiveData, the observer fires, `loadMoodMapForCurrentMonth()` re-queries the DB, and `_moodMap` is updated — all automatically, before the user even returns to the home screen.

### Search via switchMap

```kotlin
private val _searchQuery = MutableLiveData("")

val searchResults: LiveData<List<JournalEntry>> = _searchQuery.switchMap { query ->
    if (query.isBlank()) allEntries else repository.searchEntries(query)
}

fun setSearchQuery(query: String) {
    _searchQuery.value = query
}
```

`switchMap` is a transformation: when `_searchQuery` changes, it calls the lambda and subscribes to the returned LiveData. If the previous LiveData subscription is still active, it's cancelled first. This means:
- Empty query → subscribes to `allEntries` (all entries, reactive)
- Non-empty query → subscribes to `repository.searchEntries(query)` (filtered, reactive)
- No extra coroutines or manual cancellation needed

### Day Navigation Events

```kotlin
sealed class DayNavEvent {
    data class OpenExisting(val entryId: Long) : DayNavEvent()
    data class CreateNew(val date: String) : DayNavEvent()
}

private val _dayNavEvent = MutableLiveData<DayNavEvent?>()
val dayNavEvent: LiveData<DayNavEvent?> = _dayNavEvent

fun openDayEntry(date: LocalDate) {
    viewModelScope.launch {
        val entry = repository.getEntryForDate(date.toString())
        _dayNavEvent.postValue(
            if (entry != null) DayNavEvent.OpenExisting(entry.id)
            else DayNavEvent.CreateNew(date.toString())
        )
    }
}

fun onDayNavHandled() {
    _dayNavEvent.value = null
}
```

The sealed class ensures all navigation outcomes are exhaustive in the `when` expression in the fragment.

---

## CalendarAdapter

**File:** `ui/home/CalendarAdapter.kt`  
**Item Layout:** `item_calendar_day.xml`

Not a `ListAdapter` — uses plain `RecyclerView.Adapter` because `notifyDataSetChanged()` is acceptable for monthly grid updates (at most ~35 items).

### Constructor

```kotlin
class CalendarAdapter(
    private var days: List<LocalDate?>,          // may contain nulls for blank cells
    private var moodMap: Map<String, String>,     // date string → mood enum name
    private val onDayClick: (LocalDate) -> Unit  // lambda for day tap callback
) : RecyclerView.Adapter<CalendarAdapter.DayViewHolder>()
```

### ViewHolder

```kotlin
inner class DayViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
    val flTile: FrameLayout = itemView.findViewById(R.id.fl_day_tile)
    val vTileBg: View       = itemView.findViewById(R.id.v_tile_bg)
    val vTodayRing: View    = itemView.findViewById(R.id.v_today_ring)
    val tvNumber: TextView  = itemView.findViewById(R.id.tv_day_number)
}
```

**Note:** `CalendarAdapter` uses `findViewById` directly (not View Binding) because it accesses views by ID in `item_calendar_day.xml`.

### Binding Logic

```kotlin
override fun onBindViewHolder(holder: DayViewHolder, position: Int) {
    val date = days[position]

    // Null date = blank cell for calendar alignment
    if (date == null) {
        holder.flTile.visibility = View.INVISIBLE
        holder.itemView.isClickable = false
        return
    }

    holder.flTile.visibility = View.VISIBLE
    holder.itemView.isClickable = true
    holder.tvNumber.text = date.dayOfMonth.toString()

    val isToday = date == today
    holder.vTodayRing.visibility = if (isToday) View.VISIBLE else View.GONE

    val cornerPx = 8f * context.resources.displayMetrics.density

    val moodName = moodMap[date.toString()]     // O(1) HashMap lookup
    if (moodName != null) {
        // Day has an entry — show mood color
        val style = MoodUtils.getStyle(context, MoodUtils.fromName(moodName))
        holder.vTileBg.background = tileBg(style.bgColor, cornerPx)
        holder.tvNumber.setTextColor(style.dotColor)
    } else {
        // Day has no entry — use surface color from current theme
        val tv = TypedValue()
        context.theme.resolveAttribute(R.attr.bgSurface, tv, true)
        holder.vTileBg.background = tileBg(tv.data, cornerPx)
        holder.tvNumber.setTextColor(
            if (isToday) ContextCompat.getColor(context, R.color.text_primary)
            else ContextCompat.getColor(context, R.color.text_hint)
        )
    }

    holder.itemView.setOnClickListener { onDayClick(date) }
}
```

**Theme-aware background:** `context.theme.resolveAttribute(R.attr.bgSurface, tv, true)` reads the `bgSurface` custom attribute from the currently active theme. This is how the calendar adapts to the 5 different color themes.

### Day Grid Generation

The `List<LocalDate?>` passed to the adapter is generated by `DateUtils.calendarDaysForMonth()`:

```
April 2026 starts on Wednesday (index 3 in ISO week, but Sun=0 so index 3):
Position: 0    1    2    3      4      5      6      7    ...  34
Content:  null null null Apr1   Apr2   Apr3   Apr4   Apr5 ...  Apr30
Display:  [ ]  [ ]  [ ]  [1]   [2]    [3]    [4]    [5]  ...  [30]
           Sun  Mon  Tue  Wed    Thu    Fri    Sat
```

---

## EntryAdapter

**File:** `ui/home/EntryAdapter.kt`  
**Item Layout:** `item_journal_entry.xml`

Uses `ListAdapter<JournalEntry, ViewHolder>` with a `DiffUtil.ItemCallback` for efficient updates:

```kotlin
private val DIFF = object : DiffUtil.ItemCallback<JournalEntry>() {
    override fun areItemsTheSame(old: JournalEntry, new: JournalEntry) = old.id == new.id
    override fun areContentsTheSame(old: JournalEntry, new: JournalEntry) = old == new
}
```

`areItemsTheSame`: identifies same entry by ID (was it moved? deleted? added?)  
`areContentsTheSame`: identifies whether content changed (triggers rebind only for changed items)

### Card Layout Elements

```
item_journal_entry.xml
├── vMoodDot (View — circular mood-colored dot)
├── tvMoodBadge ("✦" character — colored)
├── tvMeta ("Today · 10:30 PM")
├── tvTitle (entry title or first 40 chars of content)
├── tvSnippet (rest of content, up to 80 chars)
└── cgTags (ChipGroup — dynamically filled)
```

### Binding Logic

```kotlin
override fun onBindViewHolder(holder: ViewHolder, position: Int) {
    val entry = getItem(position)          // ListAdapter provides this
    val style = MoodUtils.getStyle(context, entry.parseMood())

    // Mood badge coloring
    holder.binding.vMoodDot.background = circleDrawable(style.bgColor)
    holder.binding.tvMoodBadge.setTextColor(style.dotColor)

    // Meta: smart date + time
    holder.binding.tvMeta.text = DateUtils.formatEntryMeta(entry.date, entry.createdAt)

    // Title: use entry.title if set, otherwise derive from content
    val plainContent = entry.content.htmlToText()
    val lines = plainContent.lines()
    holder.binding.tvTitle.text = entry.title.ifBlank {
        lines.firstOrNull()?.take(40) ?: "(no title)"
    }

    // Snippet: second line onward, up to 80 chars
    val snippet = lines.drop(1).joinToString(" ").take(80).trimEnd()
    holder.binding.tvSnippet.text = snippet
    holder.binding.tvSnippet.visibility = if (snippet.isBlank()) View.GONE else View.VISIBLE

    // Tags: rebuild chips dynamically
    holder.binding.cgTags.removeAllViews()
    entry.getTagList().forEach { tag ->
        holder.binding.cgTags.addView(Chip(context).apply {
            text = tag
            isClickable = false
            isCheckable = false
        })
    }

    holder.binding.root.setOnClickListener { onEntryClick(entry) }
}
```

`entry.content.htmlToText()` calls the `HtmlUtils` extension function to strip any HTML formatting before displaying as plain text in the card.

---

## EntriesFragment

**File:** `ui/home/EntriesFragment.kt`  
**Layout:** `fragment_entries.xml`

The full entry list screen, accessed via the "Entries" bottom nav tab.

### Layout Structure

```
fragment_entries.xml
├── Search bar layout (etSearch + ibClearSearch)
├── rvEntries (RecyclerView — full list)
└── tvEmpty ("No entries found" — shown when list is empty)
```

### Search Bar Behavior

```kotlin
binding.etSearch.addTextChangedListener { editable ->
    val query = editable?.toString() ?: ""
    viewModel.setSearchQuery(query)
    binding.ibClearSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
}

binding.ibClearSearch.setOnClickListener {
    binding.etSearch.text?.clear()
    viewModel.setSearchQuery("")
}
```

Search is real-time — every keystroke fires `setSearchQuery()`, which updates `_searchQuery` LiveData, which triggers `switchMap`, which emits new search results to the adapter.

### Observation

```kotlin
viewModel.searchResults.observe(viewLifecycleOwner) { entries ->
    entryAdapter.submitList(entries)
    binding.tvEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
}
```

### `focusSearch()` Method

Called externally by `HomeFragment` when the user taps the search icon:
```kotlin
fun focusSearch() {
    binding.etSearch.requestFocus()
    val imm = requireContext().getSystemService(InputMethodManager::class.java)
    imm.showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT)
}
```
This programmatically opens the keyboard and focuses the search field.
