package com.example.nightjournal.data

import android.content.Context
import androidx.lifecycle.LiveData

class JournalRepository(context: Context) {

    private val dao = JournalDatabase.getInstance(context).journalDao()
    private val benchmarkDao = JournalDatabase.getInstance(context).benchmarkDao()

    // ── Entries ──────────────────────────────────────────────────────────────

    val allEntries: LiveData<List<JournalEntry>> = dao.getAllEntries()
    val recentEntries: LiveData<List<JournalEntry>> = dao.getRecentEntries()

    suspend fun insert(entry: JournalEntry): Long = dao.insertEntry(entry)
    suspend fun update(entry: JournalEntry) = dao.updateEntry(entry)
    suspend fun delete(entry: JournalEntry) = dao.deleteEntry(entry)
    suspend fun getEntryById(id: Long) = dao.getEntryById(id)
    suspend fun getEntryForDate(date: String) = dao.getEntryForDate(date)
    suspend fun getAllDates(): Set<String> = dao.getAllDates().toSet()
    fun searchEntries(query: String) = dao.searchEntries(query)

    suspend fun parseMoodMapForMonth(
        startDate: String,
        endDate: String
    ): Map<String, String> =
        dao.parseMoodMapForMonth(startDate, endDate).associate { it.date to it.mood }

    suspend fun getEntriesForDateRange(startDate: String, endDate: String): List<JournalEntry> =
        dao.getEntriesForDateRange(startDate, endDate)

    fun getEntryForDateLive(date: String) = dao.getEntryForDateLive(date)

    suspend fun getDatesWithHashtag(
        hashtag: String,
        startDate: String,
        endDate: String
    ): Set<String> = dao.getDatesWithHashtag(hashtag, startDate, endDate).toSet()

    // ── Benchmark Runs ───────────────────────────────────────────────────────

    suspend fun insertBenchmarkRun(run: BenchmarkRun) = benchmarkDao.insert(run)
    fun getBenchmarkRunCount(): LiveData<Int> = benchmarkDao.getRunCount()
    suspend fun getAllBenchmarkRuns(): List<BenchmarkRun> = benchmarkDao.getAllRunsOnce()

    // ── Activity Buttons ─────────────────────────────────────────────────────

    val allButtons: LiveData<List<ActivityButton>> = dao.getAllButtons()

    suspend fun insertButton(button: ActivityButton): Long = dao.insertButton(button)
    suspend fun updateButton(button: ActivityButton) = dao.updateButton(button)
    suspend fun deleteButton(button: ActivityButton) = dao.deleteButton(button)
}
