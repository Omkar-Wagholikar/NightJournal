package com.example.nightjournal.utils

import android.util.Log
import com.example.nightjournal.data.JournalEntry
import com.example.nightjournal.data.Mood
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object CsvManager {

    private const val TAG = "CsvManager"

    private val fullDateFmt  = DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.US)
    private val shortDateFmt = DateTimeFormatter.ofPattern("dd-MMM",     Locale.US)
    private val timeFmt      = DateTimeFormatter.ofPattern("h:mm a",     Locale.US)
    private val isoDate      = DateTimeFormatter.ISO_LOCAL_DATE
    private val isoDateTime  = DateTimeFormatter.ISO_LOCAL_DATE_TIME

    // Tried in order; first successful parse wins
    private val DATE_FORMATS = listOf(
        DateTimeFormatter.ofPattern("dd-MM-yyyy",  Locale.US), // 25-04-2026  (export format)
        DateTimeFormatter.ISO_LOCAL_DATE,                       // 2026-04-25  (ISO / DB format)
        DateTimeFormatter.ofPattern("MM/dd/yyyy",  Locale.US), // 04/25/2026  (US)
        DateTimeFormatter.ofPattern("dd/MM/yyyy",  Locale.US), // 25/04/2026  (EU)
        DateTimeFormatter.ofPattern("yyyy/MM/dd",  Locale.US), // 2026/04/25
        DateTimeFormatter.ofPattern("d-MMM-yyyy",  Locale.US), // 25-Apr-2026
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US), // Apr 25, 2026
    )

    private fun parseDate(raw: String): LocalDate? {
        for (fmt in DATE_FORMATS) {
            runCatching { LocalDate.parse(raw.trim(), fmt) }.getOrNull()?.let { return it }
        }
        return null
    }

    // ── Mood mapping ──────────────────────────────────────────────────────────
    // Primary: DB enum names (JOYFUL, GOOD, OKAY, CALM, LOW)
    // Legacy fallback: rad, good, meh, bad, awful (old export format)

    fun parseMood(value: String): Mood {
        val v = value.trim()
        // Try DB enum name (JOYFUL, GOOD, …)
        runCatching { Mood.valueOf(v.uppercase(Locale.US)) }.getOrNull()?.let { return it }
        // Try mood label (rad, good, meh, bad, awful) — case-insensitive
        MoodUtils.allMoods().firstOrNull { it.label.equals(v, ignoreCase = true) }?.let { return it }
        return Mood.OKAY.also { Log.w(TAG, "Unknown mood value '$v', defaulting to OKAY") }
    }

    // ── Export ────────────────────────────────────────────────────────────────

    fun export(entries: List<JournalEntry>): String {
        Log.d(TAG, "export: starting export of ${entries.size} entries")
        val sb = StringBuilder()
        sb.appendLine("full_date\tdate\tweekday\ttime\tmood\tnote_title\tnote")
        for (entry in entries) {
            val date = runCatching { LocalDate.parse(entry.date, isoDate) }.getOrNull()
            val dt   = runCatching { LocalDateTime.parse(entry.createdAt, isoDateTime) }.getOrNull()

            val fullDate  = date?.format(fullDateFmt) ?: entry.date
            val shortDate = date?.format(shortDateFmt) ?: ""
            val weekday   = date?.dayOfWeek
                ?.getDisplayName(java.time.format.TextStyle.FULL, Locale.US) ?: ""
            val time      = dt?.format(timeFmt) ?: ""
            // mood = DB enum name; note_title = entry title; note = content
            val safeTitle = entry.title.replace("\t", " ").replace("\n", " ")
            val safeNote  = entry.content.replace("\t", " ").replace("\n", "\\n")

            val moodLabel = MoodUtils.fromName(entry.mood).label
            sb.appendLine("$fullDate\t$shortDate\t$weekday\t$time\t$moodLabel\t$safeTitle\t$safeNote")
        }
        Log.d(TAG, "export: finished, CSV length=${sb.length}")
        return sb.toString()
    }

    // ── Import ────────────────────────────────────────────────────────────────

    /**
     * Parses tab- or comma-separated CSV text and returns new [JournalEntry] objects.
     * Rows whose date (ISO) already appears in [existingDates] are skipped.
     */
    fun parse(csvText: String, existingDates: Set<String>): List<JournalEntry> {
        Log.d(TAG, "parse: input length=${csvText.length}, existingDates=${existingDates.size}")

        val lines = csvText.trim().lines()
        Log.d(TAG, "parse: total lines (incl. header)=${lines.size}")

        if (lines.size < 2) {
            Log.w(TAG, "parse: not enough lines, aborting")
            return emptyList()
        }

        val sep = detectSeparator(lines)
        Log.d(TAG, "parse: detected separator='${SEP_CANDIDATES.find { it.char == sep }?.label ?: sep}'")

        val header = lines[0].split(sep).map { it.trim().lowercase(Locale.US) }
        Log.d(TAG, "parse: header columns=$header")

        var idxFullDate  = header.indexOf("full_date")
        val idxNotTitle  = header.indexOf("note_title")
        val idxMood      = header.indexOf("mood")
        val idxNote      = header.indexOf("note")
        val idxTime      = header.indexOf("time")

        Log.d(TAG, "parse: column indices — full_date=$idxFullDate, note_title=$idxNotTitle, mood=$idxMood, note=$idxNote, time=$idxTime")

        if (idxFullDate == -1) {
            val tempIdxFullDate = header.indexOf("ï»¿full_date")
            if( tempIdxFullDate != -1) {
                idxFullDate = tempIdxFullDate
            }
            else {
                Log.e(TAG, "parse: 'full_date' column not found, aborting")
                return emptyList()
            }
        }

        val result = mutableListOf<JournalEntry>()
        var skippedBadDate = 0
        var skippedDuplicate = 0

        for ((lineNum, line) in lines.drop(1).withIndex()) {
            val rowNum = lineNum + 2 // 1-based, accounting for header
            if (line.isBlank()) {
                Log.d(TAG, "parse: row $rowNum — blank, skipping")
                continue
            }

            val cols = line.split(sep)
            fun col(i: Int) = if (i in cols.indices) cols[i].trim() else ""

            Log.d(TAG, "parse: row $rowNum — raw='$line'")
            Log.d(TAG, "parse: row $rowNum — cols(${cols.size})=$cols")

            // Date
            val rawDate = col(idxFullDate)
            val isoDateStr = parseDate(rawDate)?.format(isoDate)

            if (isoDateStr == null) {
                Log.w(TAG, "parse: row $rowNum — could not parse date '$rawDate', skipping")
                skippedBadDate++
                continue
            }
            Log.d(TAG, "parse: row $rowNum — date '$rawDate' → '$isoDateStr'")

            if (isoDateStr in existingDates) {
                Log.d(TAG, "parse: row $rowNum — date '$isoDateStr' already in DB, skipping")
                skippedDuplicate++
                continue
            }

            // Mood from mood column; note_title is the entry title
            val moodRaw = col(idxMood)
            val mood = parseMood(moodRaw)
            Log.d(TAG, "parse: row $rowNum — mood '$moodRaw' → ${mood.name}")

            // Title from note_title column
            val noteTitle = col(idxNotTitle)

            // Content: restore escaped newlines from our own export, then strip any HTML
            val note = col(idxNote).replace("\\n", "\n").htmlToText()
            Log.d(TAG, "parse: row $rowNum — note_title='$noteTitle', note length=${note.length}")

            // createdAt
            val createdAt = buildCreatedAt(rawDate, col(idxTime))
            Log.d(TAG, "parse: row $rowNum — createdAt='$createdAt'")

            val title = noteTitle.ifBlank {
                note.lines().firstOrNull()?.take(50)?.ifBlank { null } ?: "Journal entry"
            }

            result.add(
                JournalEntry(
                    title     = title,
                    content   = note,
                    mood      = mood.name,
                    tags      = "",
                    date      = isoDateStr,
                    createdAt = createdAt
                )
            )
            Log.d(TAG, "parse: row $rowNum — added entry title='$title'")
        }

        Log.d(TAG, "parse: done — imported=${result.size}, skippedBadDate=$skippedBadDate, skippedDuplicate=$skippedDuplicate")
        return result
    }

    // ── Separator detection ───────────────────────────────────────────────────

    private data class SepCandidate(val char: Char, val label: String)

    private val SEP_CANDIDATES = listOf(
        SepCandidate('\t',  "TAB"),
        SepCandidate(',',   "COMMA"),
        SepCandidate(';',   "SEMICOLON"),
        SepCandidate('|',   "PIPE"),
        SepCandidate(':',   "COLON"),
    )

    /**
     * Picks the separator that produces the most columns in the header AND the most
     * consistent column count across the first several data rows.
     *
     * Score = headerColumnCount × consistentRowCount
     * Ties are broken by whichever candidate appears first in [SEP_CANDIDATES].
     */
    private fun detectSeparator(lines: List<String>): Char {
        // Use header + up to 4 data rows as sample
        val sample = lines.take(5).filter { it.isNotBlank() }
        val header = sample.firstOrNull() ?: return ','

        var bestChar = ','
        var bestScore = 0

        for (candidate in SEP_CANDIDATES) {
            val headerCols = header.split(candidate.char).size
            if (headerCols <= 1) continue          // doesn't split the header at all

            val dataRows = sample.drop(1)
            val consistent = dataRows.count { it.split(candidate.char).size == headerCols }
            val score = headerCols * (consistent + 1) // +1 so header-only files still score

            Log.d(TAG, "detectSeparator: '${candidate.label}' → headerCols=$headerCols, consistent=$consistent, score=$score")

            if (score > bestScore) {
                bestScore = score
                bestChar  = candidate.char
            }
        }
        return bestChar
    }

    private fun buildCreatedAt(rawDate: String, rawTime: String): String {
        val date = parseDate(rawDate)
        if (date == null) {
            Log.e(TAG, "buildCreatedAt: could not parse date '$rawDate'")
            return DateUtils.nowString()
        }
        return try {
            val time = LocalTime.parse(rawTime, timeFmt)
            LocalDateTime.of(date, time).format(isoDateTime)
        } catch (e: Exception) {
            Log.w(TAG, "buildCreatedAt: could not parse time '$rawTime', using midnight: ${e.message}")
            date.atStartOfDay().format(isoDateTime)
        }
    }
}
