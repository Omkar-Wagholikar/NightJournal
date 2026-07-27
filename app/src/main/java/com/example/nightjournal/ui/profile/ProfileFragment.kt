package com.example.nightjournal.ui.profile

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.nightjournal.BuildConfig
import com.example.nightjournal.R
import com.example.nightjournal.ai.GemmaEngine
import com.example.nightjournal.ai.ModelDownloadManager
import com.example.nightjournal.data.ActivityButton
import com.example.nightjournal.databinding.FragmentProfileBinding
import com.example.nightjournal.ui.PrivacyPolicyActivity
import com.example.nightjournal.utils.AiPreferences
import com.example.nightjournal.utils.AiPreferences.Prompt
import com.example.nightjournal.utils.CsvManager
import com.example.nightjournal.utils.ThemeManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
//package:com.example.nightjournal
class ProfileFragment : Fragment() {

    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ProfileViewModel by viewModels()
    private lateinit var buttonAdapter: ActivityButtonAdapter

    // ── File pickers ──────────────────────────────────────────────────────

    private val createCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? -> uri?.let { writeCsvToUri(it) } }

    private val createBenchmarkLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/tab-separated-values")
    ) { uri: Uri? -> uri?.let { writeBenchmarkToUri(it) } }

    private val openCsvLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> uri?.let { readCsvFromUri(it) } }

    // Holds the model we're about to import while the file picker is open
    private var pendingModelImport: AiPreferences.ModelDef? = null

    // Holds benchmark CSV content while the file picker is open
    private var pendingBenchmarkCsv: String? = null

    // Active download job — cancelled when user dismisses the download dialog
    private var downloadJob: Job? = null

    private val pickModelFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val model = pendingModelImport ?: return@registerForActivityResult
        pendingModelImport = null
        uri?.let { importModelFile(it, model) }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewModel.allEntries.observe(viewLifecycleOwner) { entries ->
            binding.tvEntryCount.text = entries.size.toString()
        }

        viewModel.importResult.observe(viewLifecycleOwner) { count ->
            val msg = if (count == 0) "No new entries found"
            else "$count entr${if (count == 1) "y" else "ies"} imported"
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        binding.btnExportCsv.setOnClickListener {
            createCsvLauncher.launch("nightjournal_export.csv")
        }
        binding.btnImportCsv.setOnClickListener {
            openCsvLauncher.launch(arrayOf("text/*", "application/octet-stream"))
        }

        viewModel.benchmarkRunCount.observe(viewLifecycleOwner) { count ->
            binding.tvBenchmarkRunCount.text = "$count run${if (count == 1) "" else "s"}"
        }
        viewModel.benchmarkExport.observe(viewLifecycleOwner) { csv ->
            if (csv != null) {
                pendingBenchmarkCsv = csv
                createBenchmarkLauncher.launch("nightjournal_benchmark.tsv")
            }
        }
        binding.btnExportBenchmark.setOnClickListener {
            viewModel.exportBenchmarkCsv()
        }

        setupThemeSwatches()
        setupNightModeToggle()
        setupActivityButtons()
        setupModelCard()
        setupPromptRows()
        setupAboutSection()
    }

    // ── Activity Buttons ──────────────────────────────────────────────────

    private fun setupActivityButtons() {
        buttonAdapter = ActivityButtonAdapter(
            onEdit   = { btn -> showButtonDialog(btn) },
            onDelete = { btn ->
                AlertDialog.Builder(requireContext())
                    .setTitle("Delete button")
                    .setMessage("Remove \"${btn.displayLabel()}\"?")
                    .setPositiveButton("Delete") { _, _ -> viewModel.deleteButton(btn) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )
        binding.rvActivityButtons.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = buttonAdapter
            isNestedScrollingEnabled = false
        }
        viewModel.allButtons.observe(viewLifecycleOwner) { buttons ->
            buttonAdapter.submitList(buttons)
            binding.tvNoButtons.visibility = if (buttons.isEmpty()) View.VISIBLE else View.GONE
        }
        binding.btnAddActivityButton.setOnClickListener { showButtonDialog(null) }
    }

    private fun showButtonDialog(existing: ActivityButton?) {
        val dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_activity_button, null)
        val etLabel  = dialogView.findViewById<EditText>(R.id.et_button_label)
        val etEmoji  = dialogView.findViewById<EditText>(R.id.et_button_emoji)
        val swatches = listOf(
            dialogView.findViewById<View>(R.id.swatch_indigo) to "#6366F1",
            dialogView.findViewById<View>(R.id.swatch_sky)    to "#0EA5E9",
            dialogView.findViewById<View>(R.id.swatch_green)  to "#10B981",
            dialogView.findViewById<View>(R.id.swatch_rose)   to "#F43F5E",
            dialogView.findViewById<View>(R.id.swatch_amber)  to "#F59E0B",
            dialogView.findViewById<View>(R.id.swatch_purple) to "#A855F7",
        )
        var selectedColor = existing?.color ?: "#6366F1"
        existing?.let { etLabel.setText(it.label); etEmoji.setText(it.emoji); selectedColor = it.color }

        fun refresh() = swatches.forEach { (v, c) ->
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(runCatching { Color.parseColor(c) }.getOrDefault(0xFF6366F1.toInt()))
                if (c == selectedColor) setStroke(4, Color.WHITE)
            }
        }
        refresh()
        swatches.forEach { (v, c) -> v.setOnClickListener { selectedColor = c; refresh() } }

        AlertDialog.Builder(requireContext())
            .setTitle(if (existing == null) "Add button" else "Edit button")
            .setView(dialogView)
            .setPositiveButton(if (existing == null) "Add" else "Save") { _, _ ->
                val label = etLabel.text.toString().trim()
                if (label.isEmpty()) {
                    Toast.makeText(requireContext(), "Label cannot be empty", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val btn = existing?.copy(
                    label = label, emoji = etEmoji.text.toString().trim(), color = selectedColor
                ) ?: ActivityButton(
                    label = label, emoji = etEmoji.text.toString().trim(),
                    color = selectedColor, sortOrder = 0
                )
                if (existing == null) viewModel.insertButton(btn) else viewModel.updateButton(btn)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── Model card ────────────────────────────────────────────────────────

    private fun setupModelCard() {
        refreshModelCard()
        binding.btnChangeModel.setOnClickListener { showModelPicker() }
        binding.btnDownloadModel.setOnClickListener {
            showNotDownloadedDialog(AiPreferences.getSelectedModel(requireContext()))
        }
        refreshHfTokenStatus()
        binding.llHfTokenRow.setOnClickListener { showHfTokenDialog() }
    }

    private fun refreshHfTokenStatus() {
        val token = AiPreferences.getHfToken(requireContext())
        binding.tvHfTokenStatus.text = if (token != null) "Set — tap to change or remove" else "Not set — tap to add"
    }

    private fun showHfTokenDialog() {
        val ctx = requireContext()
        val dp  = resources.displayMetrics.density
        val current = AiPreferences.getHfToken(ctx)

        val et = EditText(ctx).apply {
            hint = "hf_xxxxxxxxxxxxxxxxxxxx"
            setText(current ?: "")
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            background = null
        }
        val wrapper = LinearLayout(ctx).apply {
            val pad = (24 * dp).toInt()
            setPadding(pad, (12 * dp).toInt(), pad, 0)
            addView(et)
        }

        val builder = AlertDialog.Builder(ctx)
            .setTitle("HuggingFace Token")
            .setMessage("Paste a token with 'read' access from huggingface.co/settings/tokens. It is stored locally and only sent to HuggingFace.")
            .setView(wrapper)
            .setPositiveButton("Save") { _, _ ->
                val value = et.text.toString().trim()
                if (value.isEmpty()) {
                    AiPreferences.clearHfToken(ctx)
                } else {
                    AiPreferences.setHfToken(ctx, value)
                }
                refreshHfTokenStatus()
            }
            .setNegativeButton("Cancel", null)

        if (current != null) {
            builder.setNeutralButton("Remove") { _, _ ->
                AiPreferences.clearHfToken(ctx)
                refreshHfTokenStatus()
            }
        }
        builder.show()
    }

    private fun refreshModelCard() {
        val ctx   = requireContext()
        val model = AiPreferences.getSelectedModel(ctx)
        val ready = File(ctx.filesDir, model.filename).exists()

        binding.tvModelName.text     = model.displayName
        binding.tvModelFilename.text = model.filename
        binding.tvModelSize.text     = model.sizeLabel
        binding.tvModelRam.text      = model.ramLabel

        binding.tvModelStatus.visibility = if (ready) View.VISIBLE else View.GONE
        binding.tvModelStatus.text = "READY"
        binding.tvModelStatus.setTextColor(ContextCompat.getColor(ctx, R.color.mood_good))
        binding.btnDownloadModel.visibility = if (ready) View.GONE else View.VISIBLE
    }

    private fun showModelPicker() {
        val ctx     = requireContext()
        val models  = AiPreferences.MODELS
        val current = AiPreferences.getSelectedFilename(ctx)
        val checkedIndex = models.indexOfFirst { it.filename == current }.coerceAtLeast(0)

        val labels = models.map { m ->
            val ready = File(ctx.filesDir, m.filename).exists()
            buildString {
                append(m.displayName)
                append("  ·  ")
                append(m.sizeLabel)
                append("  [")
                append(m.badge)
                append("]")
                if (ready) append("  ✓")
            }
        }.toTypedArray()

        AlertDialog.Builder(ctx)
            .setTitle("Choose model")
            .setSingleChoiceItems(labels, checkedIndex, null)
            .setPositiveButton("Select") { dialog, _ ->
                val picked = (dialog as AlertDialog).listView.checkedItemPosition
                val chosen = models[picked]
                if (chosen.filename == current) return@setPositiveButton

                val isReady = File(ctx.filesDir, chosen.filename).exists()
                if (!isReady) {
                    showNotDownloadedDialog(chosen)
                    return@setPositiveButton
                }

                confirmAndSwitch(chosen)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showNotDownloadedDialog(model: AiPreferences.ModelDef) {
        val ctx = requireContext()
        val hfToken = AiPreferences.getHfToken(ctx)
        val isGemma4E2B = model.filename == AiPreferences.DEFAULT_MODEL_FILENAME

        AlertDialog.Builder(ctx)
            .setTitle("${model.displayName} not downloaded")
            .setMessage(
                "Choose how to get '${model.filename}':\n\n" +
                "• Download automatically (${model.sizeLabel}) — requires Wi-Fi\n" +
                "• Browse for an existing .litertlm file on your device"
            )
            .setPositiveButton("Download (${model.sizeLabel})") { _, _ ->
                when {
                    isGemma4E2B -> startModelDownload(model, hfToken)
                    hfToken != null -> startModelDownload(model, hfToken)
                    else -> showTokenRequiredDialog(model)
                }
            }
            .setNeutralButton("Browse for file") { _, _ ->
                pendingModelImport = model
                pickModelFileLauncher.launch(arrayOf("*/*"))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTokenRequiredDialog(model: AiPreferences.ModelDef) {
        AlertDialog.Builder(requireContext())
            .setTitle("HuggingFace Token Required")
            .setMessage(
                "Downloading '${model.displayName}' requires a HuggingFace token with 'read' access.\n\n" +
                "Please add your token in the HuggingFace Token section, then try downloading again."
            )
            .setPositiveButton("Add Token") { _, _ -> showHfTokenDialog() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startModelDownload(model: AiPreferences.ModelDef, hfToken: String? = null) {
        val ctx = requireContext()
        val dp  = resources.displayMetrics.density

        val progressBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            isIndeterminate = false
        }
        val tvStatus = TextView(ctx).apply {
            text = "Starting download…"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
        }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val padH = (24 * dp).toInt()
            val padV = (16 * dp).toInt()
            setPadding(padH, padV, padH, 0)
            addView(progressBar)
            addView(tvStatus, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = (8 * dp).toInt() })
        }

        val dialog = AlertDialog.Builder(ctx)
            .setTitle("Downloading ${model.displayName}")
            .setView(container)
            .setNegativeButton("Cancel") { _, _ -> downloadJob?.cancel() }
            .setCancelable(false)
            .show()

        downloadJob = lifecycleScope.launch {
            ModelDownloadManager.downloadModel(ctx, model, hfToken).collect { progress ->
                if (progress.error != null) {
                    dialog.dismiss()
                    Toast.makeText(ctx, "Download failed: ${progress.error.message}", Toast.LENGTH_LONG).show()
                    return@collect
                }

                val pct = (progress.fraction * 1000).toInt()
                progressBar.progress = pct

                tvStatus.text = if (progress.totalBytes > 0) {
                    "${progress.mbDownloaded} / ${progress.mbTotal}  (${(progress.fraction * 100).toInt()}%)"
                } else {
                    "${progress.mbDownloaded} downloaded…"
                }

                if (progress.isDone) {
                    dialog.dismiss()
                    AiPreferences.setSelectedFilename(ctx, model.filename)
                    withContext(Dispatchers.IO) { GemmaEngine.release() }
                    refreshModelCard()
                    Toast.makeText(ctx, "${model.displayName} downloaded and selected", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun confirmAndSwitch(model: AiPreferences.ModelDef) {
        val ctx = requireContext()
        AlertDialog.Builder(ctx)
            .setTitle("Switch to ${model.displayName}?")
            .setMessage("The current AI engine will be restarted. This takes a few seconds on next use.")
            .setPositiveButton("Switch") { _, _ ->
                AiPreferences.setSelectedFilename(ctx, model.filename)
                lifecycleScope.launch { GemmaEngine.release() }
                refreshModelCard()
                Toast.makeText(ctx, "Switched to ${model.displayName}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun importModelFile(uri: Uri, model: AiPreferences.ModelDef) {
        val ctx  = requireContext()
        val dest = File(ctx.filesDir, model.filename)

        Toast.makeText(ctx, "Copying ${model.displayName}… do not close the app", Toast.LENGTH_LONG).show()

        lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output ->
                            input.copyTo(output, bufferSize = 256 * 1024)
                        }
                    }
                }.isSuccess
            }

            if (success) {
                // Switch to the newly imported model
                AiPreferences.setSelectedFilename(ctx, model.filename)
                GemmaEngine.release()
                refreshModelCard()
                Toast.makeText(ctx, "${model.displayName} imported and selected", Toast.LENGTH_SHORT).show()
            } else {
                dest.delete() // clean up partial file
                Toast.makeText(ctx, "Import failed — check storage permissions", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ── Prompt rows ───────────────────────────────────────────────────────

    private fun setupPromptRows() {
        refreshPromptPreviews()
        binding.llPromptMood.setOnClickListener      { showPromptEditor(Prompt.MOOD) }
        binding.llPromptRecap.setOnClickListener     { showPromptEditor(Prompt.RECAP) }
        binding.llPromptTranscribe.setOnClickListener { showPromptEditor(Prompt.TRANSCRIBE) }
        binding.llPromptCalendar.setOnClickListener  { showPromptEditor(Prompt.CALENDAR) }
    }

    private fun refreshPromptPreviews() {
        val ctx = requireContext()
        binding.tvPromptMoodPreview.text      = AiPreferences.getPrompt(ctx, Prompt.MOOD)
        binding.tvPromptRecapPreview.text     = AiPreferences.getPrompt(ctx, Prompt.RECAP)
        binding.tvPromptTranscribePreview.text = AiPreferences.getPrompt(ctx, Prompt.TRANSCRIBE)
        binding.tvPromptCalendarPreview.text  = AiPreferences.getPrompt(ctx, Prompt.CALENDAR)
    }

    private fun showPromptEditor(prompt: Prompt) {
        val ctx = requireContext()
        val dp  = resources.displayMetrics.density

        val et = EditText(ctx).apply {
            setText(AiPreferences.getPrompt(ctx, prompt))
            minLines  = 5
            maxLines  = 12
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            background = null
            isVerticalScrollBarEnabled = true
        }

        val scroll = ScrollView(ctx).apply {
            val pad = (16 * dp).toInt()
            setPadding(pad, (8 * dp).toInt(), pad, 0)
            addView(et)
        }

        AlertDialog.Builder(ctx)
            .setTitle(prompt.label)
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                val value = et.text.toString().trim()
                AiPreferences.setPrompt(ctx, prompt, value)
                refreshPromptPreviews()
            }
            .setNeutralButton("Reset default") { _, _ ->
                AiPreferences.resetPrompt(ctx, prompt)
                refreshPromptPreviews()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── About section ────────────────────────────────────────────────────

    private fun setupAboutSection() {
        binding.tvAppVersion.text = BuildConfig.VERSION_NAME
        binding.llPrivacyPolicy.setOnClickListener {
            startActivity(Intent(requireContext(), PrivacyPolicyActivity::class.java))
        }
    }

    // ── Night mode ────────────────────────────────────────────────────────

    private fun setupNightModeToggle() {
        val checked = when (ThemeManager.getNightMode(requireContext())) {
            ThemeManager.NightMode.LIGHT -> R.id.btn_night_light
            ThemeManager.NightMode.DARK  -> R.id.btn_night_dark
            else                         -> R.id.btn_night_system
        }
        binding.toggleNightMode.check(checked)
        binding.toggleNightMode.addOnButtonCheckedListener { _, id, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val mode = when (id) {
                R.id.btn_night_light -> ThemeManager.NightMode.LIGHT
                R.id.btn_night_dark  -> ThemeManager.NightMode.DARK
                else                 -> ThemeManager.NightMode.SYSTEM
            }
            if (mode != ThemeManager.getNightMode(requireContext())) {
                ThemeManager.setNightMode(requireContext(), mode)
            }
        }
    }

    // ── Theme swatches ────────────────────────────────────────────────────

    private fun setupThemeSwatches() {
        val current = ThemeManager.getTheme(requireContext())
        val swatches = listOf(
            binding.swatchPurple to ThemeManager.AppTheme.PURPLE,
            binding.swatchBlue   to ThemeManager.AppTheme.BLUE,
            binding.swatchGreen  to ThemeManager.AppTheme.GREEN,
            binding.swatchRose   to ThemeManager.AppTheme.ROSE,
            binding.swatchAmber  to ThemeManager.AppTheme.AMBER,
        )
        swatches.forEach { (view, theme) ->
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(theme.swatchColor)
                if (theme == current) setStroke(5, Color.WHITE)
            }
            view.setOnClickListener {
                if (theme != ThemeManager.getTheme(requireContext())) {
                    ThemeManager.setTheme(requireContext(), theme)
                    requireActivity().recreate()
                }
            }
        }
    }

    // ── Export / Import ───────────────────────────────────────────────────

    private fun writeBenchmarkToUri(uri: Uri) {
        val csv = pendingBenchmarkCsv ?: return
        pendingBenchmarkCsv = null
        try {
            requireContext().contentResolver.openOutputStream(uri)
                ?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            Toast.makeText(requireContext(), "Benchmark logs exported", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun writeCsvToUri(uri: Uri) {
        val entries = viewModel.allEntries.value ?: emptyList()
        if (entries.isEmpty()) {
            Toast.makeText(requireContext(), "No entries to export", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val csv = CsvManager.export(entries)
            requireContext().contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            Toast.makeText(requireContext(), "${entries.size} entries exported", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun readCsvFromUri(uri: Uri) {
        try {
            val csvText = requireContext().contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
                    String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
                else
                    String(bytes, Charsets.UTF_8)
            } ?: return
            viewModel.importCsv(csvText)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        downloadJob?.cancel()
        _binding = null
    }
}
