# 8. AI Features

## Overview

NightJournal includes fully on-device AI powered by **Gemma 4 E2B** (an instruction-tuned, 2-billion-parameter model in a ~2.5 GB quantized format) via Google's **LiteRT-LM** library. No data is ever sent to the cloud.

### Two AI Features

| Feature | Input | Output | Triggered by |
|---------|-------|--------|-------------|
| Voice Transcription | WAV audio bytes (16kHz, mono, 16-bit PCM) | Text (streamed) | User taps "Transcribe" in `RecordingBottomSheet` |
| Calendar Event Extraction | Transcription text | VEVENT iCal blocks (streamed) | User taps "Extract Events" |

### LiteRT-LM Architecture

```
App code (Kotlin)
    │ calls
    ▼
GemmaEngine (singleton Kotlin wrapper)
    │ delegates to
    ▼
com.google.ai.edge.litertlm.Engine  (Java/Kotlin LiteRT-LM class)
    │ runs on
    ▼
GPU backend (main inference) + CPU backend (audio processing)
    │ uses model file
    ▼
gemma-4-E2B-it.litertlm  (~2.5 GB file in app filesDir)
```

---

## GemmaEngine

**File:** `ai/GemmaEngine.kt`

A singleton object wrapping the LiteRT-LM `Engine`. Singleton ensures the model is loaded only once — loading a 2.5 GB model takes several seconds and consumes significant RAM.

### Initialization

```kotlin
object GemmaEngine {
    private var engine: Engine? = null

    fun isModelDownloaded(context: Context): Boolean =
        File(modelPath(context)).exists()

    fun modelPath(context: Context): String =
        "${context.filesDir.absolutePath}/$MODEL_FILENAME"

    fun isReady(): Boolean = engine != null

    suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
        if (engine != null) return@withContext    // already loaded

        val config = EngineConfig(
            modelPath = modelPath(context),
            backend = Backend.GPU(),          // main inference: GPU for speed
            audioBackend = Backend.CPU()      // audio preprocessing: CPU for accuracy
        )
        engine = Engine(config).also { it.initialize() }
    }

    fun release() {
        engine?.close()
        engine = null
    }
}
```

**Why GPU for main, CPU for audio?**  
GPU acceleration dramatically speeds up the transformer inference (text generation tokens/sec). However, audio preprocessing (mel spectogram computation, etc.) can be more stable on CPU and doesn't benefit as much from GPU parallelism for the small audio chunks used here.

### Transcription

```kotlin
suspend fun transcribeAudio(audioBytes: ByteArray): Flow<String> = flow {
    val eng = engine ?: error("GemmaEngine not initialized")

    val conversation = eng.createConversation(
        systemInstruction = "You are an accurate transcription assistant. " +
                            "Output only the spoken words, no commentary."
    )

    conversation.sendMessageAsync(
        message = Message.audio(audioBytes) +
                  Message.text("Transcribe this audio exactly as spoken.")
    ).collect { chunk ->
        emit(chunk.text)
    }
}
```

`sendMessageAsync()` returns a `Flow<Message>` that emits chunks as the model generates them. The `emit(chunk.text)` call forwards each text chunk to the caller's Flow. This streaming approach means the transcription card in the UI starts showing text within seconds, rather than waiting for the entire transcription to complete.

### Calendar Event Extraction

```kotlin
suspend fun extractCalendarEvents(transcript: String): Flow<String> = flow {
    val eng = engine ?: error("GemmaEngine not initialized")

    val today = LocalDate.now().toString()

    val systemPrompt = """
        You are a calendar assistant. Extract calendar events from user-provided text.
        Output iCalendar VEVENT blocks only. Use this exact format:
        BEGIN:VEVENT
        DTSTART:YYYYMMDDTHHmmss
        DTEND:YYYYMMDDTHHmmss
        SUMMARY:Event title
        DESCRIPTION:Optional details
        END:VEVENT
        Default duration is 1 hour. Today's date is $today.
        If no events are found, output only: NO_EVENTS
    """.trimIndent()

    val conversation = eng.createConversation(systemInstruction = systemPrompt)

    conversation.sendMessageAsync(
        message = Message.text("Extract calendar events from this text:\n\n$transcript")
    ).collect { chunk ->
        emit(chunk.text)
    }
}
```

**Note:** A fresh `conversation` is created for each request. LiteRT-LM conversations maintain a KV cache across turns in a multi-turn conversation. For single-turn tasks like this, creating a new conversation ensures no context contamination from previous transcription sessions.

### General Purpose Generation

```kotlin
suspend fun generate(systemPrompt: String, userPrompt: String): Flow<String> = flow {
    val eng = engine ?: error("GemmaEngine not initialized")
    val conversation = eng.createConversation(systemInstruction = systemPrompt)
    conversation.sendMessageAsync(Message.text(userPrompt)).collect { chunk ->
        emit(chunk.text)
    }
}
```

Available for future use cases (summarization, mood suggestions, etc.).

---

## AudioPreprocessor

**File:** `ai/AudioPreprocessor.kt`

Handles all audio format conversion. The Gemma model requires audio as 16 kHz, mono, 16-bit PCM in a WAV container.

### Main Entry Point

```kotlin
object AudioPreprocessor {
    fun processForGemma(filePath: String): ByteArray {
        return if (filePath.endsWith(".wav", ignoreCase = true)) {
            File(filePath).readBytes()    // WAV from in-entry recording — already correct format
        } else {
            // Legacy M4A path: decode → mix → resample → wrap in WAV
            val pcm = decodeToPcm(filePath)
            val mono = mixToMono(pcm.samples, pcm.channels)
            val resampled = resample(mono, pcm.sampleRate, 16_000)
            toWavBytes(resampled)
        }
    }
}
```

For in-entry recordings (WAV at 16kHz), this is a trivial `readBytes()`. For any legacy M4A file, a full decode/resample pipeline runs.

### WAV File Writing

Used by `NewEntryViewModel.stopRecording()` to write the captured PCM buffer to disk:

```kotlin
fun writeWavFile(samples: ShortArray, count: Int, outputPath: String) {
    val sampleRate  = 16_000
    val numChannels = 1
    val bitsPerSample = 16
    val byteRate    = sampleRate * numChannels * bitsPerSample / 8    // = 32,000
    val blockAlign  = numChannels * bitsPerSample / 8                  // = 2
    val dataSize    = count * blockAlign                               // count shorts × 2 bytes
    val fileSize    = 44 + dataSize                                    // 44-byte header + data

    FileOutputStream(outputPath).use { fos ->
        // 44-byte WAV header (RIFF/WAVE format)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            // RIFF chunk
            put("RIFF".toByteArray())
            putInt(fileSize - 8)       // file size - 8 bytes for RIFF header
            put("WAVE".toByteArray())
            // fmt sub-chunk
            put("fmt ".toByteArray())
            putInt(16)                 // sub-chunk size for PCM = 16
            putShort(1)                // audio format = 1 (PCM, uncompressed)
            putShort(numChannels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            // data sub-chunk
            put("data".toByteArray())
            putInt(dataSize)
        }.array()
        fos.write(header)

        // Stream audio data in 8KB chunks to avoid large single allocation
        val chunk = ByteArray(8192)
        var written = 0
        while (written < count) {
            val toWrite = minOf(4096, count - written)   // 4096 shorts = 8192 bytes
            ByteBuffer.wrap(chunk, 0, toWrite * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
                repeat(toWrite) { putShort(samples[written + it]) }
            }
            fos.write(chunk, 0, toWrite * 2)
            written += toWrite
        }
    }
}
```

**Streaming writes:** Rather than converting all 9.6 MB of samples to a `ByteArray` at once, data is written in 8KB chunks. This keeps peak memory usage low.

### WAV Header Format

| Offset | Size | Content |
|--------|------|---------|
| 0-3 | 4 | `"RIFF"` |
| 4-7 | 4 | File size - 8 (little-endian int) |
| 8-11 | 4 | `"WAVE"` |
| 12-15 | 4 | `"fmt "` (note trailing space) |
| 16-19 | 4 | 16 (fmt chunk size for PCM) |
| 20-21 | 2 | 1 (PCM format = no compression) |
| 22-23 | 2 | 1 (mono = 1 channel) |
| 24-27 | 4 | 16000 (sample rate Hz) |
| 28-31 | 4 | 32000 (byte rate = sampleRate × channels × bitsPerSample/8) |
| 32-33 | 2 | 2 (block align = channels × bitsPerSample/8) |
| 34-35 | 2 | 16 (bits per sample) |
| 36-39 | 4 | `"data"` |
| 40-43 | 4 | Data size in bytes |
| 44+ | variable | 16-bit PCM samples, little-endian |

### M4A Decode Pipeline (Legacy)

For any M4A file (e.g., an old voice note exported from the standalone voice notes):

```
decodeToPcm(filePath)
    Uses MediaExtractor to read track info (channels, sample rate, codec)
    Uses MediaCodec (AAC decoder) to decode compressed audio → raw PCM shorts
    Returns PcmData(samples: ShortArray, sampleRate: Int, channels: Int)

mixToMono(samples, channels)
    If channels > 1: averages every N adjacent samples into 1
    e.g., stereo: output[i] = (input[2i] + input[2i+1]) / 2

resample(input, fromRate, toRate=16000)
    Simple nearest-neighbor: output[i] = input[(i * fromRate) / toRate]
    Downsamples 44100 Hz → 16000 Hz (drops ~64% of samples)

toWavBytes(samples)
    Builds complete WAV ByteArray with header + data
    Uses ByteBuffer with LITTLE_ENDIAN order
```

---

## IcsGenerator

**File:** `ai/IcsGenerator.kt`

Converts the LLM's text output into valid `.ics` (iCalendar) format that can be opened by calendar apps.

### The Problem: LLM Output is Imperfect

Even with careful prompting, the model may output:
- Markdown code fences: ` ```ical ... ``` `
- ISO datetime format (`2026-04-30T09:00:00`) instead of iCal compact (`20260430T090000`)
- Spaces after property names: `SUMMARY: Meeting` instead of `SUMMARY:Meeting`
- YAML-style headers: `VEVENT:` instead of `BEGIN:VEVENT`

### Sanitization

```kotlin
fun sanitize(raw: String): String {
    var text = raw

    // 1. Strip markdown code fences
    text = text.replace(Regex("```[a-zA-Z]*\\n?"), "")
    text = text.replace("```", "")

    // 2. Convert YAML-style VEVENT: to proper BEGIN:VEVENT / END:VEVENT
    text = text.replace(Regex("^VEVENT:$", RegexOption.MULTILINE), "BEGIN:VEVENT")
    // Add END:VEVENT before next BEGIN:VEVENT if missing
    text = text.replace(Regex("(\\n)(BEGIN:VEVENT)"), "\nEND:VEVENT\n$2")

    // 3. Normalize ISO datetimes to compact iCal format
    // "2026-04-30T09:00:00" → "20260430T090000"
    text = text.replace(
        Regex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})")
    ) { m -> "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}T${m.groupValues[4]}${m.groupValues[5]}${m.groupValues[6]}" }

    // 4. Remove spaces after property colons
    // "SUMMARY: Foo" → "SUMMARY:Foo"
    text = text.replace(Regex("^([A-Z]+): ", RegexOption.MULTILINE), "$1:")

    return text.trim()
}
```

### Building a Complete VCALENDAR

```kotlin
fun buildCalendar(veventBlocks: String): String = buildString {
    appendLine("BEGIN:VCALENDAR")
    appendLine("VERSION:2.0")
    appendLine("PRODID:-//NightJournal//EN")
    appendLine("CALSCALE:GREGORIAN")
    appendLine("METHOD:PUBLISH")
    appendLine(veventBlocks.trim())
    appendLine("END:VCALENDAR")
}
```

A minimal valid VCALENDAR requires `VERSION:2.0` and `PRODID`. The VEVENT blocks are inserted verbatim (after sanitization).

### Example Generated ICS

```ics
BEGIN:VCALENDAR
VERSION:2.0
PRODID:-//NightJournal//EN
CALSCALE:GREGORIAN
METHOD:PUBLISH
BEGIN:VEVENT
DTSTART:20260502T100000
DTEND:20260502T110000
SUMMARY:Doctor appointment
DESCRIPTION:Annual checkup
END:VEVENT
BEGIN:VEVENT
DTSTART:20260503T140000
DTEND:20260503T150000
SUMMARY:Team meeting
END:VEVENT
END:VCALENDAR
```

### Writing and Sharing

```kotlin
fun writeToCache(context: Context, icsContent: String): Uri {
    val file = File(context.cacheDir, "events_${System.currentTimeMillis()}.ics")
    file.writeText(icsContent, Charsets.UTF_8)

    // FileProvider converts private file path to content:// URI
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
}

fun openInCalendar(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "text/calendar")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)    // grant read access to calendar app
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}
```

`FLAG_GRANT_READ_URI_PERMISSION` is required — without it, the calendar app cannot read the `content://` URI (FileProvider URIs are protected by default).

---

## ModelDownloadManager

**File:** `ai/ModelDownloadManager.kt`

Handles the one-time download of the ~2.5 GB Gemma 4 model.

### Download Flow

```kotlin
object ModelDownloadManager {

    private const val MODEL_URL = "https://huggingface.co/litert-community/" +
        "gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"

    fun downloadModel(context: Context): Flow<Progress> = flow {
        val destFile = File(GemmaEngine.modelPath(context))
        val tempFile = File(destFile.parent, "${destFile.name}.tmp")

        try {
            val connection = URL(MODEL_URL).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000     // 15 second connect timeout
            connection.readTimeout = 60_000        // 60 second read timeout
            connection.connect()

            val total = connection.contentLengthLong   // may be -1 if unknown
            var downloaded = 0L
            val buffer = ByteArray(64 * 1024)           // 64 KB chunks

            FileOutputStream(tempFile).use { fos ->
                connection.inputStream.use { stream ->
                    var n: Int
                    while (stream.read(buffer).also { n = it } != -1) {
                        fos.write(buffer, 0, n)
                        downloaded += n
                        emit(Progress(downloaded, total))    // emit progress
                    }
                }
            }

            // Atomic rename: only the complete file gets the final name
            tempFile.renameTo(destFile)
            emit(Progress(downloaded, downloaded, isDone = true))

        } catch (e: Exception) {
            tempFile.delete()    // clean up incomplete download
            emit(Progress(0, 0, error = e))
        }
    }.flowOn(Dispatchers.IO)    // entire flow runs on IO dispatcher
}
```

**Temp file pattern:** The download writes to `gemma-4-E2B-it.litertlm.tmp` first. Only after successful completion does it rename to `gemma-4-E2B-it.litertlm`. This means:
- A cancelled or failed download never leaves a partial file with the real filename
- `isModelDownloaded()` only returns `true` for a complete, valid download
- If the user kills the app mid-download, restarting starts the download fresh

### Progress Data Class

```kotlin
data class Progress(
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val error: Throwable? = null,
    val isDone: Boolean = false
) {
    // 0.0 to 1.0, clamped; -1 if total is unknown
    val fraction: Float
        get() = if (totalBytes > 0) (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                else -1f

    // Human-readable strings
    val mbDownloaded: String get() = "%.1f".format(bytesDownloaded / 1_048_576.0)
    val mbTotal: String      get() = "%.0f".format(totalBytes / 1_048_576.0)
}
```

In the UI (RecordingBottomSheet), this shows as:
```
"Downloading model 1234.5 / 2500 MB"
```

---

## AI Threading and Error Handling

### Threading Summary

| Operation | Dispatcher | Why |
|-----------|------------|-----|
| `GemmaEngine.initialize()` | IO | File I/O (reading model from disk) |
| `GemmaEngine.transcribeAudio()` | IO (internal) | Inference is blocking |
| `ModelDownloadManager.downloadModel()` | IO (flowOn) | Network + file I/O |
| `AudioPreprocessor.processForGemma()` | IO (called from VM) | File I/O + MediaCodec |
| UI updates from AI (transcription text) | Main (postValue) | LiveData updates |

### Error Handling Pattern

All AI operations are wrapped in try/catch within the ViewModel:

```kotlin
private fun runTranscription(path: String) {
    viewModelScope.launch(Dispatchers.IO) {
        try {
            // ... transcription code
            _transcriptionState.postValue(TranscriptionState.DONE)
        } catch (e: Exception) {
            Log.e("AI", "Transcription failed", e)
            _transcriptionState.postValue(TranscriptionState.ERROR)
        }
    }
}
```

The UI shows "Transcription error" when `TranscriptionState.ERROR` is observed, without crashing the app. The user can retry by tapping "Transcribe" again.
