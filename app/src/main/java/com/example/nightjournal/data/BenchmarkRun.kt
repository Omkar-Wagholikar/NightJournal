package com.example.nightjournal.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "benchmark_runs")
data class BenchmarkRun(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: String,       // ISO-8601 local datetime
    val operation: String,       // e.g. "transcribeAudio"
    val model: String,           // model filename
    val inputChars: Int,         // chars in user prompt (or audio bytes for transcription)
    val outputChars: Int,        // chars in response ≈ output tokens
    val wallMs: Long,
    val ttftMs: Long,
    val tokensPerSec: Float,
    val coldStartMs: Long,
    val peakDeltaPssKb: Int,
    val batteryDrainUAh: Long,
    val thermalStatus: Int,
    val availMemMb: Long,
)
