# 2. Architecture & Data Flow

## Architectural Pattern

NightJournal follows **MVVM (Model-View-ViewModel)** with a **Repository** layer. Each screen has exactly one ViewModel that owns all business logic and state. Views (Fragments/Activities) are passive — they only observe LiveData and call ViewModel methods.

```
┌─────────────────────────────────────────────────────────────┐
│                        UI LAYER                              │
│                                                             │
│   Fragment / Activity                                       │
│   ├── Inflates layout (View Binding)                        │
│   ├── Observes LiveData via viewLifecycleOwner             │
│   └── Calls ViewModel functions on user interactions       │
│                          │                                  │
│                          │ observes / calls                 │
│                          ▼                                  │
│   ViewModel (AndroidViewModel)                              │
│   ├── Holds MutableLiveData for all UI state               │
│   ├── Runs coroutines in viewModelScope                    │
│   └── Delegates data access to Repository                  │
│                          │                                  │
│                          │ suspend calls / LiveData         │
│                          ▼                                  │
├─────────────────────────────────────────────────────────────┤
│                      DATA LAYER                              │
│                                                             │
│   JournalRepository                                         │
│   ├── Exposes LiveData properties from DAO                 │
│   ├── Wraps suspend DAO calls                              │
│   └── Converts projections (DateMoodPair → Map)            │
│                          │                                  │
│                          │ DAO calls                        │
│                          ▼                                  │
│   JournalDao (Room @Dao interface)                         │
│   ├── @Query, @Insert, @Update, @Delete annotations       │
│   └── Returns LiveData<> for reactive queries              │
│                          │                                  │
│                          │ SQLite                           │
│                          ▼                                  │
│   SQLite (night_journal.db via Room)                       │
│   ├── journal_entries table                                │
│   └── voice_notes table                                    │
├─────────────────────────────────────────────────────────────┤
│                      AI LAYER (optional)                     │
│                                                             │
│   GemmaEngine (singleton)                                   │
│   ├── LiteRT-LM Engine wrapper                             │
│   └── Returns Flow<String> for streaming output            │
│                                                             │
│   AudioPreprocessor                                         │
│   └── WAV/M4A → 16 kHz mono PCM ByteArray                 │
│                                                             │
│   ModelDownloadManager                                      │
│   └── HuggingFace → filesDir Flow<Progress>               │
└─────────────────────────────────────────────────────────────┘
```

---

## Navigation Architecture

### Host: `MainActivity`

`MainActivity` is the single host for the entire app. It contains three main components:

1. **`NavHostFragment`** — a container that swaps fragment destinations in/out
2. **`BottomNavigationView`** — wired to the NavController via `setupWithNavController()`
3. **FAB (Floating Action Button)** — always launches `NewEntryActivity` via Intent

```kotlin
// MainActivity.kt — complete implementation
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController

    override fun getTheme(): Resources.Theme =
        super.getTheme().also {
            it.applyStyle(ThemeManager.getTheme(this).themeResId, true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupNavigation()
        setupFab()
    }

    private fun setupNavigation() {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHostFragment.navController
        binding.bottomNav.setupWithNavController(navController)   // auto-syncs tab selection
    }

    private fun setupFab() {
        binding.fabNewEntry.setOnClickListener {
            startActivity(Intent(this, NewEntryActivity::class.java))
        }
    }
}
```

`setupWithNavController()` does several things automatically:
- Highlights the correct tab when the back stack changes
- Navigates to the correct fragment when a tab is tapped
- Handles back stack management so re-tapping a tab returns to its root

### Fragment Destinations

All four main screens are fragments managed by the navigation graph (`nav_graph.xml`):

| ID | Fragment Class | Tab |
|----|---------------|-----|
| `nav_home` | `HomeFragment` | Home — start destination |
| `nav_entries` | `EntriesFragment` | Entries |
| `nav_voice` | `VoiceNotesFragment` | Voice |
| `nav_profile` | `ProfileFragment` | Profile |

The navigation graph has **no `<action>` elements** — all navigation between the top-level tabs is handled automatically by `setupWithNavController()`. The nav graph is declarative but imperative navigation isn't needed at this level.

### Second Activity: `NewEntryActivity`

Entry creation and editing uses a **separate Activity** (not a fragment). This design choice means:
- The entry screen has its own back stack entry
- Activity result callbacks work naturally for file pickers
- The ViewModel (`NewEntryViewModel`) survives independently of the home fragment lifecycle

Launched with:
```kotlin
// New entry (from FAB):
startActivity(Intent(this, NewEntryActivity::class.java))

// Edit existing (from entry card tap):
startActivity(Intent(...).apply {
    putExtra(NewEntryActivity.EXTRA_ENTRY_ID, entry.id)
})

// Create for specific date (from calendar day tap):
startActivity(Intent(...).apply {
    putExtra(NewEntryActivity.EXTRA_DATE, "2026-04-30")
})
```

---

## View Binding

The entire app uses **View Binding** (not Data Binding, not Kotlin synthetics). View Binding generates a type-safe binding class for each layout XML file.

**How it works:**
- `buildFeatures { viewBinding = true }` in `build.gradle.kts` enables it
- For `fragment_home.xml`, Room generates `FragmentHomeBinding`
- For `activity_main.xml`, Room generates `ActivityMainBinding`
- For `item_journal_entry.xml`, Room generates `ItemJournalEntryBinding`

**Pattern in Fragments** (null-safety required because fragment views can be destroyed while the fragment survives):
```kotlin
class HomeFragment : Fragment() {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!           // non-null accessor

    override fun onCreateView(...): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null    // prevent memory leak — view is destroyed but fragment lives on
    }
}
```

**Pattern in Activities** (simpler — no nullable needed):
```kotlin
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    override fun onCreate(...) {
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
    }
}
```

**Pattern in RecyclerView adapters:**
```kotlin
override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
    val binding = ItemJournalEntryBinding.inflate(
        LayoutInflater.from(parent.context), parent, false
    )
    return ViewHolder(binding)
}
```

All view references use `binding.viewId` — compile-time safe, no `findViewById()` calls anywhere.

---

## ViewModel Instantiation (No Dependency Injection)

The app uses no DI framework (no Hilt, no Koin, no Dagger). Each ViewModel instantiates its own Repository:

```kotlin
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = JournalRepository(application)
    ...
}
```

The Repository in turn uses the database singleton:
```kotlin
class JournalRepository(context: Context) {
    private val dao = JournalDatabase.getInstance(context).journalDao()
}
```

The `JournalDatabase` singleton uses double-checked locking:
```kotlin
@Volatile private var INSTANCE: JournalDatabase? = null

fun getInstance(context: Context): JournalDatabase =
    INSTANCE ?: synchronized(this) {
        INSTANCE ?: Room.databaseBuilder(...).build()
            .also { INSTANCE = it }
    }
```

`@Volatile` ensures that the write to `INSTANCE` is visible to all threads immediately. The outer null check avoids acquiring the lock on every call (fast path). The inner null check handles the race condition where two threads both pass the outer check simultaneously.

**Why `AndroidViewModel` instead of `ViewModel`?**  
`AndroidViewModel` receives an `Application` context in its constructor. This is needed because ViewModels must not hold a reference to an `Activity` or `Fragment` context (which can be destroyed during rotation), but they need a context to obtain the database and other application-level resources. The `Application` context lives for the entire app lifetime.

---

## Lifecycle Ownership and LiveData Observation

### Fragment Observation Pattern

All LiveData in fragments is observed with `viewLifecycleOwner`:
```kotlin
viewModel.currentMonth.observe(viewLifecycleOwner) { month ->
    binding.tvMonthTitle.text = DateUtils.formatMonthYear(month)
}
```

`viewLifecycleOwner` is the lifecycle of the fragment's **view**, not the fragment itself. This is critical because:
- A fragment can survive while its view is destroyed (back stack management)
- If you used `this` instead of `viewLifecycleOwner`, observers would remain active even when the view is null, causing potential crashes when the observer tries to update views that no longer exist

### ViewModel Lifetime

```
Activity/Fragment created ──► ViewModel created
         │
Configuration change (rotation) ──► Activity/Fragment destroyed
         │                            ViewModel SURVIVES
         │
Activity/Fragment recreated ──► same ViewModel instance returned
         │
Activity/Fragment finished ──► ViewModel.onCleared() called
```

This means recording state, transcription progress, and all other ViewModel state survive screen rotation automatically.

### The `observeForever` Pattern (HomeViewModel)

`HomeViewModel` uses `observeForever` to keep the mood map in sync even when no fragment is observing:

```kotlin
private val entriesObserver = Observer<List<JournalEntry>> {
    loadMoodMapForCurrentMonth()
}

init {
    allEntries.observeForever(entriesObserver)  // starts in init block
}

override fun onCleared() {
    super.onCleared()
    allEntries.removeObserver(entriesObserver)  // cleanup when ViewModel dies
}
```

Why `observeForever` instead of observing in the fragment? Because the update needs to happen whenever entries change — even if the HomeFragment is not currently visible (e.g., the user is on the Entries tab). When they switch back to Home, the calendar is already up to date.

---

## Coroutine Usage

| Scope | Usage |
|-------|-------|
| `viewModelScope.launch` | Most ViewModel operations (DB reads/writes, AI operations) |
| `Dispatchers.IO` | Database queries, file I/O, audio capture, HTTP downloads |
| `Dispatchers.Main` | Posting to LiveData from background operations |
| `Handler(Looper.getMainLooper())` | Timer callbacks at 200ms intervals during recording |

**Standard pattern for database writes:**
```kotlin
fun saveEntry(title: String, ...) {
    viewModelScope.launch {              // on Main dispatcher by default
        withContext(Dispatchers.IO) {    // switches to IO for DB write
            repository.insert(entry)
        }
        _saveSuccess.value = true        // back on Main to update UI
    }
}
```

**Pattern for streaming AI output:**
```kotlin
viewModelScope.launch(Dispatchers.IO) {
    gemmaEngine.transcribeAudio(bytes).collect { chunk ->
        withContext(Dispatchers.Main) {
            _transcription.value = (_transcription.value ?: "") + chunk
        }
    }
}
```

---

## Data Flow Examples

### Creating a New Journal Entry

```
User taps FAB
    │
    ▼
MainActivity.fabNewEntry.setOnClickListener
    │ startActivity(Intent(NewEntryActivity))
    ▼
NewEntryActivity.onCreate()
    │ viewModel = ViewModelProvider(this)[NewEntryViewModel::class]
    │ binding = ActivityNewEntryBinding.inflate(layoutInflater)
    │ setupMoodChips(), setupTagChips(), setupFormattingToolbar()
    │ observeViewModel()
    ▼
User fills title, content, selects mood, adds tags
    │ viewModel.setMood(mood)
    │ viewModel.addTag(tag)
    ▼
User taps Save
    │ viewModel.saveEntry(title, content, transcribed, targetDate)
    ▼
NewEntryViewModel.saveEntry()
    │ viewModelScope.launch(Dispatchers.IO)
    │   repository.insert(entry)            ← JournalDao.insertEntry() SQL INSERT
    │   _saveSuccess.postValue(true)
    ▼
NewEntryActivity observes saveSuccess
    │ showToast("Entry saved")
    │ finish()
    ▼
Room triggers LiveData invalidation on journal_entries table
    │
    ▼
HomeViewModel.allEntries LiveData notified
    │ entriesObserver fires
    │ loadMoodMapForCurrentMonth()
    ▼
HomeViewModel._moodMap updated
    │
    ▼
HomeFragment observes moodMap
    │ calendarAdapter.update(days, moodMap)
    ▼
Calendar redraws with new mood tile
```

### Calendar Day Tap → Open/Create Entry

```
User taps a day tile in CalendarAdapter
    │ onDayClick(date: LocalDate)
    ▼
HomeFragment passes click to ViewModel:
    viewModel.openDayEntry(date)
    │
    ▼
HomeViewModel.openDayEntry()
    │ viewModelScope.launch {
    │   val entry = repository.getEntryForDate(date.toString())
    │   _dayNavEvent.postValue(
    │       if (entry != null) DayNavEvent.OpenExisting(entry.id)
    │       else DayNavEvent.CreateNew(date.toString())
    │   )
    │ }
    ▼
HomeFragment observes dayNavEvent:
    │ OpenExisting → startActivity with EXTRA_ENTRY_ID
    │ CreateNew    → startActivity with EXTRA_DATE
    │ viewModel.onDayNavHandled()  ← clears event to prevent re-firing on rotation
    ▼
NewEntryActivity.onCreate()
    │ reads intent extras
    │ if EXTRA_ENTRY_ID → viewModel.loadEntry(id)
    │ if EXTRA_DATE     → stores date for save
```

### Voice Recording → AI Transcription

```
User taps mic button in NewEntryActivity
    │ check RECORD_AUDIO permission
    │ if granted: show RecordingBottomSheet
    ▼
RecordingBottomSheet shown (BottomSheetDialogFragment)
    │ Shares same NewEntryViewModel as parent Activity
    ▼
User taps Record in BottomSheet (or mic triggers startRecording)
    │ viewModel.startRecording()
    ▼
NewEntryViewModel.startRecording()
    │ Create AudioRecord(16kHz, mono, PCM_16BIT)
    │ pcmBuffer = ShortArray(4,800,000)
    │ _recordingState → RECORDING
    │ handler.post(timerRunnable)   ← updates timer every 200ms
    │ launchCaptureLoop()
    │   viewModelScope.launch(Dispatchers.IO) {
    │     ar.read(buf, offset, chunk) in loop
    │   }
    ▼
User taps Stop
    │ viewModel.stopRecording(keep=true)
    │   audioRecord.stop() + release()
    │   AudioPreprocessor.writeWavFile(pcmBuffer, count, path)
    │   _voiceNotePath → path
    │   _recordingState → DONE
    ▼
User taps Transcribe in BottomSheet
    │ GemmaEngine.isModelDownloaded() ?
    │   No  → ModelDownloadManager.downloadModel()
    │           emits Progress objects
    │           _transcriptionState → DOWNLOADING
    │   Yes → continue
    ▼
    │ GemmaEngine.initialize() if not ready
    │ _transcriptionState → TRANSCRIBING
    │ AudioPreprocessor.processForGemma(path) → ByteArray
    │ GemmaEngine.transcribeAudio(bytes).collect { chunk →
    │   _transcription.postValue(current + chunk)
    │ }
    │ _transcriptionState → DONE
    ▼
NewEntryActivity observes transcription LiveData
    │ Shows transcription in tvTranscription card
    ▼
User taps Save → entry saved with voiceNotePath + transcribedText
```

---

## Key Architectural Decisions

### Why Separate Activity for Entry Screen?

`NewEntryActivity` is an Activity rather than a Fragment for these reasons:

1. **Independent back stack**: The entry screen has its own system back button behavior without interfering with the fragment back stack managed by Navigation Component
2. **Activity result contracts**: File picker for attachments, calendar export — these are cleanest as Activity-level contracts
3. **ViewModel isolation**: `NewEntryViewModel` holds an `AudioRecord` and a `MediaPlayer`. Having it in a separate Activity process makes cleanup (in `onCleared`) simpler and less coupled to fragment lifecycle

### Why No Dependency Injection?

The project uses manual `JournalRepository(application)` instantiation instead of Hilt/Koin because:
- The data graph is simple: one Repository, one DAO, one Database
- No need for test doubles in the current test setup
- Reduces boilerplate for a personal-use app
- The `@Volatile` singleton pattern on `JournalDatabase` provides the same thread-safety guarantee as DI-managed singletons

### Why `OnConflictStrategy.REPLACE` Instead of Separate Insert/Update?

The DAO uses `REPLACE` for `insertEntry()`. On a conflict (same primary key), Room deletes the old row and inserts the new one. The app uses this for both new entries (new ID, no conflict) and edit saves (existing ID, triggers replace). This simplifies `saveEntry()` in the ViewModel — it doesn't need to know whether it's an insert or update.
