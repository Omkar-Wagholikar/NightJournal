package com.example.nightjournal.ui.profile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.nightjournal.data.ActivityButton
import com.example.nightjournal.data.BenchmarkRun
import com.example.nightjournal.data.JournalEntry
import com.example.nightjournal.data.JournalRepository
import com.example.nightjournal.utils.BenchmarkCsvExporter
import com.example.nightjournal.utils.CsvManager
import kotlinx.coroutines.launch

class ProfileViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = JournalRepository(application)

    val allEntries: LiveData<List<JournalEntry>> = repository.allEntries
    val allButtons: LiveData<List<ActivityButton>> = repository.allButtons
    val benchmarkRunCount: LiveData<Int> = repository.getBenchmarkRunCount()

    private val _importResult = MutableLiveData<Int>()
    val importResult: LiveData<Int> = _importResult

    private val _benchmarkExport = MutableLiveData<String?>()
    val benchmarkExport: LiveData<String?> = _benchmarkExport

    fun exportBenchmarkCsv() {
        viewModelScope.launch {
            val runs = repository.getAllBenchmarkRuns()
            _benchmarkExport.postValue(BenchmarkCsvExporter.export(runs))
        }
    }

    fun importCsv(csvText: String) {
        viewModelScope.launch {
            val existingDates = repository.getAllDates()
            val newEntries = CsvManager.parse(csvText, existingDates)
            newEntries.forEach { repository.insert(it) }
            _importResult.postValue(newEntries.size)
        }
    }

    fun insertButton(button: ActivityButton) {
        viewModelScope.launch { repository.insertButton(button) }
    }

    fun updateButton(button: ActivityButton) {
        viewModelScope.launch { repository.updateButton(button) }
    }

    fun deleteButton(button: ActivityButton) {
        viewModelScope.launch { repository.deleteButton(button) }
    }
}
