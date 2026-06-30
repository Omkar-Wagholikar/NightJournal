# 1. Project Overview

## What is NightJournal?

NightJournal is a personal journaling Android application purpose-built for nighttime reflection. Its deep-dark UI — near-black backgrounds with mood-colored accents — reduces eye strain at night while creating a calming aesthetic. The app is fully self-contained: all data stays on-device, including the AI features (no cloud API calls are ever made).

The core philosophy is that a journal entry should be quick to create, expressive in mood, and optionally enriched with a voice recording that the app can transcribe and even extract calendar events from — all without leaving the app.

---

## Core Features

| Feature | Description |
|---------|-------------|
| **Mood Journal** | Write entries with mood tracking (5 levels), tags, and optional voice recordings |
| **Calendar Heatmap** | A monthly grid where each day is colored by the mood of that day's entry |
| **Voic

e Recording (In-Entry)** | Record and attach a voice note to a journal entry; recorded at 16 kHz PCM for AI compatibility |
| **Voice Notes (Standalone)** | Record standalone voice notes at 44.1 kHz AAC/M4A for efficient storage |
| **AI Transcription** | On-device speech-to-text using Gemma 4 E2B (~2.5 GB model via LiteRT-LM) |
| **Calendar Event Extraction** | AI reads the transcription and generates `.ics` calendar event files you can import into your calendar |
| **CSV Import/Export** | Full data portability: tab-separated export and flexible multi-format import |
| **5 Color Themes** | Purple (Midnight), Blue (Ocean), Green (Forest), Rose, Amber — user switchable at runtime |
| **Full-Text Search** | Search across titles, content, tags, and AI transcriptions |

---

## Mood System

NightJournal tracks one mood per journal entry. Moods are represented as an enum with a human-readable label and visual styling:

| Enum Value | Label | Intended Meaning |
|------------|-------|-----------------|
| `JOYFUL` | rad | Best possible mood |
| `GOOD` | good | Positive, above average |
| `OKAY` | meh | Neutral, neither good nor bad |
| `CALM` | bad | Low energy, melancholic |
| `LOW` | awful | Worst mood |

Each mood has:
- A **dot color** — used for text and foreground icons
- A **background color** — used for calendar day tiles and mood badge backgrounds
- An **emoji** character `✦` (same for all, stylized via color)

Mood colors are **theme-independent** — they stay constant regardless of which of the 5 color themes is selected. This is intentional: moods represent user emotion, not app styling.

---

## Tech Stack

| Component | Library / Version |
|-----------|------------------|
| Language | Kotlin 2.3.7 with KSP annotation processing |
| Build System | Android Gradle Plugin (AGP), Kotlin DSL build scripts |
| Compile SDK | 36 (Android 16) |
| Minimum SDK | 26 (Android 8.0 Oreo) |
| Target SDK | 36 |
| Architecture | MVVM — AndroidViewModel + Repository + Room |
| Dependency Injection | None — manual instantiation in each ViewModel |
| Database | Room 2.8.4 (SQLite wrapper) |
| Async | Kotlin Coroutines 1.7.3 + LiveData |
| Navigation | AndroidX Navigation Component 2.8.0 |
| View System | View Binding (XML layouts, no Jetpack Compose) |
| UI Framework | Material Design Components 1.12.0 |
| AI Runtime | LiteRT-LM 0.10.2 (Google's on-device LLM runtime) |
| AI Model | Gemma 4 E2B Instruction-Tuned (~2.5 GB, quantized) |

---

## Build Configuration

**File:** `app/build.gradle.kts`

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp") version "2.3.7"   // KSP for Room annotation processing
}

android {
    namespace = "com.example.nightjournal"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.example.nightjournal"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true     // Enables type-safe binding for all layouts
    }
}
```

**Key dependency highlights:**
- `room-compiler` uses `ksp()` (Kotlin Symbol Processing) instead of `kapt` for faster builds
- `litertlm-android:0.10.2` is the LiteRT-LM library — this is a large AAR (~30 MB) that includes the GPU/NPU inference engine
- All `lifecycle-*` libraries at 2.6.2 provide ViewModel, LiveData, and coroutine lifecycle scopes

---

## Permissions

**File:** `AndroidManifest.xml`

```xml
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.INTERNET" />
```

- **RECORD_AUDIO** — Required for both in-entry voice recording (`AudioRecord`) and standalone voice notes (`MediaRecorder`). This is a dangerous permission and must be granted by the user at runtime before recording starts.
- **INTERNET** — Required only for the one-time model download (2.5 GB Gemma 4 model from HuggingFace). Not needed for normal journaling.

**Native library declarations** (for LiteRT-LM GPU acceleration):
```xml
<uses-native-library android:name="libvndksupport.so" android:required="false" />
<uses-native-library android:name="libOpenCL.so"       android:required="false" />
```
Both are `required="false"` — the app works without GPU acceleration (falls back to CPU). These declarations let Android know the app can benefit from them if available.

---

## Application Components

### Activities

| Activity | Exported | Purpose |
|----------|----------|---------|
| `MainActivity` | `true` (launcher) | Host for navigation graph + bottom navigation + FAB |
| `NewEntryActivity` | `false` | Create or edit a journal entry |

Both activities use `windowSoftInputMode="adjustResize"` so the keyboard pushes content up instead of overlapping it.

### Fragments (inside MainActivity's NavHostFragment)

| Fragment | Nav Destination ID | Tab |
|----------|--------------------|-----|
| `HomeFragment` | `nav_home` | Home (calendar view, start destination) |
| `EntriesFragment` | `nav_entries` | Entries (full list + search) |
| `VoiceNotesFragment` | `nav_voice` | Voice (standalone recordings) |
| `ProfileFragment` | `nav_profile` | Profile (stats, themes, import/export) |

### Content Provider

```xml
<provider
    android:name="androidx.core.content.FileProvider"
    android:authorities="${applicationId}.fileprovider"
    android:grantUriPermissions="true" />
```

Used exclusively for sharing generated `.ics` calendar event files with external calendar apps. The FileProvider converts a private `cacheDir` file path into a safe, permission-gated `content://` URI.

---

## File Structure

```
app/src/main/java/com/example/nightjournal/
├── MainActivity.kt                    # Navigation host, FAB, theme application
├── data/
│   ├── JournalEntry.kt               # Room entity + Mood enum
│   ├── VoiceNote.kt                  # Room entity for standalone voice notes
│   ├── JournalDao.kt                 # All SQL queries as annotated interface
│   ├── JournalDatabase.kt            # Room DB singleton, migration definitions
│   └── JournalRepository.kt          # Thin data-access wrapper
├── ui/
│   ├── entry/
│   │   ├── NewEntryActivity.kt       # Create/edit entry: mood, title, content, tags, voice
│   │   ├── NewEntryViewModel.kt      # Recording state machine + AI transcription + save logic
│   │   └── RecordingBottomSheet.kt   # BottomSheetDialogFragment for recording controls
│   ├── home/
│   │   ├── HomeFragment.kt           # Calendar heatmap + recent entries
│   │   ├── HomeViewModel.kt          # Month navigation, mood map, search, day nav events
│   │   ├── CalendarAdapter.kt        # 7-column RecyclerView adapter for day tiles
│   │   ├── EntryAdapter.kt           # ListAdapter with DiffUtil for entry cards
│   │   └── EntriesFragment.kt        # Full entry list with search bar
│   ├── voice/
│   │   ├── VoiceNotesFragment.kt     # Standalone voice recording + playback screen
│   │   ├── VoiceNotesViewModel.kt    # MediaRecorder recording + playback state
│   │   ├── VoiceNoteAdapter.kt       # ListAdapter for saved voice note cards
│   │   ├── WaveformView.kt           # Custom View: live animated waveform bars
│   │   └── MiniWaveformView.kt       # Custom View: static decorative waveform bars
│   └── profile/
│       ├── ProfileFragment.kt        # Entry stats, CSV export/import, theme switcher
│       └── ProfileViewModel.kt       # CSV import logic
├── ai/
│   ├── AudioPreprocessor.kt          # WAV encoding, M4A decoding, resampling
│   ├── GemmaEngine.kt               # LiteRT-LM singleton wrapper
│   ├── IcsGenerator.kt              # iCal event generation and sanitization
│   └── ModelDownloadManager.kt      # 2.5 GB model download with progress Flow
└── utils/
    ├── CsvManager.kt                # CSV import/export with multi-format support
    ├── DateUtils.kt                 # Date formatting and calendar grid generation
    ├── HtmlUtils.kt                 # HTML → plain text string extension
    ├── MoodUtils.kt                 # Mood → color/style resolution
    ├── ThemeManager.kt              # Theme persistence and switching
    └── Icons.kt                     # (empty placeholder)

app/src/main/res/
├── layout/
│   ├── activity_main.xml            # BottomNavigationView + NavHostFragment + FAB
│   ├── activity_new_entry.xml       # Entry form: mood chips, fields, toolbar, voice
│   ├── fragment_home.xml            # Month nav + calendar grid + mood legend + recent entries
│   ├── fragment_entries.xml         # Search bar + full entries RecyclerView
│   ├── fragment_voice_notes.xml     # Recording card + saved notes list
│   ├── fragment_profile.xml         # Stats card + export/import + theme swatches
│   ├── bottom_sheet_recording.xml   # Recording controls: stop/pause/play/transcribe
│   ├── item_calendar_day.xml        # Single day tile: FrameLayout + bg + ring + number
│   ├── item_journal_entry.xml       # Entry card: mood badge + meta + title + snippet + tags
│   └── item_voice_note.xml          # Voice note card: play button + title + meta + mini waveform
├── navigation/
│   └── nav_graph.xml                # 4 fragment destinations, no actions (imperative nav)
├── values/
│   ├── colors.xml                   # All color definitions: moods, waves, text, tags
│   ├── themes.xml                   # Base + 5 theme variants
│   ├── attrs.xml                    # Custom theme attributes: bgSurface, colorPrimary, etc.
│   └── strings.xml                  # App name and other string resources
└── xml/
    ├── file_provider_paths.xml      # FileProvider path configuration for .ics sharing
    ├── backup_rules.xml             # Data backup rules
    └── data_extraction_rules.xml    # Data extraction rules
```

---

## Storage Layout

All user data is stored in the app's private storage — no SD card or external storage needed:

| Data Type | Location | Format |
|-----------|----------|--------|
| Journal entries & voice notes | `databases/night_journal.db` | SQLite (Room) |
| In-entry voice recordings | `files/entry_voice_*.wav` | 16 kHz mono PCM WAV |
| Standalone voice recordings | `files/voice_*.m4a` | 44.1 kHz stereo AAC M4A |
| AI model | `files/gemma-4-E2B-it.litertlm` | Proprietary LiteRT format (~2.5 GB) |
| Theme preference | `shared_prefs/nj_prefs.xml` | SharedPreferences key-value |
| Calendar export (temp) | `cache/events_*.ics` | iCalendar text format |
