package com.example.nightjournal.utils

import com.example.nightjournal.data.BenchmarkRun

object BenchmarkCsvExporter {

    private val HEADER = listOf(
        "timestamp", "operation", "model",
        "input_chars", "output_chars",
        "wall_ms", "ttft_ms", "tokens_per_sec",
        "cold_start_ms", "pss_delta_kb",
        "battery_drain_uah", "thermal_status", "avail_mem_mb"
    ).joinToString("\t")

    fun export(runs: List<BenchmarkRun>): String = buildString {
        appendLine(HEADER)
        for (r in runs) {
            appendLine(listOf(
                r.timestamp,
                r.operation,
                r.model,
                r.inputChars,
                r.outputChars,
                r.wallMs,
                r.ttftMs,
                "%.2f".format(r.tokensPerSec),
                r.coldStartMs,
                r.peakDeltaPssKb,
                r.batteryDrainUAh,
                r.thermalStatus,
                r.availMemMb,
            ).joinToString("\t"))
        }
    }
}
