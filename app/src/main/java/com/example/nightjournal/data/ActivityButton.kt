package com.example.nightjournal.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "activity_buttons")
data class ActivityButton(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val emoji: String = "",
    val color: String = "#6366F1",
    val sortOrder: Int = 0
) {
    /** The hashtag key inserted into entry content, e.g. "#morning_run" */
    fun hashtagKey(): String = "#${label.lowercase().replace(" ", "_").replace("-", "_")}"

    /** Display label shown on the pill button */
    fun displayLabel(): String = if (emoji.isNotBlank()) "$emoji $label" else label
}
