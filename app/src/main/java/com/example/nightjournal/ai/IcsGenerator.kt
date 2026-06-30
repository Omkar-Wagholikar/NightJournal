package com.example.nightjournal.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object IcsGenerator {

    /**
     * Cleans up common LLM formatting mistakes before parsing:
     * - Strips markdown code fences
     * - Converts "VEVENT:" YAML-style headers to BEGIN:VEVENT / END:VEVENT
     * - Normalises ISO-8601 datetimes (2025-11-29T09:00:00) to compact iCal (20251129T090000)
     * - Removes accidental spaces after property colons
     */
    fun sanitize(raw: String): String {
        var text = raw
            .replace(Regex("```[a-zA-Z]*"), "")
            .replace("```", "")
            .trim()

        // "VEVENT:" header style → BEGIN:VEVENT / END:VEVENT
        if (!text.contains("BEGIN:VEVENT", ignoreCase = true) &&
            text.contains("VEVENT", ignoreCase = true)
        ) {
            val lines = text.lines()
                .filter { it.trim().uppercase().let { t -> t == "VEVENT:" || t == "VEVENT" }.not() }
                .map { it.trim() }
            text = "BEGIN:VEVENT\n${lines.joinToString("\n")}\nEND:VEVENT"
        }

        // ISO datetime → compact: 2025-11-29T09:00:00 → 20251129T090000
        text = text.replace(
            Regex("(?i)(DTSTART|DTEND):\\s*(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})")
        ) { mr ->
            "${mr.groupValues[1].uppercase()}:" +
                "${mr.groupValues[2]}${mr.groupValues[3]}${mr.groupValues[4]}" +
                "T${mr.groupValues[5]}${mr.groupValues[6]}${mr.groupValues[7]}"
        }

        // Remove spaces after property-name colons (e.g. "SUMMARY: Foo" → "SUMMARY:Foo")
        text = text.replace(Regex("(?m)^([A-Z][A-Z0-9-]*):\\s+"), "$1:")

        return text
    }

    fun hasEvents(llmOutput: String): Boolean =
        llmOutput.contains("BEGIN:VEVENT", ignoreCase = true)

    /**
     * Wraps raw VEVENT blocks (from LLM output) into a complete VCALENDAR document.
     */
    fun buildCalendar(veventBlocks: String): String = buildString {
        appendLine("BEGIN:VCALENDAR")
        appendLine("VERSION:2.0")
        appendLine("PRODID:-//NightJournal//EN")
        appendLine("CALSCALE:GREGORIAN")
        appendLine(veventBlocks.trim())
        appendLine("END:VCALENDAR")
    }

    /**
     * Writes [icsContent] to the app's cache dir and returns a FileProvider URI
     * that can be shared with calendar apps.
     */
    fun writeToCache(context: Context, icsContent: String): Uri {
        val file = File(context.cacheDir, "nj_events_${System.currentTimeMillis()}.ics")
        file.writeText(icsContent)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    /**
     * Fires an ACTION_VIEW intent so the user's calendar app can import the events.
     */
    fun openInCalendar(context: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/calendar")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Add to Calendar"))
    }
}
