# NightJournal — Project Documentation

## Table of Contents

1. [Project Overview](01-PROJECT-OVERVIEW.md) — features, tech stack, build config, file structure
2. [Architecture & Data Flow](02-ARCHITECTURE.md) — MVVM, navigation, View Binding, ViewModel lifecycle
3. [Data Layer](03-DATA-LAYER.md) — Room entities, DAO SQL queries, migrations, Repository
4. [UI Layer — Home & Calendar](04-UI-HOME.md) — HomeFragment, CalendarAdapter, EntryAdapter, search
5. [UI Layer — Entry Creation & Editing](05-UI-ENTRY.md) — NewEntryActivity, recording state machine, AI flow
6. [UI Layer — Voice Notes](06-UI-VOICE-NOTES.md) — VoiceNotesFragment, WaveformView, playback
7. [UI Layer — Profile & Settings](07-UI-PROFILE.md) — CSV export/import, theme switcher
8. [AI Features](08-AI-FEATURES.md) — GemmaEngine, AudioPreprocessor, IcsGenerator, model download
9. [Utilities](09-UTILITIES.md) — CsvManager, DateUtils, HtmlUtils, MoodUtils, ThemeManager
10. [Theming System](10-THEMING.md) — theme overlays, color resources, dark UI design
11. [**Complete Control Flow & Binding Guide**](11-CONTROL-FLOW.md) — every user action traced end-to-end

---

## Quick Start

NightJournal is a dark-themed Android journaling app built with:
- **Kotlin** · **Room** · **LiveData** · **Navigation Component** · **View Binding**
- **On-device AI** (Gemma 4 via LiteRT-LM) for voice transcription & calendar event extraction
- **5 color themes** (Purple, Blue, Green, Rose, Amber)

Minimum SDK: 26 (Android 8.0) · Target SDK: 36 · compileSdk: 36

---

## Where to Start Reading

| Goal | Start Here |
|------|-----------|
| Understand what the app does | [01-PROJECT-OVERVIEW.md](01-PROJECT-OVERVIEW.md) |
| Understand the overall architecture | [02-ARCHITECTURE.md](02-ARCHITECTURE.md) |
| Understand the database schema | [03-DATA-LAYER.md](03-DATA-LAYER.md) |
| Understand a specific screen | [04](04-UI-HOME.md) / [05](05-UI-ENTRY.md) / [06](06-UI-VOICE-NOTES.md) / [07](07-UI-PROFILE.md) |
| Understand how AI transcription works | [08-AI-FEATURES.md](08-AI-FEATURES.md) |
| Trace a user action step by step | [11-CONTROL-FLOW.md](11-CONTROL-FLOW.md) |
| Understand View Binding | [11-CONTROL-FLOW.md — Part 11](11-CONTROL-FLOW.md#part-11--view-binding-reference) |
| Understand LiveData/Observer pattern | [11-CONTROL-FLOW.md — Part 12](11-CONTROL-FLOW.md#part-12--livedata--observer-lifecycle) |
