package com.example.nightjournal.utils

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Debug
import android.os.PowerManager
import android.util.Log
import com.example.nightjournal.data.BenchmarkRun
import com.example.nightjournal.data.JournalDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Lightweight on-device benchmark probe.
 *
 * Usage:
 *   val snap = BenchmarkLogger.snapshot(context)
 *   // ... inference ...
 *   BenchmarkLogger.log(context, "transcribeAudio", modelName, snap, tokenCount)
 */
object BenchmarkLogger {

    private const val TAG = "Benchmark"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tsFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

    data class Snapshot(
        val wallNs: Long,
        val batteryUAh: Long,         // -1 if unavailable
        val totalPssKb: Int,
        val availMemMb: Long,
        val thermalStatus: Int,
    )

    data class Run(
        val operation: String,
        val model: String,
        val coldStartMs: Long,        // engine init time, 0 for warm calls
        val wallMs: Long,             // total wall-clock for this inference
        val ttftMs: Long,             // time to first token (0 for non-streaming)
        val tokenCount: Int,
        val tokensPerSec: Float,      // 0 if tokenCount unknown
        val peakDeltaPssKb: Int,      // PSS increase vs snapshot
        val batteryDrainUAh: Long,    // µAh consumed, -1 if unavailable
        val thermalStatus: Int,       // PowerManager thermal level (0=none … 6=shutdown)
        val availMemMb: Long,
    ) {
        override fun toString(): String = buildString {
            append("[$operation / $model]")
            if (coldStartMs > 0) append("  cold-start=${coldStartMs}ms")
            append("  wall=${wallMs}ms")
            if (ttftMs > 0) append("  ttft=${ttftMs}ms")
            if (tokenCount > 0) {
                append("  tokens=$tokenCount")
                if (tokensPerSec > 0) append(" (${String.format("%.1f", tokensPerSec)} tok/s)")
            }
            append("  pss_delta=+${peakDeltaPssKb}KB")
            if (batteryDrainUAh >= 0) append("  battery=-${batteryDrainUAh}µAh")
            append("  thermal=$thermalStatus  avail_mem=${availMemMb}MB")
        }
    }

    fun snapshot(context: Context): Snapshot {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val uAh = bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: -1L

        val mi = Debug.MemoryInfo()
        Debug.getMemoryInfo(mi)

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermal = pm?.currentThermalStatus ?: 0

        return Snapshot(
            wallNs = System.nanoTime(),
            batteryUAh = uAh,
            totalPssKb = mi.totalPss,
            availMemMb = memInfo.availMem / (1024 * 1024),
            thermalStatus = thermal,
        )
    }

    fun log(
        context: Context,
        operation: String,
        model: String,
        before: Snapshot,
        tokenCount: Int = 0,
        ttftMs: Long = 0,
        coldStartMs: Long = 0,
        inputChars: Int = 0,
    ): Run {
        val after = snapshot(context)

        val wallMs = (after.wallNs - before.wallNs) / 1_000_000L
        val drain = if (before.batteryUAh >= 0 && after.batteryUAh >= 0)
            before.batteryUAh - after.batteryUAh else -1L
        val pss = after.totalPssKb - before.totalPssKb
        val tps = if (tokenCount > 0 && wallMs > 0)
            tokenCount * 1000f / wallMs else 0f

        val run = Run(
            operation = operation,
            model = model,
            coldStartMs = coldStartMs,
            wallMs = wallMs,
            ttftMs = ttftMs,
            tokenCount = tokenCount,
            tokensPerSec = tps,
            peakDeltaPssKb = pss,
            batteryDrainUAh = drain,
            thermalStatus = after.thermalStatus,
            availMemMb = after.availMemMb,
        )

        Log.i(TAG, run.toString())

        val ts = LocalDateTime.now().format(tsFormatter)
        val entity = BenchmarkRun(
            timestamp       = ts,
            operation       = operation,
            model           = model,
            inputChars      = inputChars,
            outputChars     = tokenCount,
            wallMs          = wallMs,
            ttftMs          = ttftMs,
            tokensPerSec    = tps,
            coldStartMs     = coldStartMs,
            peakDeltaPssKb  = pss,
            batteryDrainUAh = drain,
            thermalStatus   = after.thermalStatus,
            availMemMb      = after.availMemMb,
        )
        scope.launch {
            runCatching { JournalDatabase.getInstance(context).benchmarkDao().insert(entity) }
        }

        return run
    }
}
