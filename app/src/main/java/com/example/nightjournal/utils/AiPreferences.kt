package com.example.nightjournal.utils

import android.content.Context

object AiPreferences {

    private const val PREFS = "ai_prefs"
    private const val KEY_MODEL = "selected_model"

    // ── Model catalogue ────────────────────────────────────────────────────

    data class ModelDef(
        val displayName: String,
        val filename: String,
        val sizeLabel: String,
        val ramLabel: String,
        val badge: String,
        val downloadUrl: String? = null,
        val hfTokenUrl: String? = null,
        val supportsAudio: Boolean = true
    )

    private const val HF_BASE = "https://huggingface.co"

    val MODELS = listOf(
        ModelDef(
            "Gemma 3 1B", "gemma3-1b-it-int4.litertlm", "0.5 GB", "2 GB", "FASTEST",
            hfTokenUrl = "$HF_BASE/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.litertlm",
            supportsAudio = false
        ),
        ModelDef(
            "Gemma 3n E2B", "gemma-3n-e2b-it.litertlm", "1.0 GB", "2 GB", "EFFICIENT",
            supportsAudio = false
        ),
        ModelDef(
            "Gemma 4 E2B", "gemma-4-E2B-it.litertlm", "2.5 GB", "4 GB", "DEFAULT",
            downloadUrl = "$HF_BASE/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            hfTokenUrl  = "$HF_BASE/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
        ),
        ModelDef(
            "Gemma 3 4B", "gemma-3-4b-it.litertlm", "2.5 GB", "6 GB", "QUALITY"
        ),
    )

    const val DEFAULT_MODEL_FILENAME = "gemma-4-E2B-it.litertlm"

    fun getSelectedFilename(context: Context): String =
        prefs(context).getString(KEY_MODEL, DEFAULT_MODEL_FILENAME) ?: DEFAULT_MODEL_FILENAME

    fun setSelectedFilename(context: Context, filename: String) =
        prefs(context).edit().putString(KEY_MODEL, filename).apply()

    fun getSelectedModel(context: Context): ModelDef =
        MODELS.find { it.filename == getSelectedFilename(context) }
            ?: MODELS.first { it.filename == DEFAULT_MODEL_FILENAME }

    // ── Prompt catalogue ───────────────────────────────────────────────────

    enum class Prompt(val key: String, val label: String, val default: String) {
        MOOD(
            "prompt_mood",
            "Mood Detection",
            "You are an emotion analyzer. Given a journal entry, output exactly one mood label from this list: joyful, good, okay, calm, low. Output only the label, nothing else."
        ),
        RECAP(
            "prompt_recap",
            "Weekly Recap",
            "You are a thoughtful journaling assistant. Summarize journal entries into concise insights about patterns, recurring themes, and emotional trends. Be warm, reflective, and honest. Keep it under 200 words."
        ),
        TRANSCRIBE(
            "prompt_transcribe",
            "Transcription",
            "You are an accurate transcription assistant. Output only the spoken words, no commentary."
        ),
        CALENDAR(
            "prompt_calendar",
            "Calendar Events",
            "You are a calendar assistant. Extract events from text and output iCalendar VEVENT blocks only."
        );
    }

    fun getPrompt(context: Context, p: Prompt): String =
        prefs(context).getString(p.key, p.default) ?: p.default

    fun setPrompt(context: Context, p: Prompt, value: String) =
        prefs(context).edit().putString(p.key, value.trim().ifEmpty { p.default }).apply()

    fun resetPrompt(context: Context, p: Prompt) =
        prefs(context).edit().remove(p.key).apply()

    // ── HuggingFace token ──────────────────────────────────────────────────

    private const val KEY_HF_TOKEN = "hf_token"

    fun getHfToken(context: Context): String? =
        prefs(context).getString(KEY_HF_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun setHfToken(context: Context, token: String) =
        prefs(context).edit().putString(KEY_HF_TOKEN, token.trim()).apply()

    fun clearHfToken(context: Context) =
        prefs(context).edit().remove(KEY_HF_TOKEN).apply()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
