package com.example.nightjournal.data

import androidx.lifecycle.LiveData
import androidx.room.*
import androidx.room.Dao

@Dao
interface JournalDao {

    // ── Journal Entries ──────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: JournalEntry): Long

    @Update
    suspend fun updateEntry(entry: JournalEntry)

    @Delete
    suspend fun deleteEntry(entry: JournalEntry)

    @Query("SELECT * FROM journal_entries ORDER BY createdAt DESC")
    fun getAllEntries(): LiveData<List<JournalEntry>>

    @Query("SELECT * FROM journal_entries ORDER BY createdAt DESC LIMIT 10")
    fun getRecentEntries(): LiveData<List<JournalEntry>>

    @Query("SELECT * FROM journal_entries WHERE date = :date LIMIT 1")
    suspend fun getEntryForDate(date: String): JournalEntry?

    @Query("SELECT date, mood FROM journal_entries WHERE date BETWEEN :startDate AND :endDate")
    suspend fun parseMoodMapForMonth(startDate: String, endDate: String): List<DateMoodPair>

    @Query("SELECT * FROM journal_entries WHERE id = :id")
    suspend fun getEntryById(id: Long): JournalEntry?

    @Query("SELECT date FROM journal_entries")
    suspend fun getAllDates(): List<String>

    @Query("SELECT * FROM journal_entries WHERE date BETWEEN :startDate AND :endDate ORDER BY date ASC")
    suspend fun getEntriesForDateRange(startDate: String, endDate: String): List<JournalEntry>

    @Query("SELECT * FROM journal_entries WHERE date = :date LIMIT 1")
    fun getEntryForDateLive(date: String): LiveData<JournalEntry?>

    @Query("""
        SELECT * FROM journal_entries
        WHERE title          LIKE '%' || :query || '%'
           OR content        LIKE '%' || :query || '%'
           OR tags           LIKE '%' || :query || '%'
           OR transcribedText LIKE '%' || :query || '%'
        ORDER BY createdAt DESC
    """)
    fun searchEntries(query: String): LiveData<List<JournalEntry>>

    @Query("""
        SELECT DISTINCT date FROM journal_entries
        WHERE content LIKE '%' || :hashtag || '%'
          AND date BETWEEN :startDate AND :endDate
        ORDER BY date ASC
    """)
    suspend fun getDatesWithHashtag(hashtag: String, startDate: String, endDate: String): List<String>

    // ── Activity Buttons ─────────────────────────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertButton(button: ActivityButton): Long

    @Update
    suspend fun updateButton(button: ActivityButton)

    @Delete
    suspend fun deleteButton(button: ActivityButton)

    @Query("SELECT * FROM activity_buttons ORDER BY sortOrder ASC, id ASC")
    fun getAllButtons(): LiveData<List<ActivityButton>>
}

/** Lightweight projection used for calendar mood coloring. */
data class DateMoodPair(
    val date: String,
    val mood: String
)
