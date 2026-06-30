# 3. Data Layer

## Overview

The data layer consists of four files: two Room entity classes, one DAO interface, and one Repository class. Room generates the actual SQLite implementation from these at compile time using KSP (Kotlin Symbol Processing).

```
Application Code
      │ calls
      ▼
JournalRepository          (wraps DAO, exposes clean API)
      │ delegates to
      ▼
JournalDao                 (Room-generated SQLite implementation)
      │ queries
      ▼
night_journal.db           (SQLite file in app's private storage)
      ├── journal_entries  (table)
      └── voice_notes      (table)
```

---

## Database: `JournalDatabase`

**File:** `data/JournalDatabase.kt`

```kotlin
@Database(
    entities = [JournalEntry::class, VoiceNote::class],
    version = 3,
    exportSchema = false       // don't write schema.json files during build
)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao
    ...
}
```

### Configuration

| Property | Value |
|----------|-------|
| File name | `night_journal.db` |
| Current version | 3 |
| Entities | `JournalEntry`, `VoiceNote` |
| Schema export | Disabled |
| Fallback migration | Destructive (data loss if migration path missing) |

### Migration History

```
Version 1  ──► Version 2 : ADD COLUMN voiceNotePath TEXT
Version 2  ──► Version 3 : ADD COLUMN transcribedText TEXT
```

```kotlin
private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "ALTER TABLE journal_entries ADD COLUMN voiceNotePath TEXT"
        )
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "ALTER TABLE journal_entries ADD COLUMN transcribedText TEXT"
        )
    }
}
```

Both new columns are nullable (`TEXT` without `NOT NULL`), so existing rows automatically get `NULL` for the new column — no default value needed.

`fallbackToDestructiveMigration()` is the safety net: if a user has a version that's too old and no migration path exists, Room destroys and recreates the database rather than crashing. For a personal journaling app this is acceptable, but means users could lose data on a major schema change with no migration path.

### Singleton Pattern (Thread-Safe)

```kotlin
@Volatile
private var INSTANCE: JournalDatabase? = null

fun getInstance(context: Context): JournalDatabase =
    INSTANCE ?: synchronized(this) {
        INSTANCE ?: Room.databaseBuilder(
            context.applicationContext,      // use app context, not activity context
            JournalDatabase::class.java,
            "night_journal.db"
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .fallbackToDestructiveMigration()
            .build()
            .also { INSTANCE = it }
    }
```

**Why `context.applicationContext`?** Activity/Fragment contexts have lifecycles tied to their UI. Passing them to a long-lived singleton would prevent garbage collection of the activity after rotation. `applicationContext` lives for the entire process lifetime.

**Why `@Volatile`?** JVM caches field values in thread-local CPU registers. Without `@Volatile`, thread A could write `INSTANCE` but thread B might still read the old cached `null`. `@Volatile` ensures writes are immediately visible to all threads.

**Double-checked locking explained:**
```kotlin
INSTANCE ?: synchronized(this) {   // outer check: fast path, no lock needed if already initialized
    INSTANCE ?: build().also { INSTANCE = it }  // inner check: handles race where two threads both passed outer check
}
```

---

## Entity: `JournalEntry`

**File:** `data/JournalEntry.kt`  
**Table name:** `journal_entries`

```kotlin
@Entity(tableName = "journal_entries")
data class JournalEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val mood: String,
    val tags: String,
    val date: String,
    val createdAt: String,
    val voiceNotePath: String? = null,
    val transcribedText: String? = null
)
```

### Column Details

| Column | SQLite Type | Nullable | Description |
|--------|-------------|----------|-------------|
| `id` | `INTEGER` | No (PK) | Auto-incremented primary key. `Long` in Kotlin. |
| `title` | `TEXT` | No | Entry title. Either user-typed or derived from content (first line) |
| `content` | `String` | No | Full text body. May contain `**bold**`, `_italic_`, `# Heading` markdown-style formatting |
| `mood` | `TEXT` | No | Enum name as string: `"JOYFUL"`, `"GOOD"`, `"OKAY"`, `"CALM"`, `"LOW"` |
| `tags` | `TEXT` | No | Comma-separated tag list: `"work,sleep,gratitude"`. Empty string if no tags |
| `date` | `TEXT` | No | ISO-8601 date: `"2026-04-30"`. One entry per date (enforced by app logic, not DB constraint) |
| `createdAt` | `TEXT` | No | ISO-8601 datetime: `"2026-04-30T22:14:00"`. Used for sorting and time display |
| `voiceNotePath` | `TEXT` | Yes | Absolute filesystem path to `.wav` file, or `null` |
| `transcribedText` | `TEXT` | Yes | AI-generated transcription text, or `null` |

### Helper Methods

```kotlin
// Safely converts the stored mood string to its enum.
// Returns OKAY if the stored value is unrecognized (defensive).
fun parseMood(): Mood = Mood.values().find { it.name == mood } ?: Mood.OKAY

// Splits the comma-separated tag string and removes blank entries.
// Returns empty list if tags is blank.
fun getTagList(): List<String> = tags.split(",").filter { it.isNotBlank() }

// Parses the ISO date string to java.time.LocalDate.
fun getLocalDate(): LocalDate = LocalDate.parse(date)
```

---

## The Mood Enum

**File:** `data/JournalEntry.kt` (defined in the same file as `JournalEntry`)

```kotlin
enum class Mood(
    val label: String,    // display text on mood chips
    val emoji: String,    // always "✦" — same character, different colors
    val colorRes: Int,    // legacy: set to android.R.color.transparent
    val bgColorRes: Int   // legacy: set to android.R.color.transparent
) {
    JOYFUL("rad",   "✦", android.R.color.transparent, android.R.color.transparent),
    GOOD  ("good",  "✦", android.R.color.transparent, android.R.color.transparent),
    OKAY  ("meh",   "✦", android.R.color.transparent, android.R.color.transparent),
    CALM  ("bad",   "✦", android.R.color.transparent, android.R.color.transparent),
    LOW   ("awful", "✦", android.R.color.transparent, android.R.color.transparent),
}
```

**Important:** `colorRes` and `bgColorRes` are vestigial fields set to transparent. Actual colors are resolved at runtime by `MoodUtils.getStyle(context, mood)` which looks up theme-aware color resources (`R.color.mood_joyful`, etc.). See `09-UTILITIES.md` for details.

---

## Entity: `VoiceNote`

**File:** `data/VoiceNote.kt`  
**Table name:** `voice_notes`

```kotlin
@Entity(tableName = "voice_notes")
data class VoiceNote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val createdAt: String
)
```

### Column Details

| Column | SQLite Type | Nullable | Description |
|--------|-------------|----------|-------------|
| `id` | `INTEGER` | No (PK) | Auto-incremented primary key |
| `title` | `TEXT` | No | User-provided name. Defaults to `"Voice note"` if empty |
| `filePath` | `TEXT` | No | Absolute path to `.m4a` file in `context.filesDir` |
| `durationMs` | `INTEGER` | No | Recording duration in milliseconds. Stored as `Long` mapped to `INTEGER` |
| `createdAt` | `TEXT` | No | ISO-8601 datetime string |

### Helper Method

```kotlin
// Formats duration as human-readable string.
// 62000 ms → "1m 2s"
// 45000 ms → "45s"
fun formattedDuration(): String {
    val totalSec = durationMs / 1000
    val mins = totalSec / 60
    val secs = totalSec % 60
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}
```

**Note:** `VoiceNote` is a standalone entity, separate from `JournalEntry`. In-entry voice recordings are stored as file paths on the `JournalEntry` itself (`voiceNotePath` column), not as `VoiceNote` records. The `voice_notes` table is only for the standalone Voice Notes tab.

---

## DAO: `JournalDao`

**File:** `data/JournalDao.kt`

The DAO (Data Access Object) is an interface annotated with `@Dao`. Room generates the implementation class at compile time. All database operations go through this interface.

```kotlin
@Dao
interface JournalDao {
    // ... methods
}
```

### Journal Entry Operations

#### Insert / Update / Delete

```kotlin
@Insert(onConflict = OnConflictStrategy.REPLACE)
suspend fun insertEntry(entry: JournalEntry): Long
```
- Uses `REPLACE` strategy: if a row with the same `id` exists, it's deleted and re-inserted with new values. This allows a single `insert()` call for both new entries and updates.
- Returns the `rowid` of the inserted row (which equals the entry's `id` since it's the primary key).
- `suspend` — must be called from a coroutine. Room automatically dispatches to a background thread.

```kotlin
@Update
suspend fun updateEntry(entry: JournalEntry)

@Delete
suspend fun deleteEntry(entry: JournalEntry)
```
`@Update` and `@Delete` match rows by primary key (`id`). If no matching row exists, they do nothing.

#### Reactive Queries (return LiveData)

```kotlin
@Query("SELECT * FROM journal_entries ORDER BY createdAt DESC")
fun getAllEntries(): LiveData<List<JournalEntry>>

@Query("SELECT * FROM journal_entries ORDER BY createdAt DESC LIMIT 10")
fun getRecentEntries(): LiveData<List<JournalEntry>>
```

These return `LiveData<List<JournalEntry>>`, **not** `suspend fun`. Room keeps these queries active — when any row in `journal_entries` changes (insert, update, delete), Room invalidates the query and emits a new list to all active observers. This is the core of the app's reactive update model.

#### One-Shot Queries (suspend, return value directly)

```kotlin
@Query("SELECT * FROM journal_entries WHERE date = :date LIMIT 1")
suspend fun getEntryForDate(date: String): JournalEntry?

@Query("SELECT * FROM journal_entries WHERE id = :id")
suspend fun getEntryById(id: Long): JournalEntry?

@Query("SELECT date FROM journal_entries")
suspend fun getAllDates(): List<String>
```

These are `suspend` functions — they run once and return. Used for:
- `getEntryForDate`: checking if a calendar day has an existing entry before navigating
- `getEntryById`: loading an existing entry for editing
- `getAllDates`: getting all dates for CSV import duplicate detection

#### Calendar Mood Query

```kotlin
@Query("SELECT date, mood FROM journal_entries WHERE date BETWEEN :startDate AND :endDate")
suspend fun parseMoodMapForMonth(startDate: String, endDate: String): List<DateMoodPair>
```

This is a projection query — it only fetches `date` and `mood` columns (not full entry data). The `BETWEEN` operator works on ISO date strings because ISO format sorts lexicographically. For example, `'2026-04-01' BETWEEN '2026-04-01' AND '2026-04-30'` works correctly.

The result is a `List<DateMoodPair>`:
```kotlin
data class DateMoodPair(
    val date: String,   // "2026-04-15"
    val mood: String    // "GOOD"
)
```

The Repository converts this to `Map<String, String>` for O(1) lookups during calendar rendering.

#### Full-Text Search

```kotlin
@Query("""
    SELECT * FROM journal_entries
    WHERE title          LIKE '%' || :query || '%'
       OR content        LIKE '%' || :query || '%'
       OR tags           LIKE '%' || :query || '%'
       OR transcribedText LIKE '%' || :query || '%'
    ORDER BY createdAt DESC
""")
fun searchEntries(query: String): LiveData<List<JournalEntry>>
```

Uses SQLite `LIKE` with wildcard prefix and suffix (`%`). This performs a substring search across four columns. The `||` operator is SQLite string concatenation. The search is case-insensitive by default (SQLite's `LIKE` ignores case for ASCII characters).

**Note:** This is not full-text search (FTS5 virtual table) but a simple `LIKE` scan. For a personal journal with hundreds of entries, this is fast enough.

### Voice Note Operations

```kotlin
@Insert(onConflict = OnConflictStrategy.REPLACE)
suspend fun insertVoiceNote(note: VoiceNote): Long

@Delete
suspend fun deleteVoiceNote(note: VoiceNote)

@Query("SELECT * FROM voice_notes ORDER BY createdAt DESC")
fun getAllVoiceNotes(): LiveData<List<VoiceNote>>
```

Same patterns as entry operations: LiveData for reactive list, suspend for one-shot operations.

---

## Repository: `JournalRepository`

**File:** `data/JournalRepository.kt`

```kotlin
class JournalRepository(context: Context) {

    private val dao = JournalDatabase.getInstance(context).journalDao()

    // Reactive LiveData — observed in ViewModels
    val allEntries: LiveData<List<JournalEntry>> = dao.getAllEntries()
    val recentEntries: LiveData<List<JournalEntry>> = dao.getRecentEntries()
    val allVoiceNotes: LiveData<List<VoiceNote>> = dao.getAllVoiceNotes()

    // One-shot suspend functions
    suspend fun insert(entry: JournalEntry): Long = dao.insertEntry(entry)
    suspend fun update(entry: JournalEntry) = dao.updateEntry(entry)
    suspend fun delete(entry: JournalEntry) = dao.deleteEntry(entry)

    suspend fun getEntryForDate(date: String): JournalEntry? = dao.getEntryForDate(date)
    suspend fun getEntryById(id: Long): JournalEntry? = dao.getEntryById(id)
    suspend fun getAllDates(): List<String> = dao.getAllDates()

    // Returns Map<dateString, moodName> for O(1) calendar lookups
    suspend fun parseMoodMapForMonth(startDate: String, endDate: String): Map<String, String> =
        dao.parseMoodMapForMonth(startDate, endDate).associate { it.date to it.mood }

    // Search — reactive LiveData
    fun searchEntries(query: String): LiveData<List<JournalEntry>> = dao.searchEntries(query)

    suspend fun insertVoiceNote(note: VoiceNote): Long = dao.insertVoiceNote(note)
    suspend fun deleteVoiceNote(note: VoiceNote) = dao.deleteVoiceNote(note)
}
```

**What does the Repository add over the DAO?**

1. **Context isolation**: ViewModels call `JournalRepository(application)` — they never deal with `JournalDatabase.getInstance()` directly
2. **Projection transformation**: `parseMoodMapForMonth` converts `List<DateMoodPair>` to `Map<String, String>`. The DAO returns a list (SQL result set), the Repository exposes the more useful data structure
3. **Single point of change**: If the database implementation changes, only the Repository needs updating, not every ViewModel

---

## Data Type Conventions

| Data Type | Kotlin Type | SQLite Type | Format Example |
|-----------|-------------|-------------|----------------|
| Entry ID | `Long` | `INTEGER` | `42` |
| Date | `String` | `TEXT` | `"2026-04-30"` |
| DateTime | `String` | `TEXT` | `"2026-04-30T22:14:00"` |
| Mood | `String` | `TEXT` | `"JOYFUL"` |
| Tags | `String` | `TEXT` | `"work,sleep"` |
| File path | `String?` | `TEXT` | `"/data/user/0/.../entry_voice_123.wav"` |
| Duration | `Long` | `INTEGER` | `62000` (ms) |

Room uses its built-in type adapters: `Long`↔`INTEGER`, `String`↔`TEXT`. No custom `@TypeConverter` classes are needed because no complex types (Date objects, lists) are stored as columns directly.

---

## Why Strings for Dates?

ISO-8601 date strings (`"2026-04-30"`) sort lexicographically in the same order as chronologically. The SQL query `WHERE date BETWEEN '2026-04-01' AND '2026-04-30'` works correctly without any custom type converter or date parsing in SQL. The tradeoff is that date arithmetic must happen in Kotlin (`java.time.LocalDate`) rather than SQL.
