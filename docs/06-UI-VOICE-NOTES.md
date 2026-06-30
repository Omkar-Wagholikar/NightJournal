# 6. UI Layer — Voice Notes

## Screen Overview

The Voice Notes tab is the standalone audio recording feature — separate from attaching voice to journal entries. It uses `MediaRecorder` (compressed AAC/M4A format) rather than `AudioRecord` (raw PCM) because:

1. Standalone notes don't need AI transcription, so raw 16 kHz PCM isn't required
2. M4A files are significantly smaller (~1 MB/min vs ~2 MB/min for WAV)
3. `MediaRecorder` is simpler to use when you don't need sample-level access

---

## VoiceNotesFragment

**File:** `ui/voice/VoiceNotesFragment.kt`  
**Layout:** `fragment_voice_notes.xml`

### Layout Structure

```
fragment_voice_notes.xml
├── Recording card (CardView)
│   ├── vPulseRing (View — animated ring visible during recording)
│   ├── btnRecord (ImageButton — mic or stop icon)
│   ├── tvRecordStatus ("Tap to record" / "Recording" / "Paused")
│   ├── tvTimer (TextView — "0:00")
│   ├── waveformView (WaveformView — live bar visualization)
│   └── Controls row
│       ├── btnPause (ImageButton — pause/resume)
│       └── btnRestart (ImageButton — discard and start over)
└── rvVoiceNotes (RecyclerView — saved notes list)
```

### Fragment Lifecycle and Binding

```kotlin
class VoiceNotesFragment : Fragment() {
    private var _binding: FragmentVoiceNotesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: VoiceNotesViewModel by viewModels()
    private lateinit var adapter: VoiceNoteAdapter
    private var pulseAnimator: ObjectAnimator? = null

    override fun onCreateView(...): View {
        _binding = FragmentVoiceNotesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupList()
        setupRecordButton()
        setupPulseAnimation()
        observeViewModel()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        pulseAnimator?.cancel()
        _binding = null
    }
}
```

### Recording Button Behavior

The record button's behavior depends on the current state:

```kotlin
private fun setupRecordButton() {
    binding.btnRecord.setOnClickListener {
        when (viewModel.recordingState.value) {
            RecordingState.IDLE -> {
                if (hasPermission(RECORD_AUDIO)) {
                    viewModel.startRecording()
                } else {
                    requestPermissions(arrayOf(RECORD_AUDIO), RC_AUDIO)
                }
            }
            RecordingState.RECORDING,
            RecordingState.PAUSED -> {
                showSaveDialog()    // show dialog with title input
            }
        }
    }

    binding.btnPause.setOnClickListener {
        when (viewModel.recordingState.value) {
            RecordingState.RECORDING -> viewModel.pauseRecording()
            RecordingState.PAUSED    -> viewModel.resumeRecording()
            else -> {}
        }
    }

    binding.btnRestart.setOnClickListener {
        viewModel.restartRecording()
    }
}
```

### Save Dialog

```kotlin
private fun showSaveDialog() {
    val etTitle = EditText(requireContext()).apply {
        hint = "Voice note"
    }
    AlertDialog.Builder(requireContext())
        .setTitle("Save recording?")
        .setView(etTitle)
        .setPositiveButton("Save") { _, _ ->
            val title = etTitle.text.toString().trim()
            viewModel.stopRecording(save = true, title = title.ifBlank { "Voice note" })
        }
        .setNegativeButton("Discard") { _, _ ->
            viewModel.stopRecording(save = false)
        }
        .setOnCancelListener {
            // Dialog dismissed — don't stop, let recording continue
        }
        .show()
}
```

### Pulse Ring Animation

During recording, a circular ring view pulses to give visual feedback:

```kotlin
private fun setupPulseAnimation() {
    pulseAnimator = ObjectAnimator.ofFloat(binding.vPulseRing, "alpha", 0.6f, 0f).apply {
        duration = 1000
        repeatCount = ObjectAnimator.INFINITE
        repeatMode = ObjectAnimator.RESTART
        interpolator = LinearInterpolator()   // constant fade speed, no ease
    }
}
```

The animator is started/stopped based on recording state:
```kotlin
RecordingState.RECORDING -> {
    binding.vPulseRing.visibility = View.VISIBLE
    pulseAnimator?.start()
}
RecordingState.PAUSED, RecordingState.IDLE -> {
    pulseAnimator?.pause()    // or cancel() and reset alpha
    binding.vPulseRing.visibility = View.GONE
}
```

`ObjectAnimator` animates the `alpha` property (0.0 = invisible, 1.0 = opaque). `RESTART` repeat mode means it fades to 0, jumps back to 0.6, and fades again (not a ping-pong bounce). This gives a consistent "blinking" effect.

### State Observation

```kotlin
private fun observeViewModel() {
    viewModel.recordingState.observe(viewLifecycleOwner) { state ->
        updateRecordingUI(state)
    }

    viewModel.elapsedMs.observe(viewLifecycleOwner) { ms ->
        val secs = ms / 1000
        binding.tvTimer.text = String.format("%d:%02d", secs / 60, secs % 60)
    }

    viewModel.amplitude.observe(viewLifecycleOwner) { amp ->
        binding.waveformView.addAmplitude(amp)
    }

    viewModel.allVoiceNotes.observe(viewLifecycleOwner) { notes ->
        adapter.submitList(notes)
    }

    viewModel.playingNoteId.observe(viewLifecycleOwner) { id ->
        adapter.setPlayingId(id)
    }
}

private fun updateRecordingUI(state: RecordingState) {
    when (state) {
        RecordingState.IDLE -> {
            binding.btnRecord.setImageResource(R.drawable.ic_mic)
            binding.tvRecordStatus.text = "Tap to record"
            binding.tvTimer.text = "0:00"
            binding.btnPause.visibility = View.GONE
            binding.btnRestart.visibility = View.GONE
            pulseAnimator?.cancel()
            binding.vPulseRing.visibility = View.GONE
        }
        RecordingState.RECORDING -> {
            binding.btnRecord.setImageResource(R.drawable.ic_stop)
            binding.tvRecordStatus.text = "Recording"
            binding.btnPause.visibility = View.VISIBLE
            binding.btnRestart.visibility = View.VISIBLE
            binding.btnPause.setImageResource(R.drawable.ic_pause)
            pulseAnimator?.start()
            binding.vPulseRing.visibility = View.VISIBLE
        }
        RecordingState.PAUSED -> {
            binding.tvRecordStatus.text = "Paused"
            binding.btnPause.setImageResource(R.drawable.ic_play)
            pulseAnimator?.pause()
        }
    }
}
```

---

## VoiceNotesViewModel

**File:** `ui/voice/VoiceNotesViewModel.kt`

### Recording Technical Details

| Parameter | Value | Why |
|-----------|-------|-----|
| Audio source | `MIC` | Standard microphone input |
| Output format | `MPEG_4` | Container format for M4A |
| Encoder | `AAC` | Standard audio codec, good compression |
| Sample rate | 44,100 Hz | CD quality, standard for voice memos |
| Bit rate | 128,000 bps | Good quality/size balance |
| File extension | `.m4a` | MPEG-4 Audio |
| Storage | `context.filesDir` | App private storage |

**Comparison with in-entry recording:**

| Aspect | Standalone (VoiceNotesViewModel) | In-Entry (NewEntryViewModel) |
|--------|----------------------------------|------------------------------|
| API | `MediaRecorder` | `AudioRecord` |
| Format | AAC/M4A | Raw PCM WAV |
| Sample rate | 44,100 Hz | 16,000 Hz |
| File size | ~1 MB/min | ~2 MB/min |
| Purpose | Playback only | AI transcription |

### State Properties

```kotlin
private val _recordingState = MutableLiveData(RecordingState.IDLE)
val recordingState: LiveData<RecordingState> = _recordingState

private val _elapsedMs = MutableLiveData(0L)
val elapsedMs: LiveData<Long> = _elapsedMs

private val _amplitude = MutableLiveData(0f)
val amplitude: LiveData<Float> = _amplitude

val allVoiceNotes: LiveData<List<VoiceNote>> = repository.allVoiceNotes

private val _playingNoteId = MutableLiveData<Long?>(null)
val playingNoteId: LiveData<Long?> = _playingNoteId
```

### Recording Implementation

```kotlin
fun startRecording() {
    val context = getApplication<Application>()
    val file = File(context.filesDir, "voice_${System.currentTimeMillis()}.m4a")
    currentFilePath = file.absolutePath

    recorder = MediaRecorder().apply {
        setAudioSource(MediaRecorder.AudioSource.MIC)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        setAudioSamplingRate(44_100)
        setAudioEncodingBitRate(128_000)
        setOutputFile(file.absolutePath)
        prepare()
        start()
    }

    recordingStartMs = System.currentTimeMillis()
    _recordingState.postValue(RecordingState.RECORDING)
    startTimerAndAmplitude()
}

private fun startTimerAndAmplitude() {
    timerJob = viewModelScope.launch {
        while (isActive) {
            delay(80)    // sample every 80ms
            val now = System.currentTimeMillis()
            _elapsedMs.postValue(accumulatedMs + (now - recordingStartMs))

            // Get amplitude from MediaRecorder (0–32767 range)
            val amp = recorder?.let {
                runCatching { it.maxAmplitude / 32767f }.getOrDefault(0f)
            } ?: 0f
            _amplitude.postValue(amp.coerceIn(0f, 1f))
        }
    }
}
```

### Pause/Resume

```kotlin
fun pauseRecording() {
    if (_recordingState.value != RecordingState.RECORDING) return
    recorder?.pause()    // API 24+ — MediaRecorder.pause()
    accumulatedMs += System.currentTimeMillis() - recordingStartMs
    timerJob?.cancel()
    _recordingState.postValue(RecordingState.PAUSED)
}

fun resumeRecording() {
    if (_recordingState.value != RecordingState.PAUSED) return
    recorder?.resume()   // API 24+
    recordingStartMs = System.currentTimeMillis()
    _recordingState.postValue(RecordingState.RECORDING)
    startTimerAndAmplitude()
}
```

**Note:** `MediaRecorder.pause()` and `resume()` require API 24 (Android 7.0). Since `minSdk = 26`, this is safe.

### Stop and Save

```kotlin
fun stopRecording(save: Boolean, title: String = "Voice note") {
    timerJob?.cancel()
    recorder?.stop()
    recorder?.release()
    recorder = null

    val finalMs = accumulatedMs + if (recordingStartMs > 0)
        System.currentTimeMillis() - recordingStartMs else 0L

    if (save && currentFilePath != null) {
        val note = VoiceNote(
            title = title,
            filePath = currentFilePath!!,
            durationMs = finalMs,
            createdAt = DateUtils.nowString()
        )
        viewModelScope.launch {
            repository.insertVoiceNote(note)
        }
    } else {
        currentFilePath?.let { File(it).delete() }
    }

    currentFilePath = null
    accumulatedMs = 0L
    recordingStartMs = 0L
    _recordingState.postValue(RecordingState.IDLE)
    _elapsedMs.postValue(0L)
    _amplitude.postValue(0f)
}
```

### Playback

```kotlin
private var mediaPlayer: MediaPlayer? = null

fun togglePlay(note: VoiceNote) {
    if (_playingNoteId.value == note.id) {
        // Same note — stop playback
        stopPlayback()
    } else {
        // Different note or none — start new
        stopPlayback()
        mediaPlayer = MediaPlayer().apply {
            setDataSource(note.filePath)
            prepare()
            start()
            setOnCompletionListener { stopPlayback() }
        }
        _playingNoteId.postValue(note.id)
    }
}

private fun stopPlayback() {
    mediaPlayer?.stop()
    mediaPlayer?.release()
    mediaPlayer = null
    _playingNoteId.postValue(null)
}
```

`_playingNoteId` drives the play/pause icon in the adapter: if `note.id == playingNoteId`, show pause icon; otherwise show play icon.

### Delete

```kotlin
fun deleteVoiceNote(note: VoiceNote) {
    if (_playingNoteId.value == note.id) stopPlayback()
    File(note.filePath).delete()
    viewModelScope.launch {
        repository.deleteVoiceNote(note)
    }
}
```

File deletion is synchronous (fast, doesn't need IO coroutine); DB deletion is in a coroutine.

---

## WaveformView

**File:** `ui/voice/WaveformView.kt`

A custom `View` subclass that renders a live scrolling waveform during recording.

### Design Parameters

```kotlin
private val barCount = 40       // total visible bars
private val barWidth = 6f       // pixels
private val barGap   = 3f       // pixels between bars
private val minBarH  = 6f       // minimum height even for silence
private val cornerR  = 3f       // rounded rectangle corner radius
```

**Total width occupied:** 40 × (6 + 3) = 360px (about 120dp at 3x density)

### Color Tiers (Amplitude → Color)

| Amplitude Range | Resource | Intended Look |
|-----------------|----------|---------------|
| > 0.7 | `R.color.wave_bright` | Bright white/accent — loud sounds |
| 0.2–0.7 | `R.color.wave_active` | Mid-brightness — normal speech |
| ≤ 0.2 | `R.color.wave_inactive` | Dim — quiet/silence |

### Data Model

```kotlin
private val amplitudes = ArrayDeque<Float>()  // max barCount entries

fun addAmplitude(amp: Float) {
    if (amplitudes.size >= barCount) {
        amplitudes.removeFirst()    // scroll: drop oldest (left)
    }
    amplitudes.addLast(amp)         // add newest (right)
    invalidate()                    // trigger onDraw()
}
```

The `ArrayDeque` acts as a sliding window: new amplitudes push in from the right, old ones scroll off the left.

### Drawing Logic

```kotlin
override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val centerY = height / 2f

    val brightPaint  = Paint().apply { color = ContextCompat.getColor(context, R.color.wave_bright); isAntiAlias = true }
    val activePaint  = Paint().apply { color = ContextCompat.getColor(context, R.color.wave_active); isAntiAlias = true }
    val inactivePaint = Paint().apply { color = ContextCompat.getColor(context, R.color.wave_inactive); isAntiAlias = true }

    for (i in 0 until barCount) {
        // For positions beyond current data, show subtle baseline (idle appearance)
        val amp = if (i < amplitudes.size) amplitudes[i] else 0.15f

        val barH = (minBarH + amp * (height * 0.9f - minBarH)).coerceAtLeast(minBarH)
        val left  = i * (barWidth + barGap)
        val top   = centerY - barH / 2f
        val right = left + barWidth
        val bottom = centerY + barH / 2f
        val rect = RectF(left, top, right, bottom)

        val paint = when {
            amp > 0.7f -> brightPaint
            amp > 0.2f -> activePaint
            else       -> inactivePaint
        }
        canvas.drawRoundRect(rect, cornerR, cornerR, paint)
    }
}
```

**Coordinate system:**
- `centerY = height / 2f` — bars are centered vertically
- Bar height scales from `minBarH` (6px) at amp=0 to `height × 0.9` at amp=1
- Each bar is positioned at `x = i * (barWidth + barGap)`
- `drawRoundRect()` draws the rounded rectangle for each bar

### Idle Baseline Appearance

When no amplitude data is present (first 40 bars before recording fills the buffer), `amp = 0.15f` is used:
- Height: 6 + 0.15 × (maxHeight - 6) ≈ small but visible
- Color: `wave_inactive` (dim)
- This creates a subtle "flat line" pattern instead of a completely empty view

---

## MiniWaveformView

**File:** `ui/voice/MiniWaveformView.kt`

A smaller, static decorative waveform shown in each voice note list item. No animation — purely visual decoration.

### Design Parameters

```kotlin
private val barCount = 10
private val barWidth = 3f
private val barGap   = 2f
private val cornerR  = 1.5f

// Fixed pre-defined heights for natural-looking variation
private val heights = floatArrayOf(0.4f, 0.7f, 0.9f, 0.5f, 0.8f, 0.3f, 0.6f, 0.5f, 0.85f, 0.4f)
```

### Drawing

```kotlin
override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val centerY = height / 2f
    val paint = Paint().apply {
        color = ContextCompat.getColor(context, R.color.wave_saved)
        isAntiAlias = true
    }
    for (i in 0 until barCount) {
        val amp = heights[i]
        val barH = (amp * height * 0.9f).coerceAtLeast(3f)
        val left = i * (barWidth + barGap)
        val rect = RectF(left, centerY - barH/2, left + barWidth, centerY + barH/2)
        canvas.drawRoundRect(rect, cornerR, cornerR, paint)
    }
}
```

Single color (`wave_saved`) — no amplitude-based tier. The pre-defined heights create a natural-looking waveform shape.

---

## VoiceNoteAdapter

**File:** `ui/voice/VoiceNoteAdapter.kt`  
**Item Layout:** `item_voice_note.xml`

```kotlin
class VoiceNoteAdapter(
    private val onPlayClick: (VoiceNote) -> Unit,
    private val onLongClick: (VoiceNote) -> Unit
) : ListAdapter<VoiceNote, VoiceNoteAdapter.ViewHolder>(DIFF)
```

### Item Layout Structure

```
item_voice_note.xml
├── ibPlay (ImageButton — play/pause icon)
├── tvTitle (TextView — note title)
├── tvMeta ("Apr 23 · 07:12 AM · 1m 42s")
└── miniWaveform (MiniWaveformView — decorative)
```

### Binding

```kotlin
override fun onBindViewHolder(holder: ViewHolder, position: Int) {
    val note = getItem(position)
    val isPlaying = note.id == playingId

    // Toggle play/pause icon based on playing state
    holder.binding.ibPlay.setImageResource(
        if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
    )

    holder.binding.tvTitle.text = note.title

    // Meta: date + time + duration
    val dateTime = DateUtils.formatEntryMeta(
        note.createdAt.substring(0, 10),   // extract date part
        note.createdAt
    )
    holder.binding.tvMeta.text = "$dateTime · ${note.formattedDuration()}"

    holder.binding.ibPlay.setOnClickListener { onPlayClick(note) }
    holder.itemView.setOnLongClickListener {
        onLongClick(note)
        true
    }
}
```

### Playing State Update

```kotlin
private var playingId: Long? = null

fun setPlayingId(id: Long?) {
    playingId = id
    notifyDataSetChanged()    // refreshes all items to update icons
}
```

`notifyDataSetChanged()` is acceptable here because it's called infrequently (once when play starts/stops) and the list is typically small (tens of items, not hundreds).

### Delete Flow (from Fragment)

```kotlin
// Fragment passes long-click callback to adapter:
private fun showDeleteConfirmation(note: VoiceNote) {
    AlertDialog.Builder(requireContext())
        .setTitle("Delete recording?")
        .setMessage("\"${note.title}\" will be permanently deleted.")
        .setPositiveButton("Delete") { _, _ -> viewModel.deleteVoiceNote(note) }
        .setNegativeButton("Cancel", null)
        .show()
}
```
