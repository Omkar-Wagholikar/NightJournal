package com.example.nightjournal.ui.recap

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.nightjournal.ai.GemmaEngine
import com.example.nightjournal.data.JournalRepository
import com.example.nightjournal.data.Mood
import com.example.nightjournal.utils.MoodUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

class WeeklyRecapViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = JournalRepository(application)

    enum class RecapState { IDLE, LOADING, DONE, NO_ENTRIES, ERROR }

    private val _state = MutableLiveData(RecapState.IDLE)
    val state: LiveData<RecapState> = _state

    private val _recap = MutableLiveData("")
    val recap: LiveData<String> = _recap

    private val _weekLabel = MutableLiveData("")
    val weekLabel: LiveData<String> = _weekLabel

    // ── Calendar month navigation ─────────────────────────────────────────────

    private val _calendarMonth = MutableLiveData(YearMonth.now())
    val calendarMonth: LiveData<YearMonth> = _calendarMonth

    val calendarMonthLabel: String
        get() {
            val m = _calendarMonth.value ?: YearMonth.now()
            return m.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())).uppercase()
        }

    // ── Week selection ────────────────────────────────────────────────────────

    private val today = LocalDate.now()

    private val _selectedWeekStart = MutableLiveData(
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    )
    val selectedWeekStart: LiveData<LocalDate> = _selectedWeekStart

    // ── Mood map for calendar dots ────────────────────────────────────────────

    private val _moodMap = MutableLiveData<Map<String, String>>(emptyMap())
    val moodMap: LiveData<Map<String, String>> = _moodMap

    // ── Mood stats for the insights card ──────────────────────────────────────

    data class MoodStats(
        val rangeLabel: String,
        val entryCount: Int,
        val avgValue: Double?,
        val stabilityScore: Int?,    // 0..100, null when fewer than 2 entries
        val stabilityCategory: String?,
        val counts: Map<Mood, Int>
    )

    private val _weekStats = MutableLiveData<MoodStats?>(null)
    val weekStats: LiveData<MoodStats?> = _weekStats

    private val _monthStats = MutableLiveData<MoodStats?>(null)
    val monthStats: LiveData<MoodStats?> = _monthStats

    init {
        loadMoodMap()
        loadWeekStats()
        // Recap is now manual — user must tap REGENERATE (or pick a different week)
        // to kick off generation. This avoids spinning up the LLM on every page load.
        updateWeekLabel()
    }

    private fun updateWeekLabel() {
        val weekStart = _selectedWeekStart.value ?: return
        val weekEnd = weekStart.plusDays(6)
        val fmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
        _weekLabel.value = "${fmt.format(weekStart)} – ${fmt.format(weekEnd)}"
    }

    // ── Navigation ────────────────────────────────────────────────────────────

    fun prevMonth() {
        _calendarMonth.value = _calendarMonth.value?.minusMonths(1)
        loadMoodMap()
    }

    fun nextMonth() {
        _calendarMonth.value = _calendarMonth.value?.plusMonths(1)
        loadMoodMap()
    }

    fun selectWeek(weekStart: LocalDate) {
        if (_selectedWeekStart.value == weekStart) return
        _selectedWeekStart.value = weekStart
        // Cancel any in-flight recap for the previous week so chunks don't keep
        // appending to a different week, then clear the panel and update the label.
        recapJob?.cancel()
        recapJob = null
        _recap.value = ""
        _state.value = RecapState.IDLE
        updateWeekLabel()
        loadWeekStats()
    }

    private fun loadMoodMap() {
        val month = _calendarMonth.value ?: return
        val titleCaseLabel = month.format(
            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
        )
        viewModelScope.launch {
            val start = month.atDay(1).toString()
            val end = month.atEndOfMonth().toString()
            val map = repository.parseMoodMapForMonth(start, end)
            _moodMap.postValue(map)
            _monthStats.postValue(computeStats(map, titleCaseLabel))
        }
    }

    private fun loadWeekStats() {
        val weekStart = _selectedWeekStart.value ?: return
        val weekEnd = weekStart.plusDays(6)
        val fmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
        val label = "${fmt.format(weekStart)} – ${fmt.format(weekEnd)}"
        viewModelScope.launch {
            val map = repository.parseMoodMapForMonth(weekStart.toString(), weekEnd.toString())
            _weekStats.postValue(computeStats(map, label))
        }
    }

    private fun computeStats(map: Map<String, String>, rangeLabel: String): MoodStats {
        if (map.isEmpty()) {
            return MoodStats(rangeLabel, 0, null, null, null, emptyMap())
        }
        val moods = map.values.map { MoodUtils.fromName(it) }
        val values = moods.map { moodValue(it).toDouble() }
        val avg = values.average()

        val stabilityScore: Int?
        val stabilityCategory: String?
        if (values.size >= 2) {
            val variance = values.map { (it - avg) * (it - avg) }.average()
            val sd = sqrt(variance).coerceIn(0.0, 10.0)
            val score = (100.0 * (1.0 - sd / 10.0)).roundToInt().coerceIn(0, 100)
            stabilityScore = score
            stabilityCategory = stabilityLabel(score)
        } else {
            stabilityScore = null
            stabilityCategory = null
        }

        val counts = moods.groupingBy { it }.eachCount()
        return MoodStats(rangeLabel, moods.size, avg, stabilityScore, stabilityCategory, counts)
    }

    private fun moodValue(m: Mood): Int = when (m) {
        Mood.JOYFUL -> 10
        Mood.GOOD   -> 3
        Mood.OKAY   -> 0
        Mood.CALM   -> -3
        Mood.LOW    -> -10
    }

    private fun stabilityLabel(score: Int): String = when {
        score >= 90 -> "Very stable"
        score >= 70 -> "Stable"
        score >= 50 -> "Moderate"
        score >= 30 -> "Variable"
        else        -> "Highly variable"
    }

    // Returns the Monday that starts each week visible in the given month view.
    fun weeksForMonth(month: YearMonth): List<LocalDate> {
        val lastDay = month.atEndOfMonth()
        var weekStart = month.atDay(1)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val result = mutableListOf<LocalDate>()
        while (!weekStart.isAfter(lastDay)) {
            result.add(weekStart)
            weekStart = weekStart.plusWeeks(1)
        }
        return result
    }

    // ── Recap generation ──────────────────────────────────────────────────────

    // Active recap coroutine. When the user picks a different week we need to
    // cancel-and-join this before launching a new one — otherwise the previous
    // GemmaEngine.summarizeWeek collect is still holding the single LiteRT-LM
    // conversation session and createConversation() in the new run throws
    // FAILED_PRECONDITION ("A session already exists").
    private var recapJob: Job? = null

    fun generateRecap() {
        val weekStart = _selectedWeekStart.value ?: return
        val weekEnd = weekStart.plusDays(6)

        val fmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
        _weekLabel.value = "${fmt.format(weekStart)} – ${fmt.format(weekEnd)}"

        val previous = recapJob
        recapJob = viewModelScope.launch {
            try {
                // Wait for the prior recap to fully unwind. The `.use { conv -> ... }`
                // in GemmaEngine.summarizeWeek closes the conversation in its finally
                // block, which is what releases the LiteRT-LM session.
                previous?.cancelAndJoin()

                _recap.postValue("")
                _state.postValue(RecapState.LOADING)

                val entries = repository.getEntriesForDateRange(
                    weekStart.toString(), weekEnd.toString()
                )
                if (entries.isEmpty()) {
                    _state.postValue(RecapState.NO_ENTRIES)
                    return@launch
                }

                val combined = entries.joinToString("\n\n---\n\n") { entry ->
                    buildString {
                        append("Date: ${entry.date}\n")
                        if (entry.title.isNotBlank()) append("Title: ${entry.title}\n")
                        append(entry.content)
                        if (!entry.transcribedText.isNullOrBlank()) {
                            append("\n[Voice note: ${entry.transcribedText}]")
                        }
                    }
                }

                GemmaEngine.initialize(getApplication())

                val sb = StringBuilder()
                GemmaEngine.summarizeWeek(combined).collect { chunk ->
                    sb.append(chunk)
                    _recap.postValue(sb.toString())
                }
                _state.postValue(RecapState.DONE)
            } catch (e: CancellationException) {
                // Expected when the user picks another week mid-stream — don't surface.
                throw e
            } catch (e: Exception) {
                Log.e("WeeklyRecap", "Recap failed", e)
                _state.postValue(RecapState.ERROR)
            }
        }
    }
}
