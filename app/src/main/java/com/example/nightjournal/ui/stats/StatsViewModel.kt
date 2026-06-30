package com.example.nightjournal.ui.stats

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.nightjournal.data.ActivityButton
import com.example.nightjournal.data.JournalRepository
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

class StatsViewModel(application: Application) : AndroidViewModel(application) {

    enum class Period { WEEK, MONTH, YEAR }

    private val repository = JournalRepository(application)

    val allButtons: LiveData<List<ActivityButton>> = repository.allButtons

    private val _selectedButton = MutableLiveData<ActivityButton?>(null)
    val selectedButton: LiveData<ActivityButton?> = _selectedButton

    private val _period = MutableLiveData(Period.MONTH)
    val period: LiveData<Period> = _period

    private val _displayMonth = MutableLiveData(YearMonth.now())
    val displayMonth: LiveData<YearMonth> = _displayMonth

    /** Dates (yyyy-MM-dd) where the selected button's hashtag appears in an entry. */
    private val _activeDates = MutableLiveData<Set<String>>(emptySet())
    val activeDates: LiveData<Set<String>> = _activeDates

    /** Count of unique days in the selected period where the hashtag appears. */
    private val _periodCount = MutableLiveData(0)
    val periodCount: LiveData<Int> = _periodCount

    fun selectButton(button: ActivityButton) {
        _selectedButton.value = button
        refresh()
    }

    fun setPeriod(p: Period) {
        _period.value = p
        refresh()
    }

    fun prevMonth() {
        _displayMonth.value = _displayMonth.value?.minusMonths(1)
        refreshCalendar()
    }

    fun nextMonth() {
        _displayMonth.value = _displayMonth.value?.plusMonths(1)
        refreshCalendar()
    }

    private fun refresh() {
        refreshCalendar()
        refreshPeriodCount()
    }

    private fun refreshCalendar() {
        val btn = _selectedButton.value ?: run {
            _activeDates.value = emptySet()
            return
        }
        val month = _displayMonth.value ?: YearMonth.now()
        val start = month.atDay(1).toString()
        val end = month.atEndOfMonth().toString()

        viewModelScope.launch {
            val dates = repository.getDatesWithHashtag(btn.hashtagKey(), start, end)
            _activeDates.postValue(dates)
        }
    }

    private fun refreshPeriodCount() {
        val btn = _selectedButton.value ?: run {
            _periodCount.value = 0
            return
        }
        val today = LocalDate.now()
        val (start, end) = when (_period.value ?: Period.MONTH) {
            Period.WEEK  -> today.minusDays(6).toString() to today.toString()
            Period.MONTH -> today.withDayOfMonth(1).toString() to today.toString()
            Period.YEAR  -> today.withDayOfYear(1).toString() to today.toString()
        }

        viewModelScope.launch {
            val dates = repository.getDatesWithHashtag(btn.hashtagKey(), start, end)
            _periodCount.postValue(dates.size)
        }
    }
}
