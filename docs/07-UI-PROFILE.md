# 7. UI Layer — Profile & Settings

## ProfileFragment

**File:** `ui/profile/ProfileFragment.kt`  
**Layout:** `fragment_profile.xml`  
**ViewModel:** `ProfileViewModel`

The Profile screen provides data management (export/import) and visual customization (themes). It also shows aggregate stats about the user's journaling habit.

### Layout Structure

```
fragment_profile.xml (ScrollView)
├── Stats card (CardView)
│   └── tvEntryCount ("42 entries")
├── Export card (CardView)
│   ├── tvExportDesc ("Back up your entries as a CSV file")
│   └── btnExport (Button)
├── Import card (CardView)
│   ├── tvImportDesc ("Import entries from a CSV file")
│   └── btnImport (Button)
└── Theme card (CardView)
    ├── tvThemeLabel ("Color Theme")
    └── themeSwatchRow (horizontal LinearLayout — 5 circular views)
```

### Fragment Setup

```kotlin
class ProfileFragment : Fragment() {
    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ProfileViewModel by viewModels()

    // Activity Result launchers (registered before onStart)
    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let { writeCsvToUri(it) } }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { readCsvFromUri(it) } }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupExportImport()
        setupThemeSwatches()
        observeViewModel()
    }
}
```

**Why `registerForActivityResult` before `onStart`?** The Activity Result API requires launchers to be registered before the fragment moves to `STARTED` state. Registering them as field initializers (before `onViewCreated`) ensures this.

---

## CSV Export Flow

### Step-by-Step

```
User taps "Export"
    │
    ▼
exportLauncher.launch("night_journal_backup.csv")
    │ Opens system file picker (ACTION_CREATE_DOCUMENT)
    │ User chooses save location and filename
    ▼
exportLauncher callback: uri = content://...
    │
    ▼
writeCsvToUri(uri)
    │ val entries = viewModel.allEntries.value ?: return
    │ val csvContent = CsvManager.export(entries)
    │ requireContext().contentResolver.openOutputStream(uri)?.use { stream ->
    │     stream.write(csvContent.toByteArray(Charsets.UTF_8))
    │ }
    │ showToast("${entries.size} entries exported")
    ▼
Done — file saved to user-chosen location
```

### Why `contentResolver.openOutputStream(uri)`?

The file picker returns a `content://` URI, not a file path. `contentResolver.openOutputStream(uri)` is the correct way to write to a URI — it works for local files, cloud storage (Drive, Dropbox), etc. without the app needing to know the actual path.

```kotlin
private fun writeCsvToUri(uri: Uri) {
    val entries = viewModel.allEntries.value
    if (entries.isNullOrEmpty()) {
        showToast("No entries to export")
        return
    }
    try {
        val csvContent = CsvManager.export(entries)
        requireContext().contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(csvContent.toByteArray(Charsets.UTF_8))
        }
        showToast("${entries.size} entries exported")
    } catch (e: Exception) {
        showToast("Export failed: ${e.message}")
    }
}
```

---

## CSV Import Flow

### Step-by-Step

```
User taps "Import"
    │
    ▼
importLauncher.launch(arrayOf("text/*", "application/octet-stream"))
    │ Opens system file picker (ACTION_OPEN_DOCUMENT)
    │ User selects a CSV file
    ▼
importLauncher callback: uri = content://...
    │
    ▼
readCsvFromUri(uri)
    │ val bytes = contentResolver.openInputStream(uri)?.readBytes() ?: return
    │ // Strip UTF-8 BOM if present (EF BB BF)
    │ val csvText = if (bytes.size >= 3 &&
    │                   bytes[0] == 0xEF.toByte() &&
    │                   bytes[1] == 0xBB.toByte() &&
    │                   bytes[2] == 0xBF.toByte()) {
    │     String(bytes.drop(3).toByteArray(), Charsets.UTF_8)
    │ } else {
    │     String(bytes, Charsets.UTF_8)
    │ }
    │ viewModel.importCsv(csvText)
    ▼
ProfileViewModel.importCsv(csvText)
    │ viewModelScope.launch {
    │   val existingDates = repository.getAllDates().toSet()
    │   val newEntries = CsvManager.parse(csvText, existingDates)
    │   newEntries.forEach { repository.insert(it) }
    │   _importResult.postValue(newEntries.size)
    │ }
    ▼
Fragment observes importResult:
    │ 0     → showToast("No new entries found")
    │ n > 0 → showToast("$n entries imported")
```

### Why Accept `application/octet-stream`?

Some file managers report CSV files as `application/octet-stream` (generic binary) rather than `text/csv` or `text/*`. Accepting both MIME types ensures the file picker works on all devices and file managers.

### UTF-8 BOM Handling

Excel and some tools save CSV files with a UTF-8 BOM (Byte Order Mark: `EF BB BF`) at the start. This renders as garbage characters (`ï»¿`) in the first column header if not stripped. The fragment strips it before passing to the parser. The parser also handles it in the header column check as an extra safety net.

```kotlin
private fun readCsvFromUri(uri: Uri) {
    try {
        val bytes = requireContext().contentResolver.openInputStream(uri)?.readBytes()
            ?: return
        val csvText = stripBom(bytes)
        viewModel.importCsv(csvText)
    } catch (e: Exception) {
        showToast("Import failed: ${e.message}")
    }
}

private fun stripBom(bytes: ByteArray): String {
    return if (bytes.size >= 3 &&
               bytes[0] == 0xEF.toByte() &&
               bytes[1] == 0xBB.toByte() &&
               bytes[2] == 0xBF.toByte()) {
        String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    } else {
        String(bytes, Charsets.UTF_8)
    }
}
```

---

## Theme Switcher

### Setup

```kotlin
private fun setupThemeSwatches() {
    val density = resources.displayMetrics.density
    val sizePx = (40 * density).toInt()         // 40dp circular swatch
    val currentTheme = ThemeManager.getTheme(requireContext())

    ThemeManager.AppTheme.values().forEach { theme ->
        val swatch = View(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                marginStart = (8 * density).toInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL    // circle
                setColor(theme.swatchColor)
                if (theme == currentTheme) {
                    // White stroke on the active theme
                    setStroke((3 * density).toInt(), Color.WHITE)
                }
            }
            setOnClickListener {
                if (theme != ThemeManager.getTheme(requireContext())) {
                    ThemeManager.setTheme(requireContext(), theme)
                    requireActivity().recreate()    // restart activity to apply new theme
                }
            }
        }
        binding.themeSwatchRow.addView(swatch)
    }
}
```

### Why `requireActivity().recreate()`?

Android themes are applied once during `setContentView()`. There's no way to change the theme of a running window without recreating it. `recreate()` destroys and recreates the Activity (and all its fragments), causing `getTheme()` to be called again with the new theme.

The new theme is already saved in `SharedPreferences` before `recreate()` is called, so the overridden `getTheme()` picks it up on the next `onCreate()`.

---

## ProfileViewModel

**File:** `ui/profile/ProfileViewModel.kt`

```kotlin
class ProfileViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = JournalRepository(application)

    val allEntries: LiveData<List<JournalEntry>> = repository.allEntries

    private val _importResult = MutableLiveData<Int>()
    val importResult: LiveData<Int> = _importResult

    fun importCsv(csvText: String) {
        viewModelScope.launch {
            val existingDates = withContext(Dispatchers.IO) {
                repository.getAllDates().toSet()    // Set for O(1) duplicate lookup
            }
            val newEntries = withContext(Dispatchers.Default) {
                CsvManager.parse(csvText, existingDates)  // CPU-bound parsing
            }
            withContext(Dispatchers.IO) {
                newEntries.forEach { repository.insert(it) }
            }
            _importResult.postValue(newEntries.size)
        }
    }
}
```

**Dispatcher choices:**
- `Dispatchers.IO` — for DB operations (`getAllDates()`, `repository.insert()`)
- `Dispatchers.Default` — for CPU-bound CSV parsing (string splitting, date parsing)
- `_importResult.postValue()` — posts to main thread from background coroutine

### Entry Count Display

```kotlin
viewModel.allEntries.observe(viewLifecycleOwner) { entries ->
    binding.tvEntryCount.text = "${entries.size} entries"
}
```

Uses the reactive `allEntries` LiveData — updates automatically whenever entries are added or deleted, even while the Profile fragment is visible.
