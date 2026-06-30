package com.example.nightjournal.utils

import android.content.Context
import android.graphics.Color
import androidx.core.content.ContextCompat
import com.example.nightjournal.R
import com.example.nightjournal.data.Mood

object MoodUtils {

    data class MoodStyle(
        val dotColor: Int,
        val bgColor: Int,
        val label: String
    )

    fun getStyle(context: Context, mood: Mood): MoodStyle {
        val (dotRes, bgRes) = when (mood) {
            Mood.JOYFUL -> R.color.mood_joyful to R.color.mood_joyful_bg
            Mood.GOOD   -> R.color.mood_good   to R.color.mood_good_bg
            Mood.OKAY   -> R.color.mood_okay   to R.color.mood_okay_bg
            Mood.CALM   -> R.color.mood_calm   to R.color.mood_calm_bg
            Mood.LOW    -> R.color.mood_low    to R.color.mood_low_bg
        }
        return MoodStyle(
            dotColor = ContextCompat.getColor(context, dotRes),
            bgColor  = ContextCompat.getColor(context, bgRes),
            label    = mood.label
        )
    }

    fun fromName(name: String): Mood =
        runCatching { Mood.valueOf(name.uppercase()) }.getOrDefault(Mood.OKAY)

    /** Returns all moods in display order. */
    fun allMoods() = listOf(Mood.JOYFUL, Mood.GOOD, Mood.OKAY, Mood.CALM, Mood.LOW)
}
