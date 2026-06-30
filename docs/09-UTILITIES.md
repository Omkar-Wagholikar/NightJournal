# 9. Utilities

## CsvManager

**File:** `utils/CsvManager.kt`

A comprehensive import/export engine. Export produces a NightJournal-specific tab-separated format; import is resilient and handles many external CSV formats.

### Export

```kotlin
object CsvManager {
    fun export(entries: List<JournalEntry>): String {
        val sb = StringBuilder()

        // Header row
        sb.appendLine("full_date\tdate\tweekday\ttime\tmood\tnote_title\tnote")

        for (entry in entries) {
            val localDate = entry.getLocalDate()
            val createdAt = LocalDateTime.parse(entry.createdAt)

            val fullDate = localDate.format(DateTimeFormatter.ofPattern("dd-MM-yyyy"))
            val shortDate = localDate.format(DateTimeFormatter.ofPattern("dd-MMM"))
            val weekday = localDate.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
            val time = createdAt.format(DateTimeFormatter.ofPattern("h:mm a"))
            val mood = entry.parseMood().label    // "rad", "good", etc. (not enum name)

            // Escape tabs and newlines in content
            val title = entry.title.replace("\t", " ").replace("\n", " ")
            val note = entry.content.replace("\t", " ").replace("\n", "\\n")

            sb.appendLine("$fullDate\t$shortDate\t$weekday\t$time\t$mood\t$title\t$note")
        }

        return sb.toString()
    }
}
```

### Export Column Reference

| Column | Format | Example |
|--------|--------|---------|
| `full_date` | `dd-MM-yyyy` | `30-04-2026` |
| `date` | `dd-MMM` | `30-Apr` |
| `weekday` | Full day name | `Wednesday` |
| `time` | `h:mm a` | `10:30 PM` |
| `mood` | Mood label (not enum name) | `rad` |
| `note_title` | Entry title | `Productive day` |
| `note` | Entry content | `Finished the project\nFeeling good` |

**Newline escaping:** Content newlines are replaced with the literal string `\n`. On import, `\n` literals are restored as actual newlines. This keeps each entry on a single line in the CSV.

---

### Import: Separator Detection

The parser doesn't assume tab-separated input — it auto-detects:

```kotlin
private fun detectSeparator(lines: List<String>): Char {
    val candidates = listOf('\t', ',', ';', '|', ':')

    // Score each candidate: headerColumns × rows_where_count_matches_header
    val scored = candidates.map { sep ->
        val headerCols = lines.first().split(sep).size
        val consistentRows = lines.drop(1).take(4).count { line ->
            line.split(sep).size == headerCols
        }
        sep to (headerCols * consistentRows)
    }

    return scored.maxByOrNull { it.second }?.first ?: '\t'
}
```

**Algorithm:**
1. Count columns in the header row for each candidate separator
2. Check how many of the first 4 data rows have the same column count
3. Score = `headerColumnCount × consistentRowCount` (favors separators that produce consistent splits)
4. The separator with the highest score wins

For a NightJournal export (tab-separated, 7 columns):
- Tab: score = 7 × 4 = 28 ✓ wins
- Comma: score = 1 × 4 = 4 (tabs in content don't split on comma)

For a generic CSV (comma-separated, e.g., 5 columns):
- Comma: score = 5 × 4 = 20 ✓ wins
- Tab: score = 1 × 4 = 4

---

### Import: Date Parsing

Seven date formats tried in order (first successful parse wins):

```kotlin
private val DATE_FORMATS = listOf(
    DateTimeFormatter.ofPattern("dd-MM-yyyy"),     // NightJournal export: "30-04-2026"
    DateTimeFormatter.ISO_LOCAL_DATE,               // DB format: "2026-04-30"
    DateTimeFormatter.ofPattern("MM/dd/yyyy"),      // US: "04/30/2026"
    DateTimeFormatter.ofPattern("dd/MM/yyyy"),      // EU: "30/04/2026"
    DateTimeFormatter.ofPattern("yyyy/MM/dd"),      // ISO variant: "2026/04/30"
    DateTimeFormatter.ofPattern("d-MMM-yyyy"),      // "30-Apr-2026"
    DateTimeFormatter.ofPattern("MMM d, yyyy"),     // "Apr 30, 2026"
)

private fun parseDate(dateStr: String): LocalDate? {
    for (fmt in DATE_FORMATS) {
        try {
            return LocalDate.parse(dateStr.trim(), fmt)
        } catch (_: DateTimeParseException) {
            continue
        }
    }
    return null    // unrecognized format
}
```

---

### Import: Mood Parsing

```kotlin
private fun parseMood(moodStr: String): Mood {
    val s = moodStr.trim()
    // First: try enum name (e.g., "JOYFUL")
    Mood.values().find { it.name.equals(s, ignoreCase = true) }?.let { return it }
    // Second: try label (e.g., "rad")
    Mood.values().find { it.label.equals(s, ignoreCase = true) }?.let { return it }
    // Default: OKAY
    return Mood.OKAY
}
```

This handles both NightJournal's own export (which uses labels like "rad") and any external CSV that might use enum names.

---

### Import: Full Parse Flow

```kotlin
fun parse(csvText: String, existingDates: Set<String>): List<JournalEntry> {
    val lines = csvText.lines().filter { it.isNotBlank() }
    if (lines.size < 2) return emptyList()    // need header + at least 1 data row

    val sep = detectSeparator(lines)
    val headers = lines.first().split(sep).map { it.trim().lowercase() }
        .also { Log.d("CSV", "Headers: $it, separator: '$sep'") }

    // Map header names to column indices
    val idxDate  = headers.indexOfFirst { it.contains("full_date") || it.contains("date") }
    val idxMood  = headers.indexOfFirst { it == "mood" }
    val idxTitle = headers.indexOfFirst { it.contains("title") }
    val idxNote  = headers.indexOfFirst { it.contains("note") && !it.contains("title") }

    val results = mutableListOf<JournalEntry>()

    for ((lineNum, line) in lines.drop(1).withIndex()) {
        val cols = line.split(sep)
        if (cols.size <= maxOf(idxDate, idxMood, idxTitle, idxNote)) {
            Log.w("CSV", "Line $lineNum: not enough columns, skipping")
            continue
        }

        val dateStr = cols.getOrNull(idxDate)?.trim() ?: continue
        val date = parseDate(dateStr) ?: run {
            Log.w("CSV", "Line $lineNum: unrecognized date '$dateStr', skipping")
            return@run null
        } ?: continue

        val isoDate = date.toString()    // "2026-04-30"

        if (isoDate in existingDates) {
            Log.d("CSV", "Line $lineNum: date $isoDate already exists, skipping")
            continue
        }

        val moodStr  = cols.getOrNull(idxMood)?.trim() ?: "OKAY"
        val title    = cols.getOrNull(idxTitle)?.trim()?.replace("\\n", "\n") ?: ""
        val noteRaw  = cols.getOrNull(idxNote)?.trim() ?: ""
        val note     = noteRaw.replace("\\n", "\n")    // restore escaped newlines

        results.add(JournalEntry(
            title = title,
            content = note,
            mood = parseMood(moodStr).name,
            tags = "",
            date = isoDate,
            createdAt = "${isoDate}T00:00:00"    // no time info in CSV, default to midnight
        ))
    }

    Log.d("CSV", "Parsed ${results.size} new entries from ${lines.size - 1} data rows")
    return results
}
```

**Duplicate detection:** `existingDates` is a `Set<String>` passed in by the ViewModel. The `in` operator is O(1) for a HashSet. Entries with dates already in the database are silently skipped.

---

## DateUtils

**File:** `utils/DateUtils.kt`

```kotlin
object DateUtils {
    private val DATE_FORMATTER     = DateTimeFormatter.ISO_LOCAL_DATE
    private val DATETIME_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME
    private val MONTH_YEAR_FMT     = DateTimeFormatter.ofPattern("MMMM yyyy")
    private val SHORT_DATE_FMT     = DateTimeFormatter.ofPattern("MMM d")
    private val TIME_FMT           = DateTimeFormatter.ofPattern("h:mm a")

    fun todayString(): String = LocalDate.now().format(DATE_FORMATTER)
    fun nowString(): String   = LocalDateTime.now().format(DATETIME_FORMATTER)
        .let { it.substring(0, 19) }    // strip nanoseconds → "2026-04-30T22:14:00"

    fun formatMonthYear(ym: YearMonth): String =
        ym.atDay(1).format(MONTH_YEAR_FMT)    // "April 2026"
}
```

### `formatEntryMeta`

```kotlin
fun formatEntryMeta(dateStr: String, createdAtStr: String): String {
    val today = LocalDate.now()
    val entryDate = LocalDate.parse(dateStr, DATE_FORMATTER)
    val createdAt = LocalDateTime.parse(createdAtStr, DATETIME_FORMATTER)

    val dateLabel = when (entryDate) {
        today               -> "Today"
        today.minusDays(1)  -> "Yesterday"
        else                -> entryDate.format(SHORT_DATE_FMT)    // "Apr 23"
    }
    val timeLabel = createdAt.format(TIME_FMT)    // "10:30 PM"
    return "$dateLabel · $timeLabel"
}
```

**Examples:**
- Entry created today at 10:30 PM → `"Today · 10:30 PM"`
- Entry created yesterday at 7:12 AM → `"Yesterday · 7:12 AM"`
- Entry from April 23 at 9:00 AM → `"Apr 23 · 9:00 AM"`

### `calendarDaysForMonth`

```kotlin
fun calendarDaysForMonth(ym: YearMonth): List<LocalDate?> {
    val firstDay = ym.atDay(1)
    // dayOfWeek: Monday=1 ... Sunday=7 (ISO), convert to Sun=0..Sat=6
    val leadingBlanks = (firstDay.dayOfWeek.value % 7)    // Sun=0, Mon=1, ..., Sat=6
    val result = mutableListOf<LocalDate?>()

    // Leading nulls for empty cells before the 1st
    repeat(leadingBlanks) { result.add(null) }

    // Actual days
    for (day in 1..ym.lengthOfMonth()) {
        result.add(ym.atDay(day))
    }

    return result
}
```

**Example — April 2026 (starts on Wednesday):**
```
leadingBlanks = Wednesday.value (3) % 7 = 3
Result: [null, null, null, Apr1, Apr2, ... Apr30]
         Sun   Mon   Tue   Wed   Thu       Fri
```

The `% 7` converts ISO day-of-week (Mon=1, Sun=7) to Sun=0 grid indexing:
- Monday = 1 % 7 = 1 → 1 leading null
- Sunday = 7 % 7 = 0 → 0 leading nulls (starts at column 0)

---

## HtmlUtils

**File:** `utils/HtmlUtils.kt`

```kotlin
fun String.htmlToText(): String {
    // Fast path: no HTML tags present
    if (!contains('<')) return this

    var text = this
    text = text.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    text = text.replace("</p>", "\n\n", ignoreCase = true)

    // Android's Html.fromHtml handles remaining tags + entity decoding
    @Suppress("DEPRECATION")
    text = Html.fromHtml(text).toString()

    // Collapse 3+ consecutive newlines to 2
    text = text.replace(Regex("\n{3,}"), "\n\n")

    return text.trim()
}
```

**Processing steps in detail:**

1. **Fast path** — if the string has no `<`, it can't have HTML tags. Returns immediately (O(1) check). Most content from the entry editor won't have HTML unless it was imported from an HTML source.

2. **`<br>` → `\n`** — the regex `<br\s*/?>` handles `<br>`, `<br/>`, and `<br />` variants (XHTML-style)

3. **`</p>` → `\n\n`** — paragraph tags become blank-line separators

4. **`Html.fromHtml()`** — Android's built-in HTML parser that:
   - Strips all remaining tags (`<strong>`, `<em>`, `<span>`, etc.)
   - Decodes HTML entities (`&amp;` → `&`, `&lt;` → `<`, `&nbsp;` → space, etc.)

5. **Collapse newlines** — prevents triple-blank-line gaps from accumulated `</p>` + `<br>` combinations

### Use Cases in the App

- **`EntryAdapter.onBindViewHolder()`** — strips HTML before showing snippet text in cards
- **`NewEntryActivity` content field population** — strips HTML from stored content before setting in EditText (the EditText stores and displays plain text)

---

## MoodUtils

**File:** `utils/MoodUtils.kt`

Resolves mood enums to their actual display colors from Android's resource system.

### Why Not Use `Mood.colorRes` Directly?

The `Mood` enum has `colorRes: Int` and `bgColorRes: Int` fields, but they're set to `android.R.color.transparent`. This is legacy — the actual colors live in `res/values/colors.xml` and are retrieved by name (`R.color.mood_joyful`, etc.).

### `MoodStyle` Data Class

```kotlin
data class MoodStyle(
    val dotColor: Int,    // resolved ARGB integer (e.g., 0xFF8B5CF6.toInt() for JOYFUL)
    val bgColor: Int,     // resolved ARGB background integer
    val label: String     // display label (e.g., "rad")
)
```

The `dotColor` and `bgColor` are pre-resolved integers (not resource IDs). This is important — you can call `paint.color = style.dotColor` directly without another context call.

### `getStyle()`

```kotlin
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
```

`ContextCompat.getColor()` resolves the resource ID to a concrete ARGB integer, respecting the current theme and night mode configuration.

### Color Mapping Table

| Mood | Dot Color (approx) | Background Color (approx) |
|------|--------------------|--------------------------|
| JOYFUL | Purple `#8B5CF6` | Light purple `#2D1F4E` |
| GOOD | Green `#10B981` | Dark green `#1A3028` |
| OKAY | Amber `#F59E0B` | Dark amber `#3A2C0F` |
| CALM | Blue `#3B82F6` | Dark blue `#1A2540` |
| LOW | Red `#EF4444` | Dark red `#3A1A1A` |

(Exact values in `res/values/colors.xml`)

### `fromName()`

```kotlin
fun fromName(name: String): Mood =
    Mood.values().find { it.name.equals(name, ignoreCase = true) } ?: Mood.OKAY
```

Used in `CalendarAdapter.onBindViewHolder()` to convert the stored mood string from `moodMap` to a `Mood` enum for `getStyle()` lookup.

### `allMoods()`

```kotlin
fun allMoods(): List<Mood> = Mood.values().toList()
// Returns: [JOYFUL, GOOD, OKAY, CALM, LOW]
```

Used for rendering the mood legend and mood selection chips in order.

---

## ThemeManager

**File:** `utils/ThemeManager.kt`

```kotlin
object ThemeManager {
    private const val PREFS_NAME = "nj_prefs"
    private const val KEY_THEME  = "app_theme"

    enum class AppTheme(
        val themeResId: Int,
        val displayName: String,
        val swatchColor: Int
    ) {
        PURPLE(R.style.Theme_NightJournal_Purple, "Midnight", 0xFFA78BFA.toInt()),
        BLUE  (R.style.Theme_NightJournal_Blue,   "Ocean",    0xFF60A5FA.toInt()),
        GREEN (R.style.Theme_NightJournal_Green,  "Forest",   0xFF34D399.toInt()),
        ROSE  (R.style.Theme_NightJournal_Rose,   "Rose",     0xFFF472B6.toInt()),
        AMBER (R.style.Theme_NightJournal_Amber,  "Amber",    0xFFFCD34D.toInt()),
    }

    fun getTheme(context: Context): AppTheme {
        val name = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME, AppTheme.PURPLE.name)
        return AppTheme.values().find { it.name == name } ?: AppTheme.PURPLE
    }

    fun setTheme(context: Context, theme: AppTheme) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME, theme.name)
            .apply()
    }
}
```

### How `applyStyle` Works

In both `MainActivity` and `NewEntryActivity`:

```kotlin
override fun getTheme(): Resources.Theme =
    super.getTheme().also {
        it.applyStyle(ThemeManager.getTheme(this).themeResId, true)
    }
```

`applyStyle(resId, force = true)` overlays the specified style onto the theme:
- The manifest declares `android:theme="@style/Theme.NightJournal"` (the base dark theme)
- `getTheme()` is called by the system before `setContentView()`
- `applyStyle(..., true)` — the `true` parameter forces override even for attributes already defined by the manifest theme
- Without `force = true`, attributes already set by the manifest theme would not be overridden

This is the correct technique for runtime theme switching via overlays (as opposed to calling `setTheme()` which must be done before `setContentView()` and doesn't override previously-applied attributes in all cases).

### SharedPreferences Access Pattern

```kotlin
context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    .edit()
    .putString(KEY_THEME, theme.name)
    .apply()    // async commit (not .commit() which is synchronous)
```

`.apply()` writes to the preferences file asynchronously. This is preferred over `.commit()` (synchronous, blocks the calling thread) for non-critical settings like theme preference.
