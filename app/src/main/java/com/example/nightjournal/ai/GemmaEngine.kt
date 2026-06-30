package com.example.nightjournal.ai

import android.content.Context
import android.util.Log
import com.example.nightjournal.utils.AiPreferences
import com.example.nightjournal.utils.AiPreferences.Prompt
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.example.nightjournal.utils.BenchmarkLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

object GemmaEngine {

    private const val TAG = "GemmaEngine"

    private val initMutex = Mutex()
    private var engine: Engine? = null
    private var appContext: Context? = null

    // ── Model path helpers ─────────────────────────────────────────────────

    fun isModelDownloaded(context: Context): Boolean =
        File(context.filesDir, AiPreferences.getSelectedFilename(context)).exists()

    fun modelPath(context: Context): String =
        File(context.filesDir, AiPreferences.getSelectedFilename(context)).absolutePath

    fun isReady(): Boolean = engine != null

    // ── Initialise / release ───────────────────────────────────────────────

    suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
        if (engine != null) return@withContext
        initMutex.withLock {
            if (engine != null) return@withLock
            appContext = context.applicationContext
            val path = modelPath(context)
            check(File(path).exists()) { "Model file not found at $path" }
            Log.d(TAG, "Initializing engine with model: ${File(path).name}")
            val modelDef = AiPreferences.getSelectedModel(context)
            val config = if (modelDef.supportsAudio) {
                EngineConfig(modelPath = path, backend = Backend.GPU(), audioBackend = Backend.CPU())
            } else {
                EngineConfig(modelPath = path, backend = Backend.GPU())
            }
            val snap = BenchmarkLogger.snapshot(context.applicationContext)
            val t0 = System.nanoTime()
            engine = Engine(config).also { it.initialize() }
            val coldStartMs = (System.nanoTime() - t0) / 1_000_000L
            Log.d(TAG, "Engine ready")
            BenchmarkLogger.log(
                context.applicationContext,
                operation = "initialize",
                model = File(path).name,
                before = snap,
                coldStartMs = coldStartMs,
            )
        }
    }

    suspend fun release() = withContext(Dispatchers.IO) {
        initMutex.withLock {
            engine?.close()
            engine = null
            Log.d(TAG, "Engine released")
        }
    }

    // ── Inference ──────────────────────────────────────────────────────────

    fun transcribeAudio(audioBytes: ByteArray): Flow<String> = flow {
        val eng = requireNotNull(engine) { "Engine not initialized" }
        val ctx = requireNotNull(appContext) { "No context" }
        check(AiPreferences.getSelectedModel(ctx).supportsAudio) {
            "The selected model does not support audio transcription. Switch to Gemma 4 E2B to use voice features."
        }
        val systemPrompt = AiPreferences.getPrompt(ctx, Prompt.TRANSCRIBE)
        val userPrompt   = "Transcribe this audio exactly as spoken."

        logRequest("transcribeAudio", systemPrompt, "[${audioBytes.size} bytes audio] + \"$userPrompt\"")

        val snap = BenchmarkLogger.snapshot(ctx)
        var ttftMs = 0L
        val t0 = System.nanoTime()
        var tokenCount = 0

        val sb = StringBuilder()
        eng.createConversation(ConversationConfig(systemInstruction = Contents.of(systemPrompt))).use { conv ->
            conv.sendMessageAsync(
                Message.user(Contents.of(Content.AudioBytes(audioBytes), Content.Text(userPrompt)))
            )
                .catch { e -> Log.e(TAG, "transcribeAudio stream error", e) }
                .collect { msg ->
                    val chunk = msg.textContent()
                    if (ttftMs == 0L && chunk.isNotEmpty()) ttftMs = (System.nanoTime() - t0) / 1_000_000L
                    tokenCount += chunk.length  // approximate: chars ≈ tokens for Latin text
                    sb.append(chunk)
                    Log.v(TAG, "transcribeAudio ← chunk(${chunk.length}): ${chunk.take(120)}")
                    emit(chunk)
                }
        }
        logResponse("transcribeAudio", sb.toString())
        BenchmarkLogger.log(ctx, "transcribeAudio", AiPreferences.getSelectedFilename(ctx),
            snap, tokenCount, ttftMs, inputChars = audioBytes.size)
    }.flowOn(Dispatchers.IO)

    fun extractCalendarEvents(transcript: String): Flow<String> = flow {
        val eng = requireNotNull(engine) { "Engine not initialized" }
        val ctx = requireNotNull(appContext) { "No context" }
        val today = java.time.LocalDate.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
        val systemPrompt = AiPreferences.getPrompt(ctx, Prompt.CALENDAR)
        val userPrompt = """
            Today's date is $today.
            From the transcript below, extract every event, appointment, meeting, reminder, or deadline.
            Output each event as a VEVENT block in EXACTLY this format — no markdown, no extra text:

            BEGIN:VEVENT
            DTSTART:20251129T090000
            DTEND:20251129T100000
            SUMMARY:Example meeting
            DESCRIPTION:Optional detail
            END:VEVENT

            Rules:
            - DTSTART and DTEND must use compact format YYYYMMDDTHHmmss (no dashes or colons).
            - Use 1-hour duration when end time is not mentioned.
            - Do NOT wrap output in code fences or markdown.
            - If no events are found, output exactly: NO_EVENTS

            Transcript:
            $transcript

            Output only the VEVENT blocks, nothing else.
        """.trimIndent()

        logRequest("extractCalendarEvents", systemPrompt, userPrompt)

        val snap = BenchmarkLogger.snapshot(ctx)
        var ttftMs = 0L
        val t0 = System.nanoTime()
        var tokenCount = 0

        val sb = StringBuilder()
        eng.createConversation(ConversationConfig(systemInstruction = Contents.of(systemPrompt))).use { conv ->
            conv.sendMessageAsync(userPrompt)
                .catch { e -> Log.e(TAG, "extractCalendarEvents stream error", e) }
                .collect { msg ->
                    val chunk = msg.textContent()
                    if (ttftMs == 0L && chunk.isNotEmpty()) ttftMs = (System.nanoTime() - t0) / 1_000_000L
                    tokenCount += chunk.length
                    sb.append(chunk)
                    Log.v(TAG, "extractCalendarEvents ← chunk(${chunk.length}): ${chunk.take(120)}")
                    emit(chunk)
                }
        }
        logResponse("extractCalendarEvents", sb.toString())
        BenchmarkLogger.log(ctx, "extractCalendarEvents", AiPreferences.getSelectedFilename(ctx),
            snap, tokenCount, ttftMs, inputChars = userPrompt.length)
    }.flowOn(Dispatchers.IO)

    fun detectMood(text: String): Flow<String> = flow {
        val eng = requireNotNull(engine) { "Engine not initialized" }
        val ctx = requireNotNull(appContext) { "No context" }
        val systemPrompt = AiPreferences.getPrompt(ctx, Prompt.MOOD)
        val userPrompt   = "Analyze the emotional tone of this journal entry and respond with exactly one word — the mood label:\n\n$text"

        logRequest("detectMood", systemPrompt, userPrompt)

        val snap = BenchmarkLogger.snapshot(ctx)
        var ttftMs = 0L
        val t0 = System.nanoTime()
        var tokenCount = 0

        val sb = StringBuilder()
        eng.createConversation(ConversationConfig(systemInstruction = Contents.of(systemPrompt))).use { conv ->
            conv.sendMessageAsync(userPrompt)
                .catch { e -> Log.e(TAG, "detectMood stream error", e) }
                .collect { msg ->
                    val chunk = msg.textContent()
                    if (ttftMs == 0L && chunk.isNotEmpty()) ttftMs = (System.nanoTime() - t0) / 1_000_000L
                    tokenCount += chunk.length
                    sb.append(chunk)
                    Log.v(TAG, "detectMood ← chunk(${chunk.length}): ${chunk.take(120)}")
                    emit(chunk)
                }
        }
        logResponse("detectMood", sb.toString())
        BenchmarkLogger.log(ctx, "detectMood", AiPreferences.getSelectedFilename(ctx),
            snap, tokenCount, ttftMs, inputChars = userPrompt.length)
    }.flowOn(Dispatchers.IO)

    fun summarizeWeek(combinedEntries: String): Flow<String> = flow {
        val eng = requireNotNull(engine) { "Engine not initialized" }
        val ctx = requireNotNull(appContext) { "No context" }
        val systemPrompt = AiPreferences.getPrompt(ctx, Prompt.RECAP)
        val userPrompt   = "Here are this week's journal entries. Write a weekly recap with key themes, emotional patterns, and any notable moments:\n\n$combinedEntries"

        logRequest("summarizeWeek", systemPrompt, userPrompt)

        val snap = BenchmarkLogger.snapshot(ctx)
        var ttftMs = 0L
        val t0 = System.nanoTime()
        var tokenCount = 0

        val sb = StringBuilder()
        eng.createConversation(ConversationConfig(systemInstruction = Contents.of(systemPrompt))).use { conv ->
            conv.sendMessageAsync(userPrompt)
                .catch { e -> Log.e(TAG, "summarizeWeek stream error", e) }
                .collect { msg ->
                    val chunk = msg.textContent()
                    if (ttftMs == 0L && chunk.isNotEmpty()) ttftMs = (System.nanoTime() - t0) / 1_000_000L
                    tokenCount += chunk.length
                    sb.append(chunk)
                    Log.v(TAG, "summarizeWeek ← chunk(${chunk.length}): ${chunk.take(120)}")
                    emit(chunk)
                }
        }
        logResponse("summarizeWeek", sb.toString())
        BenchmarkLogger.log(ctx, "summarizeWeek", AiPreferences.getSelectedFilename(ctx),
            snap, tokenCount, ttftMs, inputChars = userPrompt.length)
    }.flowOn(Dispatchers.IO)

    fun generate(systemPrompt: String, userPrompt: String): Flow<String> = flow {
        val eng = requireNotNull(engine) { "Engine not initialized" }
        logRequest("generate", systemPrompt, userPrompt)

        val sb = StringBuilder()
        eng.createConversation(ConversationConfig(systemInstruction = Contents.of(systemPrompt))).use { conv ->
            conv.sendMessageAsync(userPrompt)
                .catch { e -> Log.e(TAG, "generate stream error", e) }
                .collect { msg ->
                    val chunk = msg.textContent()
                    sb.append(chunk)
                    Log.v(TAG, "generate ← chunk(${chunk.length}): ${chunk.take(120)}")
                    emit(chunk)
                }
        }
        logResponse("generate", sb.toString())
    }.flowOn(Dispatchers.IO)

    // ── Logging ────────────────────────────────────────────────────────────

    private fun logRequest(fn: String, system: String, user: String) {
        Log.d(TAG, """
            |════════ $fn → REQUEST ════════
            |[SYSTEM] $system
            |[USER  ] ${user.take(500)}${if (user.length > 500) "… (+${user.length - 500} chars)" else ""}
            |══════════════════════════════""".trimMargin())
    }

    private fun logResponse(fn: String, full: String) {
        Log.d(TAG, """
            |════════ $fn ← RESPONSE ═══════
            |${full.take(800)}${if (full.length > 800) "… (+${full.length - 800} chars)" else ""}
            |══════════════════════════════""".trimMargin())
    }

    private fun Message.textContent(): String =
        contents.contents
            .filterIsInstance<Content.Text>()
            .joinToString("") { it.text }
}
