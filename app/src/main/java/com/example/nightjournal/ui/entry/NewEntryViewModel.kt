package com.example.nightjournal.ui.entry

import android.Manifest
import android.app.Application
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import com.example.nightjournal.ai.AudioPreprocessor
import com.example.nightjournal.ai.GemmaEngine
import com.example.nightjournal.ai.IcsGenerator
import com.example.nightjournal.ai.ModelDownloadManager
import com.example.nightjournal.data.ActivityButton
import com.example.nightjournal.data.JournalEntry
import com.example.nightjournal.data.JournalRepository
import kotlinx.coroutines.isActive
import com.example.nightjournal.data.Mood
import com.example.nightjournal.utils.DateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class NewEntryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = JournalRepository(application)

    val activityButtons: LiveData<List<ActivityButton>> = repository.allButtons

    // ── Entry fields ─────────────────────────────────────────────────────────

    private val _selectedMood = MutableLiveData<Mood?>(null)
    val selectedMood: LiveData<Mood?> = _selectedMood

    private val _tags = MutableLiveData<List<String>>(emptyList())
    val tags: LiveData<List<String>> = _tags

    private val _saveSuccess = MutableLiveData(false)
    val saveSuccess: LiveData<Boolean> = _saveSuccess

    private val _deleteSuccess = MutableLiveData(false)
    val deleteSuccess: LiveData<Boolean> = _deleteSuccess

    private val _entryContent = MutableLiveData<String>()
    val entryContent: LiveData<String> = _entryContent

    private val _entryTitle = MutableLiveData<String>()
    val entryTitle: LiveData<String> = _entryTitle

    // ── Voice recording ──────────────────────────────────────────────────────

    enum class RecordingState { IDLE, RECORDING, PAUSED, DONE }

    private val _recordingState = MutableLiveData(RecordingState.IDLE)
    val recordingState: LiveData<RecordingState> = _recordingState

    private val _elapsedMs = MutableLiveData(0L)
    val elapsedMs: LiveData<Long> = _elapsedMs

    private val _voiceNotePath = MutableLiveData<String?>(null)
    val voiceNotePath: LiveData<String?> = _voiceNotePath

    // AudioRecord records directly at the model's required format — no reprocessing needed
    private val recSampleRate = 16_000
    private val recMaxSec     = 600                          // 10-minute cap
    private val recMaxSamples = recSampleRate * recMaxSec    // 9,600,000 shorts = ~19.2 MB
    private val recReadChunk  = 4096                         // samples per read (~256 ms)

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private var pcmBuffer: ShortArray? = null                // allocated on first use
    private var sampleCount = 0
    private var player: MediaPlayer? = null
    private var pendingVoicePath: String? = null
    private var recordingStartMs = 0L
    private var accumulatedMs = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            if (_recordingState.value == RecordingState.RECORDING) {
                _elapsedMs.value = accumulatedMs + (System.currentTimeMillis() - recordingStartMs)
                handler.postDelayed(this, 200)
            }
        }
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun startRecording() {
        val context = getApplication<Application>()
        val file = File(context.filesDir, "entry_voice_${System.currentTimeMillis()}.wav")
        pendingVoicePath = file.absolutePath
        if (pcmBuffer == null) pcmBuffer = ShortArray(recMaxSamples)
        sampleCount = 0

        val minBuf = AudioRecord.getMinBufferSize(
            recSampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            recSampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, recReadChunk * 2)
        )
        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord?.release(); audioRecord = null; return
        }
        audioRecord!!.startRecording()
        recordingStartMs = System.currentTimeMillis()
        accumulatedMs = 0L
        _recordingState.postValue(RecordingState.RECORDING)
        handler.post(timerRunnable)
        launchCaptureLoop()
    }

    private fun launchCaptureLoop() {
        val buf = pcmBuffer ?: return
        recordingJob = viewModelScope.launch(Dispatchers.IO) {
            val ar = audioRecord ?: return@launch
            while (isActive && sampleCount < recMaxSamples) {
                val toRead = minOf(recReadChunk, recMaxSamples - sampleCount)
                val n = ar.read(buf, sampleCount, toRead)
                when {
                    n > 0 -> {
                        sampleCount += n
                        if (sampleCount >= recMaxSamples) {
                            withContext(Dispatchers.Main) { stopRecording(keep = true) }
                            break
                        }
                    }
                    n == AudioRecord.ERROR_INVALID_OPERATION ||
                    n == AudioRecord.ERROR_BAD_VALUE -> break
                }
            }
        }
    }

    fun pauseRecording() {
        if (_recordingState.value != RecordingState.RECORDING) return
        recordingJob?.cancel(); recordingJob = null
        audioRecord?.stop()
        accumulatedMs += System.currentTimeMillis() - recordingStartMs
        handler.removeCallbacks(timerRunnable)
        _recordingState.postValue(RecordingState.PAUSED)
    }

    fun resumeRecording() {
        if (_recordingState.value != RecordingState.PAUSED) return
        audioRecord?.startRecording()
        recordingStartMs = System.currentTimeMillis()
        _recordingState.postValue(RecordingState.RECORDING)
        handler.post(timerRunnable)
        launchCaptureLoop()
    }

    fun stopRecording(keep: Boolean = true) {
        handler.removeCallbacks(timerRunnable)
        recordingJob?.cancel(); recordingJob = null
        if (_recordingState.value == RecordingState.RECORDING) {
            accumulatedMs += System.currentTimeMillis() - recordingStartMs
        }
        audioRecord?.stop(); audioRecord?.release(); audioRecord = null
        recordingStartMs = 0L

        val captured = sampleCount
        if (keep && pendingVoicePath != null && accumulatedMs > 500 && captured > 0) {
            val path = pendingVoicePath!!
            val buf  = pcmBuffer!!.copyOf(captured)   // snapshot before next recording can reuse buffer
            viewModelScope.launch(Dispatchers.IO) {
                AudioPreprocessor.writeWavFile(buf, captured, path)
                _voiceNotePath.postValue(path)
                _recordingState.postValue(RecordingState.DONE)
            }
        } else {
            pendingVoicePath?.let { File(it).delete() }
            pendingVoicePath = null
            sampleCount = 0
            _recordingState.postValue(RecordingState.IDLE)
        }
        accumulatedMs = 0L
        _elapsedMs.postValue(0L)
    }

    fun discardRecording() {
        stopPlayback()
        recordingJob?.cancel(); recordingJob = null
        handler.removeCallbacks(timerRunnable)
        audioRecord?.stop(); audioRecord?.release(); audioRecord = null
        val path = _voiceNotePath.value ?: pendingVoicePath
        path?.let { File(it).delete() }
        pendingVoicePath = null
        sampleCount = 0
        accumulatedMs = 0L
        _voiceNotePath.value = null
        _recordingState.value = RecordingState.IDLE
        _elapsedMs.value = 0L
        _transcription.value = ""
        _transcriptionState.value = TranscriptionState.IDLE
        _calendarEventsIcs.value = null
        _transcribedText.value = null
    }

    fun togglePlayback() {
        val path = _voiceNotePath.value ?: return
        if (player != null) {
            stopPlayback()
        } else {
            player = runCatching {
                MediaPlayer().apply {
                    setDataSource(path)
                    prepare()
                    start()
                    setOnCompletionListener { stopPlayback() }
                }
            }.getOrNull()
        }
    }

    private fun stopPlayback() {
        player?.release()
        player = null
    }

    // ── AI transcription ─────────────────────────────────────────────────────

    enum class TranscriptionState { IDLE, DOWNLOADING, INITIALIZING, TRANSCRIBING, DONE, ERROR }

    private val _transcriptionState = MutableLiveData(TranscriptionState.IDLE)
    val transcriptionState: LiveData<TranscriptionState> = _transcriptionState

    private val _transcription = MutableLiveData("")
    val transcription: LiveData<String> = _transcription

    /** Emits each individual token as it arrives from the model — used to append live to the entry body. */
    private val _transcriptionChunk = MutableLiveData<String>()
    val transcriptionChunk: LiveData<String> = _transcriptionChunk

    private val _downloadProgress = MutableLiveData<ModelDownloadManager.Progress?>()
    val downloadProgress: LiveData<ModelDownloadManager.Progress?> = _downloadProgress

    private val _calendarEventsIcs = MutableLiveData<String?>(null)
    val calendarEventsIcs: LiveData<String?> = _calendarEventsIcs

    /** The finalized transcription text that is stored in the DB. Populated when transcription completes. */
    private val _transcribedText = MutableLiveData<String?>(null)
    val transcribedText: LiveData<String?> = _transcribedText

    fun setTranscribedText(text: String) {
        _transcribedText.value = text.takeIf { it.isNotBlank() }
    }

    fun clearTranscribedText() {
        _transcribedText.value = null
    }

    // ── On-device mood detection ─────────────────────────────────────────────

    enum class MoodDetectState { IDLE, RUNNING, DONE, ERROR }

    private val _moodDetectState = MutableLiveData(MoodDetectState.IDLE)
    val moodDetectState: LiveData<MoodDetectState> = _moodDetectState

    fun detectMoodFromText(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            try {
                _moodDetectState.postValue(MoodDetectState.RUNNING)
                val context = getApplication<Application>()
                GemmaEngine.initialize(context)
                val sb = StringBuilder()
                GemmaEngine.detectMood(text).collect { chunk -> sb.append(chunk) }
                val raw = sb.toString().trim().lowercase()
                val detected = when {
                    "joyful" in raw -> Mood.JOYFUL
                    "good"   in raw -> Mood.GOOD
                    "calm"   in raw -> Mood.CALM
                    "low"    in raw -> Mood.LOW
                    else            -> Mood.OKAY
                }
                _selectedMood.postValue(detected)
                _moodDetectState.postValue(MoodDetectState.DONE)
            } catch (e: Exception) {
                Log.e("NewEntryViewModel", "Mood detection failed", e)
                _moodDetectState.postValue(MoodDetectState.ERROR)
            }
        }
    }

    fun isModelReady(): Boolean = GemmaEngine.isModelDownloaded(getApplication())

    /** Called after the user confirms the download. */
    fun downloadModelThenTranscribe() {
        val context = getApplication<Application>()
        val model = com.example.nightjournal.utils.AiPreferences.getSelectedModel(context)
        viewModelScope.launch {
            try {
                _transcriptionState.postValue(TranscriptionState.DOWNLOADING)
                ModelDownloadManager.downloadModel(context, model).collect { progress ->
                    _downloadProgress.postValue(progress)
                    if (progress.error != null) throw progress.error
                }
                runTranscription()
            } catch (e: Exception) {
                Log.e("NewEntryViewModel", "Download failed", e)
                _transcriptionState.postValue(TranscriptionState.ERROR)
            }
        }
    }

    /** Called when model is already on-device. */
    fun startTranscription() {
        viewModelScope.launch {
            try {
                runTranscription()
            } catch (e: Exception) {
                Log.e("NewEntryViewModel", "Transcription failed", e)
                _transcriptionState.postValue(TranscriptionState.ERROR)
            }
        }
    }

    private suspend fun runTranscription() {
        val path = _voiceNotePath.value ?: return
        val context = getApplication<Application>()

        _transcriptionState.postValue(TranscriptionState.INITIALIZING)
        GemmaEngine.initialize(context)

        _transcriptionState.postValue(TranscriptionState.TRANSCRIBING)
        val audioBytes = withContext(Dispatchers.IO) {
            AudioPreprocessor.processForGemma(path)
        }

        val sb = StringBuilder()
        GemmaEngine.transcribeAudio(audioBytes).collect { chunk ->
            sb.append(chunk)
            _transcriptionChunk.postValue(chunk)
            _transcription.postValue(sb.toString())
        }
        _transcriptionState.postValue(TranscriptionState.DONE)
        _transcribedText.postValue(sb.toString().takeIf { it.isNotBlank() })
    }

    fun extractCalendarEventsFromText(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                GemmaEngine.initialize(context)
                val sb = StringBuilder()
                GemmaEngine.extractCalendarEvents(text).collect { chunk -> sb.append(chunk) }
                val raw = IcsGenerator.sanitize(sb.toString())
                if (IcsGenerator.hasEvents(raw)) {
                    _calendarEventsIcs.postValue(IcsGenerator.buildCalendar(raw))
                } else {
                    _noEventsFound.postValue(Unit)
                }
            } catch (e: Exception) {
                Log.e("EventExtract", "Event extraction from text failed", e)
                _extractError.postValue(e.message ?: "Extraction failed")
            }
        }
    }

    private val _noEventsFound = MutableLiveData<Unit>()
    val noEventsFound: LiveData<Unit> = _noEventsFound

    private val _extractError = MutableLiveData<String?>()
    val extractError: LiveData<String?> = _extractError

    fun extractCalendarEvents() {
        val transcript = _transcription.value
        Log.d("EventExtract", "extractCalendarEvents called, transcript='${transcript?.take(120)}' blank=${transcript.isNullOrBlank()}")
        val text = transcript?.takeIf { it.isNotBlank() } ?: run {
            Log.w("EventExtract", "Transcript is blank – aborting")
            return
        }
        viewModelScope.launch {
            try {
                Log.d("EventExtract", "Coroutine started, sending ${text.length} chars to Gemma")
                val sb = StringBuilder()
                GemmaEngine.extractCalendarEvents(text).collect { chunk ->
                    Log.d("EventExtract", "Chunk received (${chunk.length} chars): ${chunk.take(80)}")
                    sb.append(chunk)
                }
                val raw = IcsGenerator.sanitize(sb.toString())
                Log.d("EventExtract", "Sanitized output (${raw.length} chars):\n$raw")
                val found = IcsGenerator.hasEvents(raw)
                Log.d("EventExtract", "hasEvents=$found")
                if (found) {
                    val ics = IcsGenerator.buildCalendar(raw)
                    Log.d("EventExtract", "Posting ICS (${ics.length} chars) to LiveData")
                    _calendarEventsIcs.postValue(ics)
                } else {
                    Log.w("EventExtract", "No VEVENT blocks in LLM output – nothing posted")
                }
            } catch (e: Exception) {
                Log.e("EventExtract", "Event extraction failed", e)
            }
        }
    }

    // ── Entry save / load ────────────────────────────────────────────────────

    private var existingEntry: JournalEntry? = null

    fun loadEntry(entryId: Long) {
        viewModelScope.launch {
            existingEntry = repository.getEntryById(entryId)
            existingEntry?.let {
                _selectedMood.postValue(
                    runCatching { Mood.valueOf(it.mood) }.getOrDefault(Mood.OKAY)
                )
                _tags.postValue(it.getTagList())
                _entryContent.postValue(it.content)
                _entryTitle.postValue(it.title)
                if (it.voiceNotePath != null) {
                    _voiceNotePath.postValue(it.voiceNotePath)
                    _recordingState.postValue(RecordingState.DONE)
                }
                _transcribedText.postValue(it.transcribedText)
            }
        }
    }

    fun setMood(mood: Mood) { _selectedMood.value = mood }

    fun addTag(tag: String) {
        val current = _tags.value.orEmpty().toMutableList()
        if (tag.isNotBlank() && !current.contains(tag)) {
            current.add(tag)
            _tags.value = current
        }
    }

    fun removeTag(tag: String) {
        _tags.value = _tags.value.orEmpty().filter { it != tag }
    }

    fun deleteEntry() {
        val entry = existingEntry ?: return
        viewModelScope.launch {
            repository.delete(entry)
            _deleteSuccess.postValue(true)
        }
    }

    fun saveEntry(title: String, content: String, transcribedText: String? = null, targetDate: String? = null) {
        if (content.isBlank()) return
        val mood = _selectedMood.value ?: Mood.OKAY
        val resolvedTitle = title.trim().ifBlank {
            content.lines().firstOrNull()?.take(50) ?: "Journal entry"
        }
        val attachedVoicePath = _voiceNotePath.value
        val resolvedTranscription = transcribedText?.takeIf { it.isNotBlank() }
            ?: _transcribedText.value

        viewModelScope.launch {
            val entry = existingEntry?.copy(
                title = resolvedTitle,
                content = content,
                mood = mood.name,
                tags = _tags.value.orEmpty().joinToString(","),
                voiceNotePath = attachedVoicePath ?: existingEntry?.voiceNotePath,
                transcribedText = resolvedTranscription ?: existingEntry?.transcribedText
            ) ?: JournalEntry(
                title = resolvedTitle,
                content = content,
                mood = mood.name,
                tags = _tags.value.orEmpty().joinToString(","),
                date = targetDate ?: DateUtils.todayString(),
                createdAt = DateUtils.nowString(),
                voiceNotePath = attachedVoicePath,
                transcribedText = resolvedTranscription
            )
            repository.insert(entry)
            _saveSuccess.postValue(true)
        }
    }

    override fun onCleared() {
        super.onCleared()
        handler.removeCallbacks(timerRunnable)
        recordingJob?.cancel()
        audioRecord?.stop(); audioRecord?.release()
        stopPlayback()
        if (_saveSuccess.value != true) {
            pendingVoicePath?.let { File(it).delete() }
        }
    }
}
