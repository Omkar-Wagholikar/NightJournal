package com.example.nightjournal.ui.entry

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.google.android.material.chip.Chip
import com.example.nightjournal.R
import com.example.nightjournal.databinding.ActivityNewEntryBinding
import com.example.nightjournal.data.ActivityButton
import com.example.nightjournal.data.Mood
import com.example.nightjournal.ai.IcsGenerator
import com.example.nightjournal.ui.entry.NewEntryViewModel.RecordingState
import com.example.nightjournal.utils.MoodUtils
import com.example.nightjournal.utils.ThemeManager
import com.example.nightjournal.utils.htmlToText

class NewEntryActivity : AppCompatActivity() {

    override fun getTheme(): Resources.Theme =
        super.getTheme().also {
            it.applyStyle(ThemeManager.getTheme(this).themeResId, true)
        }

    companion object {
        const val EXTRA_DATE = "extra_date"
        const val EXTRA_ENTRY_ID = "extra_entry_id"
    }

    private lateinit var binding: ActivityNewEntryBinding
    private val viewModel: NewEntryViewModel by viewModels()

    private val targetDate: String? by lazy { intent.getStringExtra(EXTRA_DATE) }
    private val entryId: Long by lazy { intent.getLongExtra(EXTRA_ENTRY_ID, -1L) }

    private val requestAudioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startRecording()
            showRecordingSheet()
        } else {
            Toast.makeText(this, getString(R.string.permission_denied), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNewEntryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val topBarPaddingTop = binding.llNewEntryTopBar.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.llNewEntryTopBar) { v, insets ->
            val statusBarTop = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.updatePadding(top = topBarPaddingTop + statusBarTop)
            insets
        }

        val saveButtonMarginBottom = (binding.btnSaveEntry.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        ViewCompat.setOnApplyWindowInsetsListener(binding.btnSaveEntry) { v, insets ->
            val navBarBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = saveButtonMarginBottom + navBarBottom
            }
            insets
        }

        if (entryId != -1L) {
            viewModel.loadEntry(entryId)
            binding.tvScreenTitle.text = getString(R.string.edit_entry)
            binding.btnDeleteEntry.visibility = View.VISIBLE
            binding.btnDeleteEntry.setOnClickListener { confirmDelete() }
        }

        setupMoodChips()
        setupTagChips()
        setupToolbar()
        observeViewModel()

        binding.btnAutoDetectMood.setOnClickListener {
            val text = binding.etEntryContent.text.toString()
            if (text.isBlank()) {
                Toast.makeText(this, "Write something first", Toast.LENGTH_SHORT).show()
            } else {
                viewModel.detectMoodFromText(text)
            }
        }

        binding.btnCancel.setOnClickListener { finish() }
        binding.btnSaveEntry.setOnClickListener {
            viewModel.saveEntry(
                binding.etEntryTitle.text.toString(),
                binding.etEntryContent.text.toString(),
                binding.etTranscribedText.text.toString().takeIf { it.isNotBlank() },
                targetDate
            )
        }
        binding.btnClearTranscription.setOnClickListener {
            viewModel.clearTranscribedText()
        }
    }

    // ── Mood selector ────────────────────────────────────────────────────────

    private fun setupMoodChips() {
        val moods = MoodUtils.allMoods()
        moods.forEachIndexed { index, mood ->
            val style = MoodUtils.getStyle(this, mood)
            val box = TextView(this).apply {
                text = mood.label
                gravity = Gravity.CENTER
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(style.dotColor)
                background = moodBoxBackground(style.bgColor, selected = false, strokeColor = style.dotColor)
                tag = mood
                layoutParams = LinearLayout.LayoutParams(0, dpToPx(68)).apply {
                    weight = 1f
                    if (index > 0) marginStart = dpToPx(6)
                }
                setOnClickListener { viewModel.setMood(mood) }
            }
            binding.moodContainer.addView(box)
        }
    }

    private fun updateMoodSelection(selected: Mood?) {
        for (i in 0 until binding.moodContainer.childCount) {
            val box = binding.moodContainer.getChildAt(i) as? TextView ?: continue
            val mood = box.tag as? Mood ?: continue
            val style = MoodUtils.getStyle(this, mood)
            box.background = moodBoxBackground(style.bgColor, mood == selected, style.dotColor)
        }
    }

    private fun moodBoxBackground(bgColor: Int, selected: Boolean, strokeColor: Int) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(12).toFloat()
            setColor(bgColor)
            if (selected) setStroke(dpToPx(2), strokeColor)
        }

    private fun dpToPx(dp: Int) = (dp * resources.displayMetrics.density).toInt()

    // ── Activity Buttons ─────────────────────────────────────────────────────

    private fun refreshActivityButtons(buttons: List<ActivityButton>) {
        val grid = binding.gridActivityButtons
        grid.removeAllViews()
        if (buttons.isEmpty()) {
            grid.visibility = View.GONE
            return
        }
        grid.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        val margin  = (4 * density).toInt()

        buttons.forEach { btn ->
            val baseColor = runCatching { Color.parseColor(btn.color) }
                .getOrDefault(0xFF6366F1.toInt())
            val bgColor = Color.argb(60, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))

            val tile = TextView(this).apply {
                text = btn.displayLabel()
                gravity = Gravity.CENTER
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(baseColor)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 12 * density
                    setColor(bgColor)
                }
                layoutParams = GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f)
                ).apply {
                    width  = 0
                    height = (68 * density).toInt()
                    setMargins(margin, margin, margin, margin)
                }
                setOnClickListener { insertHashtag(btn.hashtagKey()) }
            }
            grid.addView(tile)
        }
    }

    private fun insertHashtag(hashtag: String) {
        val et = binding.etEntryContent
        // Bring cursor to end of content before inserting so the hashtag
        // always lands in the body, regardless of where focus was.
        if (!et.isFocused) {
            et.requestFocus()
            et.setSelection(et.text.length)
        }
        val start = et.selectionStart.coerceAtLeast(0)
        val text  = et.text.toString()
        val prefix = if (start > 0 && text[start - 1] != ' ' && text[start - 1] != '\n') " " else ""
        val insertion = "$prefix$hashtag "
        et.text.insert(start, insertion)
        et.setSelection(start + insertion.length)
    }

    // ── Tags ─────────────────────────────────────────────────────────────────

    private fun setupTagChips() {
        val addChip = Chip(this).apply {
            text = getString(R.string.add_tag)
            textSize = 10f
            chipCornerRadius = 20f
            chipMinHeight = 30f
            isCheckable = false
            chipBackgroundColor = ColorStateList.valueOf(run {
                val tv = TypedValue()
                this@NewEntryActivity.theme.resolveAttribute(R.attr.bgSurface, tv, true)
                tv.data
            })
            setTextColor(ContextCompat.getColor(this@NewEntryActivity, R.color.text_hint))
            chipStrokeWidth = 0.5f
            chipStrokeColor = ColorStateList.valueOf(
                ContextCompat.getColor(this@NewEntryActivity, R.color.border_subtle)
            )
            setOnClickListener { promptAddTag() }
        }
        binding.chipGroupEntryTags.addView(addChip)
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle("Delete entry")
            .setMessage("This entry will be permanently deleted.")
            .setPositiveButton("Delete") { _, _ -> viewModel.deleteEntry() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptAddTag() {
        val input = EditText(this).apply {
            hint = "e.g. work, sleep, exercise"
            setPadding(48, 32, 48, 16)
            setTextColor(ContextCompat.getColor(this@NewEntryActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@NewEntryActivity, R.color.text_hint))
        }
        AlertDialog.Builder(this)
            .setTitle("Add tag")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val tag = input.text.toString().trim().lowercase()
                if (tag.isNotEmpty()) viewModel.addTag(tag)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshTagChips(tags: List<String>) {
        while (binding.chipGroupEntryTags.childCount > 1) {
            binding.chipGroupEntryTags.removeViewAt(0)
        }
        tags.forEachIndexed { index, tag ->
            val chip = Chip(this).apply {
                text = tag
                textSize = 10f
                chipCornerRadius = 20f
                chipMinHeight = 30f
                isCloseIconVisible = true
                chipBackgroundColor = ColorStateList.valueOf(
                    ContextCompat.getColor(this@NewEntryActivity, R.color.tag_sleep_bg)
                )
                setTextColor(ContextCompat.getColor(this@NewEntryActivity, R.color.tag_sleep_text))
                chipStrokeWidth = 0f
                setOnCloseIconClickListener { viewModel.removeTag(tag) }
            }
            binding.chipGroupEntryTags.addView(chip, index)
        }
    }

    // ── Toolbar formatting ───────────────────────────────────────────────────

    private fun setupToolbar() {
        binding.btnBold.setOnClickListener { wrapSelection("**", "**") }
        binding.btnItalic.setOnClickListener { wrapSelection("_", "_") }
        binding.btnHeading.setOnClickListener { prependLine("# ") }
        binding.btnVoiceShortcut.setOnClickListener { handleVoiceShortcutClick() }
        binding.btnExtractEvents.setOnClickListener {
            val text = binding.etEntryContent.text.toString()
            if (text.isBlank()) {
                Toast.makeText(this, "Write something first", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Extracting events…", Toast.LENGTH_SHORT).show()
                viewModel.extractCalendarEventsFromText(text)
            }
        }
    }

    private fun handleVoiceShortcutClick() {
        when (viewModel.recordingState.value) {
            RecordingState.IDLE -> {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    viewModel.startRecording()
                    showRecordingSheet()
                } else {
                    requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            else -> showRecordingSheet()
        }
    }

    private fun showRecordingSheet() {
        if (supportFragmentManager.findFragmentByTag(RecordingBottomSheet.TAG) == null) {
            RecordingBottomSheet().show(supportFragmentManager, RecordingBottomSheet.TAG)
        }
    }

    private fun wrapSelection(prefix: String, suffix: String) {
        val et = binding.etEntryContent
        val start = et.selectionStart
        val end = et.selectionEnd
        val text = et.text.toString()
        et.setText(text.substring(0, start) + prefix + text.substring(start, end) + suffix + text.substring(end))
        et.setSelection(start + prefix.length, end + prefix.length)
    }

    private fun prependLine(prefix: String) {
        val et = binding.etEntryContent
        val pos = et.selectionStart
        val text = et.text.toString()
        val lineStart = text.lastIndexOf('\n', pos - 1) + 1
        et.setText(text.substring(0, lineStart) + prefix + text.substring(lineStart))
        et.setSelection(pos + prefix.length)
    }

    // ── Observers ────────────────────────────────────────────────────────────

    private fun observeViewModel() {
        viewModel.moodDetectState.observe(this) { state ->
            binding.btnAutoDetectMood.text = when (state) {
                NewEntryViewModel.MoodDetectState.RUNNING -> getString(R.string.detecting_mood)
                else -> getString(R.string.auto_detect_mood)
            }
            binding.btnAutoDetectMood.isEnabled = state != NewEntryViewModel.MoodDetectState.RUNNING
        }

        viewModel.selectedMood.observe(this) { updateMoodSelection(it) }

        viewModel.tags.observe(this) { refreshTagChips(it) }

        viewModel.activityButtons.observe(this) { refreshActivityButtons(it) }

        // Live transcription: append each incoming chunk directly to the entry body
        var transcriptionPrefixInserted = false
        viewModel.transcriptionState.observe(this) { state ->
            if (state == NewEntryViewModel.TranscriptionState.TRANSCRIBING) {
                transcriptionPrefixInserted = false
            }
        }
        viewModel.transcriptionChunk.observe(this) { chunk ->
            if (chunk.isNullOrEmpty()) return@observe
            val et = binding.etEntryContent
            if (!transcriptionPrefixInserted) {
                transcriptionPrefixInserted = true
                val current = et.text.toString()
                if (current.isNotEmpty() && !current.endsWith("\n")) {
                    et.append("\n")
                }
            }
            et.append(chunk)
            et.setSelection(et.text.length)
        }

        viewModel.entryTitle.observe(this) { title ->
            if (title.isNotEmpty() && binding.etEntryTitle.text.isNullOrEmpty()) {
                binding.etEntryTitle.setText(title)
            }
        }

        viewModel.entryContent.observe(this) { content ->
            if (content.isNotEmpty() && binding.etEntryContent.text.isNullOrEmpty()) {
                val plain = content.htmlToText()
                binding.etEntryContent.setText(plain)
                binding.etEntryContent.setSelection(plain.length)
            }
        }

        viewModel.recordingState.observe(this) { state ->
            val tint = when (state) {
                RecordingState.RECORDING ->
                    ContextCompat.getColor(this, R.color.mood_low)
                RecordingState.PAUSED, RecordingState.DONE ->
                    ContextCompat.getColor(this, R.color.accent_light)
                else ->
                    ContextCompat.getColor(this, R.color.text_secondary)
            }
            binding.btnVoiceShortcut.imageTintList = ColorStateList.valueOf(tint)
        }

        // transcription LiveData is kept for calendar event extraction; not displayed separately.

        // Show the transcription card only when loading an existing entry that has a saved
        // transcription (e.g. for calendar-event extraction on a previously recorded entry).
        // New transcriptions stream live into etEntryContent via transcriptionChunk.
        viewModel.transcribedText.observe(this) { text ->
            val state = viewModel.transcriptionState.value
            val isNewTranscription = state == NewEntryViewModel.TranscriptionState.TRANSCRIBING ||
                    state == NewEntryViewModel.TranscriptionState.DONE
            if (!text.isNullOrBlank() && !isNewTranscription) {
                binding.transcriptionSection.visibility = View.VISIBLE
                if (binding.etTranscribedText.text.isNullOrEmpty()) {
                    binding.etTranscribedText.setText(text)
                }
            } else if (text.isNullOrBlank()) {
                binding.transcriptionSection.visibility = View.GONE
                binding.etTranscribedText.setText("")
            }
        }

        viewModel.calendarEventsIcs.observe(this) { ics ->
            android.util.Log.d("EventExtract", "calendarEventsIcs observer fired, ics=${if (ics == null) "null" else "${ics.length} chars"}")
            if (ics != null) {
                android.util.Log.d("EventExtract", "Writing ICS to cache and opening calendar")
                val uri = IcsGenerator.writeToCache(this, ics)
                android.util.Log.d("EventExtract", "FileProvider URI=$uri")
                IcsGenerator.openInCalendar(this, uri)
            }
        }

        viewModel.noEventsFound.observe(this) {
            Toast.makeText(this, "No calendar events found", Toast.LENGTH_SHORT).show()
        }

        viewModel.extractError.observe(this) { msg ->
            if (msg != null) Toast.makeText(this, "Extraction failed: $msg", Toast.LENGTH_LONG).show()
        }

        viewModel.saveSuccess.observe(this) { success ->
            if (success) {
                Toast.makeText(this, "Entry saved", Toast.LENGTH_SHORT).show()
                finish()
            }
        }

        viewModel.deleteSuccess.observe(this) { deleted ->
            if (deleted) {
                Toast.makeText(this, "Entry deleted", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }
}
