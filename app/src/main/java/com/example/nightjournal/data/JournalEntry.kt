package com.example.nightjournal.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Mood enum with associated display properties.
 */
enum class Mood(
    val label: String,
    val emoji: String,
    val colorRes: Int,    // text/dot color resource
    val bgColorRes: Int   // badge background color resource
) {
    JOYFUL("rad",  "✦", android.R.color.transparent, android.R.color.transparent),
    GOOD("good",   "✦", android.R.color.transparent, android.R.color.transparent),
    OKAY("meh",    "✦", android.R.color.transparent, android.R.color.transparent),
    CALM("bad",    "✦", android.R.color.transparent, android.R.color.transparent),
    LOW("awful",   "✦", android.R.color.transparent, android.R.color.transparent);

    companion object {
        fun fromLabel(label: String): Mood =
            entries.firstOrNull { it.label == label } ?: OKAY
    }
}

/**
 * Room entity for a journal entry.
 */
@Entity(tableName = "journal_entries")
data class JournalEntry(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val content: String,
    val mood: String,           // Mood.name
    val tags: String,           // comma-separated
    val date: String,           // ISO-8601 LocalDate string: "2026-04-24"
    val createdAt: String,      // ISO-8601 LocalDateTime: "2026-04-24T22:14:00"
    val voiceNotePath: String? = null,  // absolute path to an attached .m4a recording
    val transcribedText: String? = null // AI-generated transcription of the voice note
) {
    fun parseMood(): Mood = Mood.fromLabel(mood).let {
        runCatching { Mood.valueOf(mood) }.getOrDefault(Mood.OKAY)
    }

    fun getTagList(): List<String> =
        if (tags.isBlank()) emptyList()
        else tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun getLocalDate(): LocalDate = LocalDate.parse(date)
}
