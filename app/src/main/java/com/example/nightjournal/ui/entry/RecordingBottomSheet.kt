package com.example.nightjournal.ui.entry

import android.animation.ObjectAnimator
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.fragment.app.activityViewModels
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.nightjournal.R
import com.example.nightjournal.databinding.BottomSheetRecordingBinding
import com.example.nightjournal.ui.entry.NewEntryViewModel.RecordingState
import com.example.nightjournal.ui.entry.NewEntryViewModel.TranscriptionState

class RecordingBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetRecordingBinding? = null
    private val binding get() = _binding!!
    private val viewModel: NewEntryViewModel by activityViewModels()

    // Waveform animation
    private var waveformAnimators: List<ObjectAnimator> = emptyList()

    // Per-bar animation params: Pair(maxScaleY, durationMs)
    private val BAR_PARAMS = listOf(
        0.20f to 700L,
        0.55f to 580L,
        0.85f to 620L,
        1.00f to 500L,  // center bar — tallest, fastest
        0.85f to 600L,
        0.55f to 560L,
        0.20f to 680L
    )
    private val BAR_MIN_SCALE = 0.12f

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetRecordingBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Start all bars at minimum so first animation feels like it "grows in"
        waveformBars().forEachIndexed { i, bar ->
            bar.scaleY = BAR_MIN_SCALE
            bar.post { bar.pivotY = bar.height.toFloat() }
        }
        setupButtons()
        observeViewModel()
    }

    // ── Button wiring ──────────────────────────────────────────────────────

    private fun setupButtons() {
        binding.btnStopRecording.setOnClickListener { viewModel.stopRecording() }

        binding.btnPauseRecording.setOnClickListener {
            when (viewModel.recordingState.value) {
                RecordingState.RECORDING -> viewModel.pauseRecording()
                RecordingState.PAUSED    -> viewModel.resumeRecording()
                else -> Unit
            }
        }

        binding.btnPlayRecording.setOnClickListener { viewModel.togglePlayback() }

        binding.btnDiscardRecording.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Discard recording")
                .setMessage("Remove the attached voice recording?")
                .setPositiveButton("Discard") { _, _ ->
                    viewModel.discardRecording()
                    dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.btnTranscribe.setOnClickListener { handleTranscribeClick() }
        binding.btnExtractEvents.setOnClickListener { viewModel.extractCalendarEvents() }
    }

    private fun handleTranscribeClick() {
        if (viewModel.isModelReady()) {
            viewModel.startTranscription()
        } else {
            AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.model_download_title))
                .setMessage(getString(R.string.model_download_message))
                .setPositiveButton(getString(R.string.download)) { _, _ ->
                    viewModel.downloadModelThenTranscribe()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
    }

    // ── Observers ──────────────────────────────────────────────────────────

    private fun observeViewModel() {
        viewModel.recordingState.observe(viewLifecycleOwner) { state ->
            updateRecordingUi(state)
            updateTranscriptionUi(viewModel.transcriptionState.value ?: TranscriptionState.IDLE)
        }

        viewModel.elapsedMs.observe(viewLifecycleOwner) { ms ->
            if (viewModel.recordingState.value != RecordingState.DONE) {
                val s = ms / 1000
                binding.tvRecordingTimer.text = "%02d:%02d".format(s / 60, s % 60)
                val remainingSec = 600 - s
                if (remainingSec in 1..60 && viewModel.recordingState.value == RecordingState.RECORDING) {
                    binding.tvRecordingStatus.text = "Ending in ${remainingSec}s…"
                }
            }
        }

        viewModel.transcriptionState.observe(viewLifecycleOwner) { state ->
            updateTranscriptionUi(state)
        }

        viewModel.downloadProgress.observe(viewLifecycleOwner) { progress ->
            if (progress != null && viewModel.transcriptionState.value == TranscriptionState.DOWNLOADING) {
                binding.tvRecordingStatus.text =
                    "${getString(R.string.downloading_model)} ${progress.mbDownloaded} / ${progress.mbTotal}"
            }
        }
    }

    // ── UI state updates ───────────────────────────────────────────────────

    private fun updateRecordingUi(state: RecordingState) {
        val isActive  = state == RecordingState.RECORDING || state == RecordingState.PAUSED
        val isDone    = state == RecordingState.DONE
        val isPaused  = state == RecordingState.PAUSED

        // Transport buttons
        binding.btnStopRecording.visibility  = if (isActive) View.VISIBLE else View.GONE
        binding.btnPauseRecording.visibility = if (isActive) View.VISIBLE else View.GONE
        binding.btnPlayRecording.visibility  = if (isDone)   View.VISIBLE else View.GONE

        // Pause button icon: show resume icon when paused
        binding.btnPauseRecording.setImageResource(
            if (isPaused) R.drawable.ic_play else R.drawable.ic_pause
        )

        // Timer color
        binding.tvRecordingTimer.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (isDone) R.color.accent else R.color.text_primary
            )
        )

        // Waveform
        when (state) {
            RecordingState.RECORDING -> startWaveformAnimation()
            RecordingState.PAUSED    -> pauseWaveformAnimation()
            RecordingState.DONE      -> stopWaveformAnimation()
            RecordingState.IDLE      -> stopWaveformAnimation()
        }
    }

    private fun updateTranscriptionUi(state: TranscriptionState) {
        val isDone = viewModel.recordingState.value == RecordingState.DONE

        binding.btnTranscribe.visibility = if (
            isDone && (state == TranscriptionState.IDLE || state == TranscriptionState.ERROR)
        ) View.VISIBLE else View.GONE

        binding.btnExtractEvents.visibility =
            if (state == TranscriptionState.DONE) View.VISIBLE else View.GONE

        if (isDone) {
            binding.tvRecordingStatus.text = when (state) {
                TranscriptionState.IDLE         -> getString(R.string.voice_note_attached)
                TranscriptionState.DOWNLOADING  -> getString(R.string.downloading_model)
                TranscriptionState.INITIALIZING -> getString(R.string.initializing_model)
                TranscriptionState.TRANSCRIBING -> getString(R.string.transcribing)
                TranscriptionState.DONE         -> getString(R.string.voice_note_attached)
                TranscriptionState.ERROR        -> getString(R.string.transcription_error)
            }
        } else {
            binding.tvRecordingStatus.text = getString(R.string.recording_with_limit)
        }
    }

    // ── Waveform animation ─────────────────────────────────────────────────

    private fun waveformBars(): List<View> = listOf(
        binding.waveformBar1, binding.waveformBar2, binding.waveformBar3,
        binding.waveformBar4, binding.waveformBar5, binding.waveformBar6,
        binding.waveformBar7
    )

    private fun startWaveformAnimation() {
        if (waveformAnimators.isNotEmpty()) return  // already running

        val accentColor = ContextCompat.getColor(requireContext(), R.color.accent)
        val bars = waveformBars()
        bars.forEach { it.backgroundTintList = ColorStateList.valueOf(accentColor) }

        waveformAnimators = bars.mapIndexed { i, bar ->
            val (maxScale, duration) = BAR_PARAMS[i]
            ObjectAnimator.ofFloat(bar, "scaleY", BAR_MIN_SCALE, maxScale).apply {
                this.duration = duration
                repeatMode = ObjectAnimator.REVERSE
                repeatCount = ObjectAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                startDelay = (i * 60).toLong()
                start()
            }
        }
    }

    private fun pauseWaveformAnimation() {
        waveformAnimators.forEach { it.cancel() }
        waveformAnimators = emptyList()

        val mutedColor = ContextCompat.getColor(requireContext(), R.color.text_hint)
        val targetScale = 0.30f
        waveformBars().forEach { bar ->
            bar.backgroundTintList = ColorStateList.valueOf(mutedColor)
            bar.animate().scaleY(targetScale).setDuration(250).start()
        }
    }

    private fun stopWaveformAnimation() {
        waveformAnimators.forEach { it.cancel() }
        waveformAnimators = emptyList()
        waveformBars().forEach { bar ->
            bar.animate().scaleY(BAR_MIN_SCALE).setDuration(300).start()
        }
    }

    // ── Lifecycle ──────────────────────────────────────────────────────────

    override fun onDestroyView() {
        waveformAnimators.forEach { it.cancel() }
        waveformAnimators = emptyList()
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "RecordingBottomSheet"
    }
}
