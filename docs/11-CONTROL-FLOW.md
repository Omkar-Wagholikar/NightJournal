# 11. Complete Control Flow & Binding Guide

This document traces every major user interaction from tap to screen update. It explains how View Binding wires XML layouts to Kotlin, how LiveData flows from Room through ViewModels to the UI, and how every screen's state machine works end to end.

---

## Part 1 — App Startup

### Cold Start Sequence

```
Process created
    │
    ▼
Application.onCreate()
    │ (No custom Application class — default Android Application used)
    ▼
MainActivity.getTheme() [called by framework before onCreate]
    │ super.getTheme()                         ← applies manifest base theme
    │ .applyStyle(ThemeManager.getTheme(this)  ← overlays user's saved color theme
    │              .themeResId, force=true)
    │ ThemeManager reads SharedPreferences("nj_prefs") key "app_theme"
    │ Default: PURPLE → R.style.Theme_NightJournal_Purple
    ▼
MainActivity.onCreate(savedInstanceState)
    │
    ├─ binding = ActivityMainBinding.inflate(layoutInflater)
    │  │ Inflates activity_main.xml
    │  │ Creates type-safe binding object with fields:
    │  │   binding.navHostFragment  (FragmentContainerView)
    │  │   binding.bottomNav        (BottomNavigationView)
    │  │   binding.fabNewEntry      (FloatingActionButton)
    │
    ├─ setContentView(binding.root)
    │  │ Window receives the root view
    │  │ All theme attributes resolved at this point
    │
    ├─ setupNavigation()
    │  │ val navHostFragment = supportFragmentManager
    │  │     .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
    │  │ navController = navHostFragment.navController
    │  │ binding.bottomNav.setupWithNavController(navController)
    │  │   └─ wires tab selection ↔ fragment destination
    │
    └─ setupFab()
       └─ binding.fabNewEntry.setOnClickListener {
              startActivity(Intent(this, NewEntryActivity::class.java))
          }
```

### First Fragment: HomeFragment

Navigation Component immediately inflates the start destination (`nav_home` → `HomeFragment`):

```
NavHostFragment inflates HomeFragment
    │
    ▼
HomeFragment.onCreateView()
    │ _binding = FragmentHomeBinding.inflate(inflater, container, false)
    │ Inflates fragment_home.xml — creates all child view references:
    │   binding.ibPrevMonth        (ImageButton)
    │   binding.tvMonthTitle       (TextView)
    │   binding.ibNextMonth        (ImageButton)
    │   binding.rvCalendar         (RecyclerView — 7-col grid)
    │   binding.moodLegend         (LinearLayout — filled programmatically)
    │   binding.rvRecentEntries    (RecyclerView — linear list)
    │ returns binding.root
    ▼
HomeFragment.onViewCreated()
    │
    ├─ viewModel: HomeViewModel
    │  │ by viewModels() → ViewModelProvider(this)[HomeViewModel::class.java]
    │  │ Since this is first access, HomeViewModel is created:
    │  │   HomeViewModel.init {
    │  │       repository = JournalRepository(application)
    │  │       allEntries.observeForever(entriesObserver)  ← sets up auto-refresh
    │  │   }
    │  │ JournalRepository constructor:
    │  │   dao = JournalDatabase.getInstance(context).journalDao()
    │  │   allEntries    = dao.getAllEntries()     ← creates LiveData (Room subscription)
    │  │   recentEntries = dao.getRecentEntries()  ← creates LiveData
    │
    ├─ setupCalendar()
    │  │ CalendarAdapter(emptyList(), emptyMap()) { date → viewModel.openDayEntry(date) }
    │  │ binding.rvCalendar.layoutManager = GridLayoutManager(context, 7)
    │  │ binding.rvCalendar.adapter = calendarAdapter
    │
    ├─ setupEntriesList()
    │  │ EntryAdapter { entry → startActivity(EXTRA_ENTRY_ID = entry.id) }
    │  │ binding.rvRecentEntries.layoutManager = LinearLayoutManager(context)
    │  │ binding.rvRecentEntries.adapter = entryAdapter
    │
    ├─ setupMoodLegend()
    │  │ Creates 5 TextViews programmatically (one per Mood enum value)
    │  │ Each uses MoodUtils.getStyle(context, mood) for colors
    │  │ Adds them to binding.moodLegend (horizontal LinearLayout with weight=1 each)
    │
    ├─ observeViewModel()      ← sets up all LiveData subscriptions
    │  │ (detailed below)
    │
    └─ setupClickListeners()
       │ binding.ibPrevMonth → viewModel.goToPrevMonth()
       └─ binding.ibNextMonth → viewModel.goToNextMonth()
```

### HomeViewModel Observer Subscriptions

```
HomeFragment.observeViewModel() registers:

  viewModel.currentMonth.observe(viewLifecycleOwner) { month →
      binding.tvMonthTitle.text = DateUtils.formatMonthYear(month)
  }
  [immediate emission: YearMonth.now() → "April 2026" shown instantly]

  viewModel.moodMap.observe(viewLifecycleOwner) { moodMap →
      val days = DateUtils.calendarDaysForMonth(viewModel.currentMonth.value!!)
      calendarAdapter.update(days, moodMap)
  }
  [immediate emission: emptyMap() → calendar rendered with no mood colors yet]

  viewModel.recentEntries.observe(viewLifecycleOwner) { entries →
      entryAdapter.submitList(entries)
  }
  [deferred: Room queries DB on IO dispatcher, emits when complete]

  viewModel.dayNavEvent.observe(viewLifecycleOwner) { event →
      when(event) { OpenExisting → ..., CreateNew → ..., null → ignore }
  }
  [immediate: null → nothing happens]
```

Meanwhile, in HomeViewModel's `init` block:
```
allEntries.observeForever(entriesObserver)
    │ Room queries getAllEntries() on background thread
    │ When query completes, emits List<JournalEntry>
    ▼
entriesObserver.onChanged(entries)
    │ loadMoodMapForCurrentMonth()
    │   viewModelScope.launch {
    │     val map = repository.parseMoodMapForMonth(start, end)
    │     _moodMap.postValue(map)
    │   }
    ▼
_moodMap LiveData emits
    │
    ▼
HomeFragment.moodMap observer fires
    │ calendarAdapter.update(days, moodMap)
    ▼
CalendarAdapter.onBindViewHolder() for each cell:
    │ moodMap[date.toString()] → null (no entries yet) or mood name
    │ null → resolve bgSurface attribute → gray surface tile
    │ "GOOD" → MoodUtils.getStyle(GOOD) → green background tile
```

---

## Part 2 — Creating a New Journal Entry

### From FAB Tap to NewEntryActivity

```
User taps FAB (binding.fabNewEntry)
    │
    ▼
MainActivity.fabNewEntry.setOnClickListener
    │ startActivity(Intent(this, NewEntryActivity::class.java))
    │ No extras → new entry mode
    ▼
NewEntryActivity.getTheme()
    │ same theme overlay pattern as MainActivity
    ▼
NewEntryActivity.onCreate()
    │
    ├─ binding = ActivityNewEntryBinding.inflate(layoutInflater)
    │  │ Inflates activity_new_entry.xml
    │  │ Creates binding fields:
    │  │   binding.tvTitle          (TextView — "New Entry")
    │  │   binding.moodContainer    (LinearLayout — will hold mood boxes)
    │  │   binding.etTitle          (EditText)
    │  │   binding.etContent        (EditText)
    │  │   binding.formattingBar    (LinearLayout — Bold/Italic/Heading/Voice)
    │  │   binding.cgTags           (ChipGroup)
    │  │   binding.btnSave          (Button)
    │  │   binding.btnCancel        (Button)
    │  │   binding.btnDelete        (Button — gone by default)
    │  │   binding.transcriptionCard (CardView — gone by default)
    │  │   binding.tvTranscription   (TextView)
    │  │   binding.btnExtractEvents  (Button)
    │
    ├─ val entryId = intent.getLongExtra(EXTRA_ENTRY_ID, -1L)
    │  │ = -1L → new entry mode → binding.btnDelete stays GONE
    │
    ├─ viewModel: NewEntryViewModel
    │  │ by viewModels() → creates NewEntryViewModel
    │  │   NewEntryViewModel.init:
    │  │     repository = JournalRepository(application)
    │  │     (all LiveData initialized to defaults)
    │
    ├─ setupMoodChips()
    │  │ For each mood in Mood.values():
    │  │   val style = MoodUtils.getStyle(this, mood)
    │  │   Creates TextView with mood.label, style.dotColor text, style.bgColor bg
    │  │   Sets layout_weight=1 (equal widths in horizontal LinearLayout)
    │  │   onClick → viewModel.setMood(mood)
    │  │   Stores in moodViews[mood] map
    │  │ Adds all 5 TextViews to binding.moodContainer
    │
    ├─ setupTagChips()
    │  │ refreshTagChips() called → creates "Add tag" Chip only (tags empty)
    │
    ├─ setupFormattingToolbar()
    │  │ btnBold   → wrapSelection(binding.etContent, "**", "**")
    │  │ btnItalic → wrapSelection(binding.etContent, "_", "_")
    │  │ btnHeading → prependLine(binding.etContent, "# ")
    │  │ btnVoice  → checkPermission → showRecordingBottomSheet()
    │
    ├─ observeViewModel()
    │  │ (all LiveData subscriptions — detailed below)
    │
    └─ setupSaveButton(targetDate = null)
       └─ binding.btnSave.setOnClickListener {
              viewModel.saveEntry(
                  title = binding.etTitle.text.toString(),
                  content = binding.etContent.text.toString(),
                  transcribed = binding.tvTranscription.text?.toString(),
                  targetDate = null   ← save for today
              )
          }
```

### NewEntryActivity Observer Subscriptions

```
observeViewModel() registers:

viewModel.selectedMood.observe(this) { mood →
    moodViews.forEach { (m, view) →
        view.background = moodBoxBackground(
            style = MoodUtils.getStyle(this, m),
            selected = (m == mood)
        )
    }
}
[initial: null → all boxes have no stroke]

viewModel.tags.observe(this) { tags →
    refreshTagChips()
    // Rebuilds entire ChipGroup: one chip per tag + "Add" chip
}
[initial: emptyList() → only "Add tag" chip shown]

viewModel.recordingState.observe(this) { state →
    binding.btnVoice.setColorFilter(when(state) {
        RECORDING → RED
        PAUSED, DONE → accentColor
        IDLE → secondaryColor
    })
}
[initial: IDLE → secondary color]

viewModel.transcription.observe(this) { text →
    if (text.isNotBlank()) {
        binding.transcriptionCard.visibility = VISIBLE
        binding.tvTranscription.text = text
    }
}
[initial: null → card hidden]

viewModel.transcribedText.observe(this) { text →
    if (!text.isNullOrBlank()) {
        binding.transcriptionCard.visibility = VISIBLE
        binding.btnExtractEvents.visibility = VISIBLE
    }
}

viewModel.calendarEventsIcs.observe(this) { ics →
    if (ics.isNullOrBlank()) return@observe
    val uri = IcsGenerator.writeToCache(this, ics)
    IcsGenerator.openInCalendar(this, uri)
}

viewModel.saveSuccess.observe(this) { success →
    if (success) {
        Toast.makeText(this, "Entry saved", Toast.LENGTH_SHORT).show()
        finish()
    }
}

viewModel.deleteSuccess.observe(this) { success →
    if (success) {
        Toast.makeText(this, "Entry deleted", Toast.LENGTH_SHORT).show()
        finish()
    }
}
```

### User Fills Entry and Taps Save

```
User types title in binding.etTitle
User types content in binding.etContent
User taps a mood box → viewModel.setMood(Mood.GOOD)
    │ _selectedMood.value = Mood.GOOD
    │ selectedMood LiveData emits
    ▼
selectedMood observer fires
    │ All 5 mood boxes redrawn:
    │   GOOD box → bgColor + 2dp stroke (selected)
    │   Others  → bgColor only (unselected)

User taps "+ Add tag" → showAddTagDialog()
    │ AlertDialog with EditText shown
    │ User types "work" → taps Add
    │ viewModel.addTag("work")
    │   _tags.value = emptyList() + "work" = ["work"]
    │   tags LiveData emits ["work"]
    ▼
tags observer fires
    │ refreshTagChips()
    │   cgTags.removeAllViews()
    │   Creates "work" chip (with close icon)
    │   Creates "+ Add tag" chip at end

User taps Save
    │ binding.btnSave.onClick listener fires
    ▼
viewModel.saveEntry("My title", "Content text", null, null)
    │
    ├─ resolvedTitle = "My title" (non-blank → use as-is)
    ├─ builds JournalEntry (existingEntry is null → new entry):
    │    JournalEntry(
    │        title = "My title",
    │        content = "Content text",
    │        mood = "GOOD",
    │        tags = "work",
    │        date = DateUtils.todayString(),     ← "2026-04-30"
    │        createdAt = DateUtils.nowString(),  ← "2026-04-30T22:14:00"
    │        voiceNotePath = null,
    │        transcribedText = null
    │    )
    │
    └─ viewModelScope.launch(Dispatchers.IO) {
           repository.insert(entry)
           │ dao.insertEntry(entry)
           │ SQLite: INSERT OR REPLACE INTO journal_entries (...)
           │ Room invalidates getAllEntries() + getRecentEntries() LiveData
           _saveSuccess.postValue(true)
       }
```

### Reactive Cascade After Save

```
Room invalidates journal_entries LiveData watchers
    │
    ├─► getAllEntries() LiveData emits new list (with the saved entry)
    │       │
    │       ├─► HomeViewModel.entriesObserver.onChanged()
    │       │       │ loadMoodMapForCurrentMonth()
    │       │       │   Room query: SELECT date, mood WHERE date BETWEEN ...
    │       │       │   _moodMap.postValue(newMap)  ← now includes today's mood
    │       │       ▼
    │       │   HomeFragment.moodMap observer fires (if fragment is visible)
    │       │       calendarAdapter.update(days, moodMap)
    │       │       Today's tile → GOOD mood color
    │       │
    │       └─► EntriesFragment.searchResults observer fires
    │               entryAdapter.submitList(newList)
    │
    └─► getRecentEntries() LiveData emits
            HomeFragment.recentEntries observer fires
            entryAdapter.submitList(recentEntries)
            New entry appears at top of recent list

NewEntryActivity: _saveSuccess.postValue(true)
    │
    ▼
saveSuccess observer fires on Main thread
    │ Toast.makeText(this, "Entry saved").show()
    │ finish()
    ▼
NewEntryActivity destroyed
    │ NewEntryViewModel.onCleared() called
    │   handler.removeCallbacks(timerRunnable)
    │   recordingJob?.cancel()
    │   audioRecord?.release()
    │   player?.release()
    │   (no orphan file — entry was saved, voiceNotePath now owned by DB)
```

---

## Part 3 — Calendar Day Navigation

### Tapping a Day with an Existing Entry

```
User taps April 15 tile in CalendarAdapter
    │
    ▼
CalendarAdapter.onBindViewHolder() had set:
    holder.itemView.setOnClickListener { onDayClick(LocalDate.of(2026, 4, 15)) }
    │
    ▼
HomeFragment receives via lambda:
    { date → viewModel.openDayEntry(date) }
    │
    ▼
HomeViewModel.openDayEntry(LocalDate.of(2026, 4, 15))
    │
    └─ viewModelScope.launch {
           val entry = repository.getEntryForDate("2026-04-15")
           │ dao.getEntryForDate("2026-04-15")
           │ SELECT * FROM journal_entries WHERE date = '2026-04-15' LIMIT 1
           │ Returns: JournalEntry(id=7, title="Morning run", ...)
           │
           _dayNavEvent.postValue(DayNavEvent.OpenExisting(entryId = 7L))
       }
    ▼
HomeFragment.dayNavEvent observer fires
    │ event = OpenExisting(7L)
    │ startActivity(Intent(context, NewEntryActivity::class.java).apply {
    │     putExtra(EXTRA_ENTRY_ID, 7L)
    │ })
    │ viewModel.onDayNavHandled()   ← _dayNavEvent.value = null
    ▼
NewEntryActivity.onCreate()
    │ entryId = intent.getLongExtra(EXTRA_ENTRY_ID, -1L) = 7L
    │ binding.tvTitle.text = "Edit Entry"
    │ binding.btnDelete.visibility = VISIBLE
    │ viewModel.loadEntry(7L)
    │
    └─ viewModelScope.launch {
           val entry = repository.getEntryById(7L)
           existingEntry = entry
           _entryTitle.postValue(entry.title)       ← "Morning run"
           _entryContent.postValue(entry.content)
           _selectedMood.postValue(entry.parseMood())
           _tags.postValue(entry.getTagList())
           entry.voiceNotePath?.let { _voiceNotePath.postValue(it) }
           entry.transcribedText?.let { _transcribedText.postValue(it) }
       }
    ▼
Activity observers fire (on Main thread via postValue):
    entryTitle observer  → binding.etTitle.setText("Morning run")
    entryContent observer → binding.etContent.setText("Went for a run...")
    selectedMood observer → JOYFUL box gets stroke border
    tags observer        → rebuilds chips
```

### Tapping a Day with No Entry

```
User taps April 20 tile (no entry for this date)
    │
    ▼
HomeViewModel.openDayEntry(LocalDate.of(2026, 4, 20))
    │ getEntryForDate("2026-04-20") → null
    │ _dayNavEvent.postValue(DayNavEvent.CreateNew("2026-04-20"))
    ▼
HomeFragment.dayNavEvent observer:
    │ event = CreateNew("2026-04-20")
    │ startActivity(Intent(...).apply {
    │     putExtra(EXTRA_DATE, "2026-04-20")
    │ })
    ▼
NewEntryActivity.onCreate()
    │ entryId = intent.getLongExtra(EXTRA_ENTRY_ID, -1L) = -1L → new entry mode
    │ targetDate = intent.getStringExtra(EXTRA_DATE) = "2026-04-20"
    ▼
setupSaveButton(targetDate = "2026-04-20")
    │ btnSave.onClick →
    │   viewModel.saveEntry(title, content, transcribed, targetDate = "2026-04-20")
    │   └─ JournalEntry(date = "2026-04-20", ...)   ← specific past date
```

---

## Part 4 — Voice Recording in an Entry

### Starting a Recording

```
User is in NewEntryActivity
User taps btnVoice (mic icon in formatting toolbar)
    │
    ▼
setupFormattingToolbar() listener fires
    │ if (checkSelfPermission(RECORD_AUDIO) == GRANTED) {
    │     showRecordingBottomSheet()
    │ } else {
    │     requestPermissions(arrayOf(RECORD_AUDIO), RC_AUDIO)
    │ }
    ▼
showRecordingBottomSheet()
    │ RecordingBottomSheet().show(supportFragmentManager, "recording")
    ▼
RecordingBottomSheet inflates bottom_sheet_recording.xml
    │ viewModel: NewEntryViewModel by activityViewModels()
    │   ↑ Same ViewModel instance as NewEntryActivity
    │
    └─ Registers observers on viewModel.recordingState, .elapsedMs, .transcriptionState
```

```
User taps "Record" button in BottomSheet
    │
    ▼
viewModel.startRecording()  [@RequiresPermission(RECORD_AUDIO)]
    │
    ├─ val file = File(filesDir, "entry_voice_${System.currentTimeMillis()}.wav")
    │  pendingVoicePath = file.absolutePath
    │  if (pcmBuffer == null) pcmBuffer = ShortArray(4_800_000)  ← ~9.6 MB allocation
    │  sampleCount = 0
    │
    ├─ val minBuf = AudioRecord.getMinBufferSize(16000, MONO, PCM_16BIT)
    │  audioRecord = AudioRecord(MIC, 16000, MONO, PCM_16BIT, max(minBuf, 8192))
    │  audioRecord.startRecording()
    │
    ├─ recordingStartMs = System.currentTimeMillis()
    │  accumulatedMs = 0
    │  _recordingState.postValue(RECORDING)
    │
    ├─ handler.post(timerRunnable)
    │  │ Every 200ms on Main thread:
    │  │   _elapsedMs.value = accumulatedMs + (now - recordingStartMs)
    │
    └─ launchCaptureLoop()
       │ viewModelScope.launch(Dispatchers.IO) {
       │   while (isActive && sampleCount < 4_800_000) {
       │     val n = audioRecord.read(pcmBuffer, sampleCount, 4096)
       │     sampleCount += n
       │   }
       │ }
```

### While Recording

```
Every 200ms:
    handler → timerRunnable → _elapsedMs.value = elapsed
        │
        ▼
    BottomSheet.elapsedMs observer:
        tvTimer.text = "${mins}:${secs}"
        if (remaining ≤ 30s) tvTimerWarning.text = "Ending in Xs…"

Every read cycle (~256ms at 16kHz with 4096-sample chunks):
    audioRecord.read(pcmBuffer, offset, 4096)
    pcmBuffer filled progressively: [s0, s1, ..., sN, 0, 0, 0, ...]
    sampleCount advances

_recordingState = RECORDING → BottomSheet shows:
    btnStop    (VISIBLE)
    btnPause   (VISIBLE, text="Pause")
    btnPlay    (GONE)
    btnTranscribe (GONE)
```

### Pausing and Resuming

```
User taps Pause
    │
    ▼
viewModel.pauseRecording()
    │ recordingJob?.cancel()       ← stops the IO capture coroutine
    │ audioRecord?.stop()          ← hardware capture stops
    │ accumulatedMs += now - recordingStartMs
    │ handler.removeCallbacks(timerRunnable)
    │ _recordingState.postValue(PAUSED)
    ▼
BottomSheet.recordingState observer:
    btnPause.text = "Resume"
    tvRecordStatus.text = "Paused"

User taps Resume
    │
    ▼
viewModel.resumeRecording()
    │ audioRecord?.startRecording()  ← resumes hardware capture
    │ recordingStartMs = now
    │ _recordingState.postValue(RECORDING)
    │ handler.post(timerRunnable)
    │ launchCaptureLoop()             ← new coroutine, continues filling pcmBuffer from sampleCount
```

### Stopping and Writing WAV

```
User taps Stop
    │
    ▼
viewModel.stopRecording(keep = true)
    │
    ├─ handler.removeCallbacks(timerRunnable)
    ├─ recordingJob?.cancel()
    ├─ if (state == RECORDING) accumulatedMs += now - recordingStartMs
    ├─ audioRecord?.stop(); audioRecord?.release(); audioRecord = null
    │
    ├─ captured = sampleCount           ← e.g., 240,000 samples = 15 seconds
    ├─ val buf = pcmBuffer!!.copyOf(captured)   ← snapshot to avoid reuse race
    │
    └─ viewModelScope.launch(Dispatchers.IO) {
           AudioPreprocessor.writeWavFile(buf, captured, path)
           │ Writes 44-byte WAV header to file
           │ Streams samples in 8KB chunks to file
           │ File: "entry_voice_1234567890.wav"
           │ Size: 44 + 240000*2 = ~480 KB (for 15-second recording)
           │
           _voiceNotePath.postValue(path)       ← path now set
           _recordingState.postValue(DONE)
       }
    ▼
BottomSheet.recordingState observer:
    DONE → btnStop GONE, btnPause GONE
         → btnPlay VISIBLE
         → btnTranscribe VISIBLE

NewEntryActivity.recordingState observer:
    DONE → btnVoice.setColorFilter(accentColor)  ← accent (not red)
```

---

## Part 5 — AI Transcription

### Check → Download → Initialize → Transcribe

```
User taps "Transcribe" in BottomSheet
    │
    ▼
viewModel.startTranscription()
    │
    ├─ val path = _voiceNotePath.value ?: return
    │
    └─ if (!GemmaEngine.isModelDownloaded(app)) {
           downloadModelThenTranscribe(path)
       } else {
           runTranscription(path)
       }
```

**If model not downloaded:**

```
downloadModelThenTranscribe(path)
    │
    ├─ _transcriptionState.postValue(DOWNLOADING)
    │
    └─ viewModelScope.launch(Dispatchers.IO) {
           ModelDownloadManager.downloadModel(app).collect { progress →
               _downloadProgress.postValue(progress)
               │
               ▼
           BottomSheet.transcriptionState observer:
               tvStatus.text = "Downloading model ${progress.mbDownloaded} / ${progress.mbTotal} MB"

               if (progress.isDone) {
                   runTranscription(path)
               }
               if (progress.error != null) {
                   _transcriptionState.postValue(ERROR)
               }
           }
       }

ModelDownloadManager.downloadModel():
    Opens HttpURLConnection to HuggingFace URL
    Streams 64KB chunks to temp file
    Emits Progress(bytesDownloaded, totalBytes) for each chunk
    On completion: renames .tmp → .litertlm
    Emits Progress(isDone=true)
```

**Transcription execution:**

```
runTranscription(path)
    │
    ├─ _transcriptionState.postValue(INITIALIZING)
    │
    └─ viewModelScope.launch(Dispatchers.IO) {
           if (!GemmaEngine.isReady()) {
               GemmaEngine.initialize(app)
               │ Reads 2.5 GB model file from disk
               │ Configures GPU backend for inference
               │ CPU backend for audio processing
               │ Engine.initialize() — may take 10-30 seconds
           }
           │
           _transcriptionState.postValue(TRANSCRIBING)
           │
           val audioBytes = AudioPreprocessor.processForGemma(path)
           │ path ends with .wav → File(path).readBytes()
           │ Returns ~480 KB ByteArray
           │
           val sb = StringBuilder()
           GemmaEngine.transcribeAudio(audioBytes).collect { chunk →
               sb.append(chunk)
               _transcription.postValue(sb.toString())   ← streams each token
           }
           │
           _transcribedText.postValue(sb.toString())     ← final committed value
           _transcriptionState.postValue(DONE)
       }
```

**UI updates during transcription streaming:**

```
Every emitted token (e.g., "Hi", " there", ",", " how", " are", " you"):
    _transcription.postValue(accumulated_text)
        │
        ▼
    NewEntryActivity.transcription observer:
        binding.transcriptionCard.visibility = VISIBLE
        binding.tvTranscription.text = accumulated_text
        [Text appears progressively as model generates it]

Final token:
    _transcribedText.postValue(full_text)
    _transcriptionState.postValue(DONE)
        │
        ▼
    BottomSheet: tvStatus.text = "Voice note attached"
    NewEntryActivity: btnExtractEvents.visibility = VISIBLE
```

---

## Part 6 — Calendar Event Extraction

```
User taps "Extract Events" in NewEntryActivity
    │
    ▼
viewModel.extractCalendarEvents()
    │
    └─ viewModelScope.launch(Dispatchers.IO) {
           val transcript = _transcribedText.value ?: return@launch
           val sb = StringBuilder()

           GemmaEngine.extractCalendarEvents(transcript).collect { chunk →
               sb.append(chunk)
           }

           val raw = sb.toString()
           // e.g.: "BEGIN:VEVENT\nDTSTART:20260502T100000\n..."

           if (IcsGenerator.hasEvents(raw)) {
               val sanitized = IcsGenerator.sanitize(raw)
               │ Strip markdown fences
               │ Fix datetime format
               │ Fix spaces after colons
               │
               val ics = IcsGenerator.buildCalendar(sanitized)
               │ Wraps in BEGIN:VCALENDAR ... END:VCALENDAR
               │
               _calendarEventsIcs.postValue(ics)
           }
       }
    ▼
NewEntryActivity.calendarEventsIcs observer:
    │ ics = "BEGIN:VCALENDAR\n..."
    │ val uri = IcsGenerator.writeToCache(this, ics)
    │   File(cacheDir, "events_1234567890.ics").writeText(ics)
    │   FileProvider.getUriForFile(this, "com.example.nightjournal.fileprovider", file)
    │   Returns: content://com.example.nightjournal.fileprovider/cache/events_1234.ics
    │
    └─ IcsGenerator.openInCalendar(this, uri)
       │ Intent(ACTION_VIEW).setDataAndType(uri, "text/calendar")
       │ addFlags(FLAG_GRANT_READ_URI_PERMISSION)
       │ startActivity(intent)
       ▼
    System calendar app opens, displays the extracted events for review
```

---

## Part 7 — Search

### Real-Time Search Flow

```
User is on Entries tab (EntriesFragment)

User types "work" in binding.etSearch
    │
    ▼
etSearch.addTextChangedListener { editable →
    val query = editable?.toString() = "work"
    viewModel.setSearchQuery("work")
    binding.ibClearSearch.visibility = VISIBLE
}
    │
    ▼
HomeViewModel.setSearchQuery("work")
    │ _searchQuery.value = "work"
    ▼
_searchQuery LiveData emits "work"
    │
    ▼
searchResults = _searchQuery.switchMap { query →
    if (query.isBlank()) allEntries   ← unsubscribe from allEntries
    else repository.searchEntries("work")   ← subscribe to search LiveData
}
    │ switchMap cancels previous subscription (allEntries)
    │ subscribes to new LiveData: dao.searchEntries("work")
    │
    ▼
Room executes:
    SELECT * FROM journal_entries
    WHERE title LIKE '%work%'
       OR content LIKE '%work%'
       OR tags LIKE '%work%'
       OR transcribedText LIKE '%work%'
    ORDER BY createdAt DESC
    │
    ▼
searchResults LiveData emits matching entries
    │
    ▼
EntriesFragment.searchResults observer:
    entryAdapter.submitList(filteredEntries)
    │ DiffUtil computes diff between old and new list
    │ RecyclerView animates item changes
    binding.tvEmpty.visibility = if (filteredEntries.isEmpty()) VISIBLE else GONE

User clears search → viewModel.setSearchQuery("")
    │
    ▼
switchMap re-evaluates: query.isBlank() = true
    │ Unsubscribes from searchEntries LiveData
    │ Resubscribes to allEntries LiveData
    ▼
All entries displayed again
```

---

## Part 8 — Standalone Voice Note Recording

### Recording a Standalone Voice Note

```
User taps Voice tab (bottom nav) → VoiceNotesFragment shown

User taps btnRecord (mic icon)
    │
    ▼
VoiceNotesFragment.setupRecordButton().onClick:
    │ when(viewModel.recordingState.value) {
    │   IDLE → checkPermission(RECORD_AUDIO) → viewModel.startRecording()
    │ }
    ▼
VoiceNotesViewModel.startRecording()
    │
    ├─ val file = File(filesDir, "voice_${currentTimeMillis()}.m4a")
    │  currentFilePath = file.absolutePath
    │
    ├─ recorder = MediaRecorder().apply {
    │      setAudioSource(MIC)
    │      setOutputFormat(MPEG_4)
    │      setAudioEncoder(AAC)
    │      setAudioSamplingRate(44_100)
    │      setAudioEncodingBitRate(128_000)
    │      setOutputFile(file.absolutePath)
    │      prepare()
    │      start()
    │  }
    │
    ├─ recordingStartMs = now
    │  _recordingState.postValue(RECORDING)
    │
    └─ startTimerAndAmplitude()
       │ viewModelScope.launch {
       │   while (isActive) {
       │     delay(80)
       │     _elapsedMs.postValue(accumulatedMs + (now - recordingStartMs))
       │     val amp = recorder?.maxAmplitude?.div(32767f) ?: 0f
       │     _amplitude.postValue(amp.coerceIn(0f, 1f))
       │   }
       │ }
```

### Waveform Updates (80ms cycle)

```
Every 80ms:
    VoiceNotesViewModel posts _amplitude = 0.65f (example)
        │
        ▼
    VoiceNotesFragment.amplitude observer:
        binding.waveformView.addAmplitude(0.65f)
        │
        ▼
    WaveformView.addAmplitude(0.65f):
        if (amplitudes.size >= 40) amplitudes.removeFirst()  ← scroll left
        amplitudes.addLast(0.65f)
        invalidate()   ← schedules onDraw() on next frame
        │
        ▼
    WaveformView.onDraw(canvas):
        for i in 0..39:
            amp = amplitudes[i] or 0.15f (baseline for unfilled bars)
            barH = 6 + amp * (viewHeight*0.9 - 6)
            rect = RectF(i*9, centerY-barH/2, i*9+6, centerY+barH/2)
            paint = when:
                amp > 0.7 → brightPaint (wave_bright)
                amp > 0.2 → activePaint (wave_active)
                else      → inactivePaint (wave_inactive)
            canvas.drawRoundRect(rect, 3, 3, paint)
```

### Saving the Recording

```
User taps stop (btnRecord again, since state = RECORDING)
    │
    ▼
onClick → state == RECORDING → showSaveDialog()
    │
    ▼
AlertDialog shown:
    EditText with hint "Voice note"
    "Save" button / "Discard" button

User types "Evening reflection" → taps Save
    │
    ▼
viewModel.stopRecording(save = true, title = "Evening reflection")
    │
    ├─ timerJob?.cancel()
    ├─ recorder?.stop(); recorder?.release(); recorder = null
    ├─ finalMs = accumulatedMs + elapsed
    │
    └─ val note = VoiceNote(
           title = "Evening reflection",
           filePath = currentFilePath!!,    ← "/data/.../voice_123.m4a"
           durationMs = finalMs,
           createdAt = DateUtils.nowString()
       )
       viewModelScope.launch {
           repository.insertVoiceNote(note)
           │ dao.insertVoiceNote(note)
           │ INSERT OR REPLACE INTO voice_notes (...)
           │ Room invalidates getAllVoiceNotes() LiveData
       }
       │
       _recordingState.postValue(IDLE)
    ▼
VoiceNotesFragment.recordingState observer → IDLE:
    btnRecord.setImageResource(ic_mic)
    tvRecordStatus.text = "Tap to record"
    tvTimer.text = "0:00"
    pulseAnimator?.cancel()
    vPulseRing.visibility = GONE
    btnPause.visibility = GONE
    btnRestart.visibility = GONE

Room emits new VoiceNote list:
    VoiceNotesFragment.allVoiceNotes observer:
        adapter.submitList(notes)
        │ DiffUtil detects new item at position 0
        │ RecyclerView inserts with default animation
    [New voice note card appears at top of list]
```

---

## Part 9 — CSV Export/Import

### Export

```
User taps "Export" in ProfileFragment
    │
    ▼
binding.btnExport.setOnClickListener {
    exportLauncher.launch("night_journal_backup.csv")
}
    │
    ▼
ActivityResultContracts.CreateDocument("text/csv")
    │ Fires ACTION_CREATE_DOCUMENT intent
    │ System file picker opens
    │ User picks location and confirms filename
    ▼
exportLauncher callback: uri = content://downloads/.../night_journal_backup.csv
    │
    ▼
writeCsvToUri(uri):
    │ val entries = viewModel.allEntries.value ?: return
    │   (LiveData value is always current — Room keeps it updated)
    │
    │ val csvContent = CsvManager.export(entries)
    │   Iterates all entries, builds tab-separated string
    │   Escapes newlines in content as literal "\n"
    │
    │ requireContext().contentResolver.openOutputStream(uri)?.use { stream →
    │     stream.write(csvContent.toByteArray(UTF_8))
    │ }
    │
    └─ Toast.makeText(context, "42 entries exported", SHORT).show()
```

### Import

```
User taps "Import" in ProfileFragment
    │
    ▼
importLauncher.launch(arrayOf("text/*", "application/octet-stream"))
    │ Fires ACTION_OPEN_DOCUMENT intent
    │ System file picker shows all CSV/text files
    │ User selects file
    ▼
importLauncher callback: uri = content://...
    │
    ▼
readCsvFromUri(uri):
    │ val bytes = contentResolver.openInputStream(uri)?.readBytes()
    │ val csvText = stripBom(bytes)   ← removes UTF-8 BOM if present
    │ viewModel.importCsv(csvText)
    ▼
ProfileViewModel.importCsv(csvText):
    viewModelScope.launch {
        val existingDates = withContext(IO) { repository.getAllDates().toSet() }
        │ SELECT date FROM journal_entries → Set{"2026-04-30", "2026-04-29", ...}
        │
        val newEntries = withContext(Default) { CsvManager.parse(csvText, existingDates) }
        │ Detect separator → "tab"
        │ Parse header: full_date, date, weekday, time, mood, note_title, note
        │ For each row:
        │   parseDate("30-04-2026") → LocalDate(2026-04-30)
        │   "2026-04-30" in existingDates → skip (duplicate)
        │   "2026-03-15" not in existingDates → create JournalEntry, add to results
        │
        withContext(IO) { newEntries.forEach { repository.insert(it) } }
        │ Room triggers LiveData invalidations (allEntries, recentEntries)
        │
        _importResult.postValue(newEntries.size)
    }
    ▼
ProfileFragment.importResult observer:
    when (size) {
        0    → Toast "No new entries found"
        else → Toast "15 entries imported"
    }

Room emits updated allEntries → entryCount observer:
    binding.tvEntryCount.text = "${entries.size} entries"   ← count updates
```

---

## Part 10 — Theme Switching

```
User is on Profile screen
User taps the Green (Forest) swatch
    │
    ▼
setupThemeSwatches() listener for GREEN theme:
    │ if (GREEN != ThemeManager.getTheme(context)) {  ← it's different
    │   ThemeManager.setTheme(context, AppTheme.GREEN)
    │   │ SharedPreferences("nj_prefs").edit()
    │   │   .putString("app_theme", "GREEN")
    │   │   .apply()
    │   │
    │   requireActivity().recreate()
    │ }
    ▼
Activity.recreate() lifecycle:
    onPause() → onStop() → onDestroy()  [Activity destroyed]
    │  ViewModelStore preserved (not cleared on recreate)
    │  HomeViewModel, ProfileViewModel — all SURVIVE
    │
    onCreate() called (fresh)
    │
    ▼
MainActivity.getTheme() / NewEntryActivity.getTheme():
    │ super.getTheme() → manifest base theme (dark, purple)
    │ ThemeManager.getTheme(this) → GREEN (from SharedPreferences)
    │ applyStyle(R.style.Theme_NightJournal_Green, true)
    │   colorPrimary → accent_green (#34D399)
    │   bgSurface → surface_green (#1A3028)
    ▼
setContentView() with new theme applied
    │ All layouts inflated: ?attr/colorPrimary → green, ?attr/bgSurface → dark green
    ▼
Fragments reattach, observe existing ViewModels
    │ No DB re-queries needed (ViewModels survived)
    │ Adapters re-bind views with new theme colors
    ▼
User sees green-accented UI immediately
```

---

## Part 11 — View Binding Reference

### How View Binding Works End-to-End

**1. Enable in build.gradle.kts:**
```kotlin
buildFeatures { viewBinding = true }
```

**2. For each XML layout, Gradle generates a binding class:**
- `fragment_home.xml` → `FragmentHomeBinding`
- `activity_main.xml` → `ActivityMainBinding`
- `item_journal_entry.xml` → `ItemJournalEntryBinding`
- `bottom_sheet_recording.xml` → `BottomSheetRecordingBinding`

**3. The generated class has:**
- A field for every View with an `android:id` attribute
- A `root` property (the root View of the layout)
- Static `inflate()` factory methods

**4. Field naming:** XML ID `tv_month_title` → Kotlin field `tvMonthTitle` (camelCase conversion)

**5. Usage patterns:**

```kotlin
// In Activity (no nullable needed — Activity outlives its views)
private lateinit var binding: ActivityMainBinding
override fun onCreate(...) {
    binding = ActivityMainBinding.inflate(layoutInflater)
    setContentView(binding.root)
    binding.fabNewEntry.setOnClickListener { ... }
    binding.bottomNav.setupWithNavController(...)
}

// In Fragment (MUST be nullable — view can be destroyed while fragment lives)
private var _binding: FragmentHomeBinding? = null
private val binding get() = _binding!!   // non-null accessor — only valid between onCreateView and onDestroyView

override fun onCreateView(...): View {
    _binding = FragmentHomeBinding.inflate(inflater, container, false)
    return binding.root
}
override fun onDestroyView() {
    super.onDestroyView()
    _binding = null   // remove reference so GC can reclaim views
}

// In RecyclerView adapter ViewHolder
inner class ViewHolder(val binding: ItemJournalEntryBinding) :
    RecyclerView.ViewHolder(binding.root)

override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
    val binding = ItemJournalEntryBinding.inflate(
        LayoutInflater.from(parent.context), parent, false
    )
    return ViewHolder(binding)
}
override fun onBindViewHolder(holder: ViewHolder, position: Int) {
    holder.binding.tvTitle.text = item.title
    holder.binding.tvMeta.text = DateUtils.formatEntryMeta(...)
}
```

---

## Part 12 — LiveData & Observer Lifecycle

### Why `viewLifecycleOwner` in Fragments

```
Fragment lifecycle:        CREATED → STARTED → RESUMED → STARTED → STOPPED → DESTROYED
Fragment view lifecycle:              CREATED → STARTED → RESUMED → STARTED → STOPPED → DESTROYED
                                      ↑onCreateView                               ↑onDestroyView

A fragment can go STOPPED → STARTED (back stack) while its VIEW is DESTROYED → CREATED.
If you observe LiveData with 'this' (the fragment):
  - Observer stays active even when view is null
  - Observer fires → tries to access binding.tvTitle → NullPointerException

With 'viewLifecycleOwner':
  - Observer automatically removed when view is destroyed
  - Re-registered when view is recreated
  - Safe: observer only runs when view exists
```

### The One-Shot Event Pattern

LiveData is persistent — it re-emits the last value to new observers (e.g., after rotation). For navigation events, this would cause duplicate navigations. The fix:

```kotlin
// In ViewModel:
private val _dayNavEvent = MutableLiveData<DayNavEvent?>()
val dayNavEvent: LiveData<DayNavEvent?> = _dayNavEvent

fun onDayNavHandled() { _dayNavEvent.value = null }

// In Fragment:
viewModel.dayNavEvent.observe(viewLifecycleOwner) { event ->
    event ?: return@observe    // null means already handled
    when (event) {
        is OpenExisting -> {
            startActivity(...)
            viewModel.onDayNavHandled()   // set to null → won't re-fire on rotation
        }
        is CreateNew -> {
            startActivity(...)
            viewModel.onDayNavHandled()
        }
    }
}
```

### `postValue` vs `.value =`

| Method | Thread Safety | Use When |
|--------|--------------|----------|
| `_liveData.value = x` | Main thread only | Setting from main thread coroutine or UI callback |
| `_liveData.postValue(x)` | Any thread | Setting from `Dispatchers.IO` or background coroutine |

```kotlin
// Correct: postValue from background coroutine
viewModelScope.launch(Dispatchers.IO) {
    val result = dao.insertEntry(entry)
    _saveSuccess.postValue(true)    // ✓ safe from IO dispatcher
}

// Wrong: .value = from background
viewModelScope.launch(Dispatchers.IO) {
    val result = dao.insertEntry(entry)
    _saveSuccess.value = true    // ✗ CalledFromWrongThreadException
}

// Correct: .value = on main
viewModelScope.launch {    // default: Dispatchers.Main
    _currentMonth.value = _currentMonth.value?.minusMonths(1)   // ✓
}
```

---

## Summary: Key Data Paths

| User Action | Entry Point | ViewModel Method | LiveData | Observer Effect |
|-------------|-------------|-----------------|----------|-----------------|
| Tap FAB | `MainActivity.onClick` | — | — | Opens `NewEntryActivity` |
| Tap calendar day | `CalendarAdapter.onClick` | `openDayEntry(date)` | `dayNavEvent` | Opens `NewEntryActivity` |
| Select mood | `mood box onClick` | `setMood(mood)` | `selectedMood` | Mood boxes redrawn |
| Type search | `etSearch.textChanged` | `setSearchQuery(q)` | `searchResults` | Entry list filtered |
| Tap Save | `btnSave.onClick` | `saveEntry(...)` | `saveSuccess` | Toast + `finish()` |
| Navigate month | `ibPrevMonth.onClick` | `goToPrevMonth()` | `moodMap` | Calendar grid redrawn |
| Record voice | `btnVoice.onClick` | `startRecording()` | `recordingState` | BottomSheet state |
| Transcribe | `btnTranscribe.onClick` | `startTranscription()` | `transcription` | Live text streaming |
| Change theme | `swatch.onClick` | `ThemeManager.setTheme()` | — | `recreate()` |
| Export CSV | `btnExport.onClick` | — (direct) | `allEntries.value` | File written |
| Import CSV | `btnImport.onClick` | `importCsv(text)` | `importResult` | Toast count |
