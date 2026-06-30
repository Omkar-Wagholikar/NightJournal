package com.example.nightjournal.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.switchMap
import androidx.lifecycle.viewModelScope
import com.example.nightjournal.data.JournalEntry
import com.example.nightjournal.data.JournalRepository
import com.example.nightjournal.utils.DateUtils
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = JournalRepository(application)

    val recentEntries: LiveData<List<JournalEntry>> = repository.recentEntries
    val allEntries: LiveData<List<JournalEntry>> = repository.allEntries

    private val _searchQuery = MutableLiveData("")
    val searchQuery: LiveData<String> = _searchQuery

    val searchResults: LiveData<List<JournalEntry>> = _searchQuery.switchMap { query ->
        if (query.isBlank()) allEntries else repository.searchEntries(query)
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    private val _currentMonth = MutableLiveData(YearMonth.now())
    val currentMonth: LiveData<YearMonth> = _currentMonth

    private val _moodMap = MutableLiveData<Map<String, String>>(emptyMap())
    val moodMap: LiveData<Map<String, String>> = _moodMap

    private val _todayEntry = MutableLiveData<JournalEntry?>(null)
    val todayEntry: LiveData<JournalEntry?> = _todayEntry

    val todayDayOfWeek: String = LocalDate.now()
        .format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())).uppercase()

    val todayDateLabel: String = LocalDate.now()
        .format(DateTimeFormatter.ofPattern("MMMM d", Locale.getDefault()))

    private val entriesObserver = Observer<List<JournalEntry>> {
        loadMoodMapForCurrentMonth()
        loadTodayEntry()
    }

    init {
        allEntries.observeForever(entriesObserver)
        loadTodayEntry()
    }

    override fun onCleared() {
        super.onCleared()
        allEntries.removeObserver(entriesObserver)
    }

    fun goToPrevMonth() {
        _currentMonth.value = _currentMonth.value?.minusMonths(1)
        loadMoodMapForCurrentMonth()
    }

    fun goToNextMonth() {
        _currentMonth.value = _currentMonth.value?.plusMonths(1)
        loadMoodMapForCurrentMonth()
    }

    // ── Day tile navigation ──────────────────────────────────────────────────

    sealed class DayNavEvent {
        data class OpenExisting(val entryId: Long) : DayNavEvent()
        data class CreateNew(val date: String) : DayNavEvent()
    }

    private val _dayNavEvent = MutableLiveData<DayNavEvent?>()
    val dayNavEvent: LiveData<DayNavEvent?> = _dayNavEvent

    fun openDayEntry(date: LocalDate) {
        viewModelScope.launch {
            val entry = repository.getEntryForDate(date.toString())
            _dayNavEvent.postValue(
                if (entry != null) DayNavEvent.OpenExisting(entry.id)
                else DayNavEvent.CreateNew(date.toString())
            )
        }
    }

    fun onDayNavHandled() { _dayNavEvent.value = null }

    fun deleteEntry(entry: JournalEntry) {
        viewModelScope.launch { repository.delete(entry) }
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

    // ────────────────────────────────────────────────────────────────────────

    private fun loadTodayEntry() {
        viewModelScope.launch {
            _todayEntry.postValue(repository.getEntryForDate(LocalDate.now().toString()))
        }
    }

    private fun loadMoodMapForCurrentMonth() {
        val month = _currentMonth.value ?: return
        viewModelScope.launch {
            val start = month.atDay(1).toString()
            val end = month.atEndOfMonth().toString()
            _moodMap.postValue(repository.parseMoodMapForMonth(start, end))
        }
    }
}
