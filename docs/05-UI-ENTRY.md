# 5. UI Layer — Entry Creation & Editing

## NewEntryActivity

**File:** `ui/entry/NewEntryActivity.kt`  
**Layout:** `activity_new_entry.xml`  
**ViewModel:** `NewEntryViewModel`

A standalone Activity (not a Fragment) for creating and editing journal entries.

### Why an Activity instead of a Fragment?

1. Clean back stack — system back button works naturally
2. Activity Result API — file pickers and permission requests are simpler at Activity level
3. Independent lifecycle — the `NewEntryViewModel` (which holds `AudioRecord`) is fully isolated

### Intent Extras API

```kotlin
companion object {
    const val EXTRA_DATE     = "extra_date"      // String, ISO format "2026-04-30"
    const val EXTRA_ENTRY_ID = "extra_entry_id"  // Long, -1 for new entry
}
```

**Launch modes:**

| Source | Extras | Mode |
|--------|--------|------|
| FAB | none | Create new entry for today |
| Calendar day tap | `EXTRA_DATE = "2026-04-15"` | Create new entry for specific date |
| Entry card tap | `EXTRA_ENTRY_ID = 42L` | Edit existing entry |

### Layout Structure

```
activity_new_entry.xml
├── Toolbar row (cancel button, title "New Entry" / "Edit Entry", save button)
├── moodContainer (horizontal LinearLayout — programmatically filled)
├── etTitle (EditText — entry title)
├── etContent (EditText — multi-line, entry body)
├── Formatting toolbar (Bold, Italic, Heading, Voice buttons)
├── rvTags / chipGroup (ChipGroup — tag chips + "Add tag" chip)
├── transcriptionCard (CardView — hidden until transcription exists)
│   ├── tvTranscription (TextView — streaming transcription text)
│   └── btnExtractEvents (Button — extract calendar events)
└── btnDelete (Button — visible only in edit mode)
```

### Lifecycle and Setup

```kotlin
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    binding = ActivityNewEntryBinding.inflate(layoutInflater)
    setContentView(binding.root)

    val entryId = intent.getLongExtra(EXTRA_ENTRY_ID, -1L)
    val targetDate = intent.getStringExtra(EXTRA_DATE)

    if (entryId != -1L) {
        // Edit mode
        binding.tvTitle.text = "Edit Entry"
        binding.btnDelete.visibility = View.VISIBLE
        viewModel.loadEntry(entryId)
    }

    setupMoodChips()
    setupTagChips()
    setupFormattingToolbar()
    observeViewModel()
    setupSaveButton(targetDate)
    setupDeleteButton()
}
```

### Mood Selection (Programmatic)

The 5 mood boxes are created in code rather than XML because they need dynamic colors:

```kotlin
private fun setupMoodChips() {
    val density = resources.displayMetrics.density
    val cornerPx = 12f * density

    Mood.values().forEach { mood ->
        val style = MoodUtils.getStyle(this, mood)
        val box = TextView(this).apply {
            text = mood.label               // "rad", "good", "meh", "bad", "awful"
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(style.dotColor)
            background = moodBoxBackground(style, cornerPx, selected = false)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT).apply {
                weight = 1f
                marginStart = if (mood != Mood.values().first()) (6 * density).toInt() else 0
            }
            setOnClickListener { viewModel.setMood(mood) }
        }
        binding.moodContainer.addView(box)
        moodViews[mood] = box              // store reference for later highlight updates
    }
}
```

Selection highlight uses a stroke border:
```kotlin
private fun moodBoxBackground(style: MoodStyle, cornerPx: Float, selected: Boolean) =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerPx
        setColor(style.bgColor)
        if (selected) {
            setStroke((2 * density).toInt(), style.dotColor)  // 2dp stroke when selected
        }
    }
```

When `selectedMood` LiveData changes, all boxes are redrawn:
```kotlin
viewModel.selectedMood.observe(this) { selectedMood ->
    moodViews.forEach { (mood, view) ->
        val style = MoodUtils.getStyle(this, mood)
        view.background = moodBoxBackground(style, cornerPx, selected = mood == selectedMood)
    }
}
```

### Tag Management

Tags are stored as a simple `List<String>` in the ViewModel. The ChipGroup is rebuilt from scratch whenever the list changes:

```kotlin
private fun refreshTagChips() {
    binding.cgTags.removeAllViews()

    // Render existing tags as removable chips
    viewModel.tags.value?.forEach { tag ->
        binding.cgTags.addView(Chip(this).apply {
            text = tag
            isCloseIconVisible = true
            setOnCloseIconClickListener { viewModel.removeTag(tag) }
        })
    }

    // Always add the "Add tag" chip at the end
    binding.cgTags.addView(Chip(this).apply {
        text = "+ Add tag"
        setOnClickListener { showAddTagDialog() }
    })
}

private fun showAddTagDialog() {
    val editText = EditText(this)
    AlertDialog.Builder(this)
        .setTitle("Add tag")
        .setView(editText)
        .setPositiveButton("Add") { _, _ ->
            val tag = editText.text.toString().trim()
            if (tag.isNotBlank()) viewModel.addTag(tag)
        }
        .setNegativeButton("Cancel", null)
        .show()
}
```

The ViewModel manages the tag list:
```kotlin
fun addTag(tag: String) {
    _tags.value = (_tags.value ?: emptyList()) + tag
}

fun removeTag(tag: String) {
    _tags.value = (_tags.value ?: emptyList()) - tag
}
```

### Formatting Toolbar

The rich text toolbar wraps selected text or modifies the current line:

```kotlin
// Wrap selected text in bold markers
binding.btnBold.setOnClickListener {
    wrapSelection(binding.etContent, "**", "**")
}

// Wrap selected text in italic markers
binding.btnItalic.setOnClickListener {
    wrapSelection(binding.etContent, "_", "_")
}

// Prepend "# " to the current line
binding.btnHeading.setOnClickListener {
    prependLine(binding.etContent, "# ")
}

// Trigger voice recording
binding.btnVoice.setOnClickListener {
    if (hasRecordPermission()) showRecordingBottomSheet()
    else requestRecordPermission()
}
```

```kotlin
private fun wrapSelection(editText: EditText, prefix: String, suffix: String) {
    val start = editText.selectionStart.coerceAtLeast(0)
    val end = editText.selectionEnd.coerceAtLeast(start)
    val text = editText.text
    if (start == end) {
        // No selection — insert markers at cursor
        text.insert(start, "$prefix$suffix")
        editText.setSelection(start + prefix.length)
    } else {
        // Has selection — wrap it
        text.replace(start, end, "$prefix${text.subSequence(start, end)}$suffix")
    }
}

private fun prependLine(editText: EditText, prefix: String) {
    val cursorPos = editText.selectionStart
    val text = editText.text.toString()
    val lineStart = text.lastIndexOf('\n', cursorPos - 1) + 1
    editText.text.insert(lineStart, prefix)
}
```

### Voice Recording Button State

The mic button icon and tint change based on recording state:
```kotlin
viewModel.recordingState.observe(this) { state ->
    binding.btnVoice.apply {
        when (state) {
            RecordingState.RECORDING -> setColorFilter(Color.RED)
            RecordingState.PAUSED    -> setColorFilter(accentColor)
            RecordingState.DONE      -> setColorFilter(accentColor)
            RecordingState.IDLE      -> setColorFilter(secondaryColor)
        }
    }
}
```

### Edit Mode Details

When launched with `EXTRA_ENTRY_ID`:
```kotlin
viewModel.loadEntry(entryId)    // suspend: fetches JournalEntry by ID from DB
```

```kotlin
// In ViewModel:
fun loadEntry(id: Long) {
    viewModelScope.launch {
        val entry = repository.getEntryById(id)
        existingEntry = entry
        entry?.let {
            _entryTitle.postValue(it.title)
            _entryContent.postValue(it.content)
            _selectedMood.postValue(it.parseMood())
            _tags.postValue(it.getTagList())
            _voiceNotePath.postValue(it.voiceNotePath)
            it.transcribedText?.let { text -> _transcribedText.postValue(text) }
        }
    }
}
```

The Activity observes these LiveData values to populate fields. Each observer is designed to only set the field once (if not already set by user):
```kotlin
viewModel.entryTitle.observe(this) { title ->
    if (binding.etTitle.text.isNullOrBlank()) {
        binding.etTitle.setText(title)
    }
}
viewModel.entryContent.observe(this) { content ->
    if (binding.etContent.text.isNullOrBlank()) {
        binding.etContent.setText(content.htmlToText())
    }
}
```

### Save Flow

```kotlin
binding.btnSave.setOnClickListener {
    val title = binding.etTitle.text.toString().trim()
    val content = binding.etContent.text.toString().trim()
    val transcribed = binding.tvTranscription.text?.toString()
    viewModel.saveEntry(title, content, transcribed, targetDate)
}
```

The ViewModel handles the save:
```kotlin
fun saveEntry(title: String, content: String, transcribedText: String?, targetDate: String?) {
    viewModelScope.launch {
        val resolvedTitle = title.ifBlank { content.lines().firstOrNull()?.take(40) ?: "" }
        val resolvedTranscription = transcribedText?.ifBlank { null }
            ?: _transcribedText.value

        val entry = existingEntry?.copy(
            title = resolvedTitle,
            content = content,
            mood = (_selectedMood.value ?: Mood.OKAY).name,
            tags = _tags.value?.joinToString(",") ?: "",
            voiceNotePath = _voiceNotePath.value ?: existingEntry?.voiceNotePath,
            transcribedText = resolvedTranscription ?: existingEntry?.transcribedText
        ) ?: JournalEntry(
            title = resolvedTitle,
            content = content,
            mood = (_selectedMood.value ?: Mood.OKAY).name,
            tags = _tags.value?.joinToString(",") ?: "",
            date = targetDate ?: DateUtils.todayString(),
            createdAt = DateUtils.nowString(),
            voiceNotePath = _voiceNotePath.value,
            transcribedText = resolvedTranscription
        )
        repository.insert(entry)    // REPLACE strategy handles both insert and update
        _saveSuccess.postValue(true)
    }
}
```

Key details:
- `existingEntry?.copy(...)` — preserves `id`, `date`, `createdAt` from original; updates everything else
- Voice path preservation: `_voiceNotePath.value ?: existingEntry?.voiceNotePath` — uses new recording if recorded, else keeps old
- Transcription preservation: same pattern
- Default mood: `OKAY` if none selected

### Observer Table

| LiveData | What it does in Activity |
|----------|--------------------------|
| `selectedMood` | Redraws mood box highlights |
| `tags` | Rebuilds tag chip group |
| `entryTitle` | Pre-fills title field (once, if blank) |
| `entryContent` | Pre-fills content field (once, if blank) |
| `recordingState` | Updates mic button tint/icon |
| `elapsedMs` | Updates timer display in BottomSheet |
| `transcription` | Streams live text to transcription card |
| `transcribedText` | Shows/hides transcription card |
| `calendarEventsIcs` | Writes ICS and opens calendar app |
| `saveSuccess` | Shows "Entry saved" toast, calls `finish()` |
| `deleteSuccess` | Shows "Entry deleted" toast, calls `finish()` |

---

## NewEntryViewModel

**File:** `ui/entry/NewEntryViewModel.kt`

The most complex class in the app — manages entry fields, audio recording hardware, AI transcription, and persistence.

### Recording State Machine

```
                    startRecording()
         ┌─────────────────────────────────┐
         ▼                                 │
       IDLE ─────────────────────────► RECORDING
         ▲         startRecording()        │  ▲
         │                        pauseRecording()│  │resumeRecording()
         │                                 ▼  │
         │                              PAUSED
         │
         │  stopRecording(keep=true)
         │◄────────────────────────── RECORDING / PAUSED
         │                                 │
         │            stopRecording(keep=true) ▼
         └──── IDLE ◄─── discard ─────── DONE
                                           │
                         stopRecording(keep=false)
                                           ▼
                                          IDLE
```

| State | Description | Available Actions |
|-------|-------------|-------------------|
| `IDLE` | No recording. Buffer is clean. | `startRecording()` |
| `RECORDING` | `AudioRecord` is capturing. Loop running. Timer counting. | `pauseRecording()`, `stopRecording()` |
| `PAUSED` | `AudioRecord` stopped. Buffer preserved. Elapsed time accumulated. | `resumeRecording()`, `stopRecording()` |
| `DONE` | WAV file written. Ready for transcription or playback. | `togglePlayback()`, `discardRecording()`, transcribe |

### AudioRecord Configuration

```kotlin
private val recSampleRate = 16_000          // 16 kHz — required by Gemma 4 input spec
private val recMaxSec     = 300             // 5 minutes maximum
private val recMaxSamples = 16_000 * 300    // = 4,800,000 shorts = 9.6 MB uncompressed
private val recReadChunk  = 4096            // samples per read call (~256ms of audio)
```

```kotlin
val minBuf = AudioRecord.getMinBufferSize(
    recSampleRate,
    AudioFormat.CHANNEL_IN_MONO,
    AudioFormat.ENCODING_PCM_16BIT
)
audioRecord = AudioRecord(
    MediaRecorder.AudioSource.MIC,
    recSampleRate,
    AudioFormat.CHANNEL_IN_MONO,
    AudioFormat.ENCODING_PCM_16BIT,
    maxOf(minBuf, recReadChunk * 2)     // buffer is at least 2x read chunk to avoid underruns
)
```

**Why 16 kHz?** The Gemma 4 E2B model's audio input requires 16 kHz, mono, 16-bit PCM. Recording at this rate avoids any resampling step in `AudioPreprocessor` and gives the model exactly what it expects.

**Why `ShortArray` buffer?** 16-bit PCM uses `Short` (2 bytes per sample). The buffer is pre-allocated once at first recording to avoid repeated large allocations. It's reused across pause/resume cycles.

### Capture Loop

```kotlin
private fun launchCaptureLoop() {
    val buf = pcmBuffer ?: return
    recordingJob = viewModelScope.launch(Dispatchers.IO) {
        val ar = audioRecord ?: return@launch
        while (isActive && sampleCount < recMaxSamples) {
            val toRead = minOf(recReadChunk, recMaxSamples - sampleCount)
            val n = ar.read(buf, sampleCount, toRead)    // fills buf[sampleCount..sampleCount+n]
            when {
                n > 0 -> {
                    sampleCount += n
                    if (sampleCount >= recMaxSamples) {
                        // Buffer full — auto-stop after 5 minutes
                        withContext(Dispatchers.Main) { stopRecording(keep = true) }
                        break
                    }
                }
                n == AudioRecord.ERROR_INVALID_OPERATION ||
                n == AudioRecord.ERROR_BAD_VALUE -> break   // hardware error, stop
            }
        }
    }
}
```

**Key design choices:**
- `Dispatchers.IO` — `AudioRecord.read()` is a blocking call; must not run on the main thread
- `isActive` check — the coroutine is cancelled when `pause()` or `stop()` is called; `isActive` becomes false and the loop exits
- Direct write into `buf[sampleCount]` — avoids intermediate arrays; samples accumulate sequentially in the pre-allocated buffer

### Timer Implementation

```kotlin
private val handler = Handler(Looper.getMainLooper())
private val timerRunnable = object : Runnable {
    override fun run() {
        if (_recordingState.value == RecordingState.RECORDING) {
            _elapsedMs.value = accumulatedMs + (System.currentTimeMillis() - recordingStartMs)
            handler.postDelayed(this, 200)    // reschedule every 200ms
        }
    }
}
```

`accumulatedMs` stores elapsed time across pause/resume cycles:
- On `pauseRecording()`: `accumulatedMs += now - recordingStartMs`
- On `resumeRecording()`: `recordingStartMs = now` (reset start; accumulated preserved)
- Timer display: `accumulatedMs + (now - recordingStartMs)`

### Stop and Write WAV

```kotlin
fun stopRecording(keep: Boolean = true) {
    handler.removeCallbacks(timerRunnable)
    recordingJob?.cancel(); recordingJob = null

    if (_recordingState.value == RecordingState.RECORDING) {
        accumulatedMs += System.currentTimeMillis() - recordingStartMs
    }
    audioRecord?.stop(); audioRecord?.release(); audioRecord = null

    val captured = sampleCount
    if (keep && pendingVoicePath != null && accumulatedMs > 500 && captured > 0) {
        val path = pendingVoicePath!!
        val buf = pcmBuffer!!.copyOf(captured)   // snapshot: copy exactly `captured` samples
        viewModelScope.launch(Dispatchers.IO) {
            AudioPreprocessor.writeWavFile(buf, captured, path)
            _voiceNotePath.postValue(path)
            _recordingState.postValue(RecordingState.DONE)
        }
    } else {
        // Discard: delete temp file
        pendingVoicePath?.let { File(it).delete() }
        pendingVoicePath = null
        sampleCount = 0
        _recordingState.postValue(RecordingState.IDLE)
    }
    accumulatedMs = 0L
    _elapsedMs.postValue(0L)
}
```

**The `copyOf(captured)` call** — creates a new array containing exactly the captured samples. This is necessary because the write to disk happens asynchronously; if a new recording started before the write completed, it would overwrite the buffer.

**`accumulatedMs > 500` guard** — prevents saving recordings shorter than 500ms (e.g., accidental taps).

### AI Transcription State Machine

```
IDLE ──► DOWNLOADING ──► INITIALIZING ──► TRANSCRIBING ──► DONE
  ▲                                              │
  │                                             IDLE (on error reset)
  └──────────────────── ERROR ◄─────────────────┘
```

```kotlin
enum class TranscriptionState { IDLE, DOWNLOADING, INITIALIZING, TRANSCRIBING, DONE, ERROR }
```

### Transcription Flow

```kotlin
fun startTranscription() {
    val path = _voiceNotePath.value ?: return
    if (!GemmaEngine.isModelDownloaded(getApplication())) {
        downloadModelThenTranscribe(path)
    } else {
        runTranscription(path)
    }
}

private fun downloadModelThenTranscribe(path: String) {
    _transcriptionState.postValue(TranscriptionState.DOWNLOADING)
    viewModelScope.launch(Dispatchers.IO) {
        ModelDownloadManager.downloadModel(getApplication()).collect { progress ->
            _downloadProgress.postValue(progress)
            if (progress.isDone) runTranscription(path)
            if (progress.error != null) _transcriptionState.postValue(TranscriptionState.ERROR)
        }
    }
}

private fun runTranscription(path: String) {
    _transcriptionState.postValue(TranscriptionState.INITIALIZING)
    viewModelScope.launch(Dispatchers.IO) {
        if (!GemmaEngine.isReady()) {
            GemmaEngine.initialize(getApplication())
        }
        _transcriptionState.postValue(TranscriptionState.TRANSCRIBING)
        val audioBytes = AudioPreprocessor.processForGemma(path)
        val sb = StringBuilder()
        GemmaEngine.transcribeAudio(audioBytes).collect { chunk ->
            sb.append(chunk)
            _transcription.postValue(sb.toString())    // streams text as it generates
        }
        _transcribedText.postValue(sb.toString())      // final committed value
        _transcriptionState.postValue(TranscriptionState.DONE)
    }
}
```

### Calendar Event Extraction Flow

```kotlin
fun extractCalendarEvents() {
    val transcript = _transcribedText.value ?: return
    viewModelScope.launch(Dispatchers.IO) {
        val sb = StringBuilder()
        GemmaEngine.extractCalendarEvents(transcript).collect { chunk ->
            sb.append(chunk)
        }
        val raw = sb.toString()
        if (IcsGenerator.hasEvents(raw)) {
            val sanitized = IcsGenerator.sanitize(raw)
            val ics = IcsGenerator.buildCalendar(sanitized)
            _calendarEventsIcs.postValue(ics)
        }
    }
}
```

Back in the Activity, the ICS is written and shared:
```kotlin
viewModel.calendarEventsIcs.observe(this) { ics ->
    if (ics.isNullOrBlank()) return@observe
    val uri = IcsGenerator.writeToCache(this, ics)
    IcsGenerator.openInCalendar(this, uri)
}
```

### Cleanup (`onCleared`)

Called when the ViewModel is destroyed (Activity finishes, or process dies):

```kotlin
override fun onCleared() {
    super.onCleared()
    handler.removeCallbacks(timerRunnable)
    recordingJob?.cancel()
    audioRecord?.stop()
    audioRecord?.release()
    audioRecord = null
    player?.release()
    player = null

    // Delete orphan file if entry was never saved
    val path = _voiceNotePath.value ?: pendingVoicePath
    if (path != null && !entrySaved) {
        File(path).delete()
    }
}
```

This prevents:
- Memory leaks from unreleased `AudioRecord`/`MediaPlayer` hardware resources
- Orphan audio files sitting in internal storage from cancelled recordings

---

## RecordingBottomSheet

**File:** `ui/entry/RecordingBottomSheet.kt`  
**Layout:** `bottom_sheet_recording.xml`

A `BottomSheetDialogFragment` that slides up from the bottom over the entry screen. It shares the same `NewEntryViewModel` as its parent Activity.

### ViewModel Access

```kotlin
class RecordingBottomSheet : BottomSheetDialogFragment() {
    // requireParentFragment() doesn't work since parent is an Activity.
    // Use requireActivity() to get the Activity-scoped ViewModel.
    private val viewModel: NewEntryViewModel by activityViewModels()
}
```

`activityViewModels()` retrieves the ViewModel scoped to the Activity — the same instance the Activity uses. This is how the BottomSheet and Activity share state without any callbacks or interfaces.

### UI Controls

| Control | Visible When | Action |
|---------|-------------|--------|
| Stop button | RECORDING or PAUSED | `viewModel.stopRecording(keep=true)` |
| Pause/Resume | RECORDING → shows "Pause" | `viewModel.pauseRecording()` |
| Pause/Resume | PAUSED → shows "Resume" | `viewModel.resumeRecording()` |
| Play button | DONE | `viewModel.togglePlayback()` |
| Discard button | RECORDING, PAUSED, or DONE | Confirmation dialog → `viewModel.discardRecording()` |
| Transcribe button | DONE | `viewModel.startTranscription()` |
| Extract Events button | After transcription DONE | `viewModel.extractCalendarEvents()` |

### State-Driven UI

```kotlin
viewModel.recordingState.observe(viewLifecycleOwner) { state ->
    when (state) {
        RecordingState.RECORDING -> {
            binding.btnStop.visibility = View.VISIBLE
            binding.btnPauseResume.visibility = View.VISIBLE
            binding.btnPauseResume.text = "Pause"
            binding.btnPlay.visibility = View.GONE
            binding.btnTranscribe.visibility = View.GONE
        }
        RecordingState.PAUSED -> {
            binding.btnStop.visibility = View.VISIBLE
            binding.btnPauseResume.text = "Resume"
        }
        RecordingState.DONE -> {
            binding.btnStop.visibility = View.GONE
            binding.btnPauseResume.visibility = View.GONE
            binding.btnPlay.visibility = View.VISIBLE
            binding.btnTranscribe.visibility = View.VISIBLE
        }
        RecordingState.IDLE -> dismiss()    // close sheet when recording is discarded
    }
}
```

### Transcription Status Display

```kotlin
viewModel.transcriptionState.observe(viewLifecycleOwner) { state ->
    binding.tvRecordingStatus.text = when (state) {
        TranscriptionState.IDLE         -> "Voice note attached"
        TranscriptionState.DOWNLOADING  -> {
            val p = viewModel.downloadProgress.value
            "Downloading model ${p?.mbDownloaded} / ${p?.mbTotal} MB"
        }
        TranscriptionState.INITIALIZING -> "Initializing model…"
        TranscriptionState.TRANSCRIBING -> "Transcribing…"
        TranscriptionState.DONE         -> "Voice note attached"
        TranscriptionState.ERROR        -> "Transcription error"
    }
}
```

### Timer Display and Warning

```kotlin
viewModel.elapsedMs.observe(viewLifecycleOwner) { ms ->
    val totalSec = ms / 1000
    val mins = totalSec / 60
    val secs = totalSec % 60
    binding.tvTimer.text = String.format("%d:%02d", mins, secs)

    val remainingSec = 300 - totalSec   // 5-minute cap
    if (remainingSec <= 30) {
        binding.tvTimerWarning.visibility = View.VISIBLE
        binding.tvTimerWarning.text = "Ending in ${remainingSec}s…"
    } else {
        binding.tvTimerWarning.visibility = View.GONE
    }
}
```
