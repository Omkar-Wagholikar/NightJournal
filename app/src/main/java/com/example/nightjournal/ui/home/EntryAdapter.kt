package com.example.nightjournal.ui.home

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.nightjournal.databinding.ItemJournalEntryBinding
import com.google.android.material.chip.Chip
import com.example.nightjournal.R
import com.example.nightjournal.data.JournalEntry
import com.example.nightjournal.utils.DateUtils
import com.example.nightjournal.utils.MoodUtils
import com.example.nightjournal.utils.htmlToText

class EntryAdapter(
    private val onEntryClick: (JournalEntry) -> Unit
) : ListAdapter<JournalEntry, EntryAdapter.EntryViewHolder>(DiffCallback()) {

    inner class EntryViewHolder(
        private val binding: ItemJournalEntryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: JournalEntry) {
            val context = binding.root.context
            val mood = MoodUtils.fromName(entry.mood)
            val style = MoodUtils.getStyle(context, mood)

            // Mood badge
            binding.tvMoodBadge.text = "✦"
            binding.tvMoodBadge.setTextColor(style.dotColor)
            binding.tvMoodBadge.setBackgroundColor(Color.TRANSPARENT)
            binding.tvMoodBadge.backgroundTintList = ColorStateList.valueOf(style.bgColor)
            binding.tvMoodBadge.background = context.getDrawable(R.drawable.bg_mood_dot)
            binding.tvMoodBadge.backgroundTintList = ColorStateList.valueOf(style.bgColor)

            // Meta (date + time)
            binding.tvEntryMeta.text = DateUtils.formatEntryMeta(entry.date, entry.createdAt)

            // Title (first line of content or generic label)
            binding.tvEntryTitle.text = entry.title.ifBlank {
                entry.content.lines().firstOrNull()?.take(40) ?: "Untitled"
            }

            // Snippet
            val plainContent = entry.content.htmlToText()
            val lines = plainContent.lines()
            val snippet = if (lines.size > 1) lines.drop(1).joinToString(" ").take(80)
                          else plainContent.take(80)
            binding.tvEntrySnippet.text = snippet

            // Tags
            binding.chipGroupTags.removeAllViews()
            entry.getTagList().forEach { tag ->
                val chip = Chip(context).apply {
                    text = tag
                    textSize = 9f
                    chipCornerRadius = 20f
                    chipMinHeight = 24f
                    isClickable = false
                    setChipBackgroundColorResource(R.color.tag_work_bg)
                    setTextColor(context.getColor(R.color.tag_work_text))
                    chipStrokeWidth = 0f
                }
                binding.chipGroupTags.addView(chip)
            }

            binding.root.setOnClickListener { onEntryClick(entry) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EntryViewHolder {
        val binding = ItemJournalEntryBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return EntryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: EntryViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    private class DiffCallback : DiffUtil.ItemCallback<JournalEntry>() {
        override fun areItemsTheSame(old: JournalEntry, new: JournalEntry) = old.id == new.id
        override fun areContentsTheSame(old: JournalEntry, new: JournalEntry) = old == new
    }
}
