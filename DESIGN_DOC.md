# Night Journal — UI Design Doc

Context for redesigning the app's UI. Night Journal is a native Android app (Kotlin,
XML layouts, Material Components — no Compose) for private night-time journaling with
voice notes, on-device AI transcription/mood-detection, and mood/activity stats.

## 1. Screens & navigation

Bottom nav (`BottomNavigationView`, 4 tabs, `bottom_nav_menu.xml`) + a center-docked
FAB that expands into a 3-way radial menu (yesterday / today / pick a date), all living
inside `activity_main.xml` on top of a `NavHostFragment`.

| Tab | Fragment | Purpose |
|---|---|---|
| Calendar | `HomeFragment` (`fragment_home.xml`) | Today hero card, month calendar, recent entries list |
| Entries | `EntriesFragment` (`fragment_entries.xml`) | Month nav, search bar, full entry list |
| Stats | `StatsFragment` (`fragment_stats.xml`) | Week/Month/Year chips, big count card, mood calendar heatmap, activity-button grid |
| Profile | `ProfileFragment` (`fragment_profile.xml`) | Avatar, streak stats, theme swatches, activity-button management, AI model/prompt settings, data export/import, about |

Not in bottom nav, pushed via nav graph or launched as activities:
- `NewEntryActivity` (`activity_new_entry.xml`) — mood picker, title, body, transcription block, tags, formatting toolbar, save
- `WeeklyRecapFragment` (`fragment_weekly_recap.xml`) — week picker calendar, insights (entries/avg mood/stability + distribution bar), AI-generated recap text
- `RecordingBottomSheet` (`bottom_sheet_recording.xml`) — modal bottom sheet: timer, waveform, transport controls, transcribe/extract-events actions
- `PrivacyPolicyActivity`
- Dialogs: `dialog_activity_button.xml` (create/edit an activity tag button), `dialog_entry_preview.xml`

Reusable list-item layouts: `item_journal_entry.xml`, `item_calendar_day.xml`,
`item_activity_button_grid.xml`, `item_activity_button_profile.xml`.

## 2. Current design language

**Style:** "FOSS United day mode" — light, flat, card-based, green accent. No dark
theme currently wired up (colors.xml comment says day mode; themes.xml only defines
light variants).

**Color tokens** (`res/values/colors.xml`, mirrored as theme attrs in `themes.xml`):
- Backgrounds: `bg_primary #F5F5F5` (page), `bg_secondary #FFFFFF` (cards), `bg_tertiary #EBEBEB`, `bg_surface #EEEEEE`, `bg_input #F9F9F9`
- Borders: `border_subtle/card/strong/nav` — all near-white greys (#E2E2E2–#EBEBEB), one `border_strong #CCCCCC`
- Text: `text_primary #0D0D0D`, `text_secondary #333`, `text_muted #666`, `text_hint #999`, `text_placeholder #BBB`
- Accent (brand): `accent #08B74F` (FOSS United green), `accent_light #0DCF5A`, `accent_dim #E8F7EE`, `accent_glow #06994A`
- Mood palette (5-point, each with a text + bg pair): joyful (purple), good (green), okay (amber), calm (blue), low (red) — see `mood_*` / `mood_*_bg`
- Tag palette: work (blue), sleep (purple), exercise (green) — same bg/text pairing pattern
- Waveform: inactive/active/bright/saved greys+green

**Theming system:** `Theme.NightJournal` is the base; `.Purple/.Blue/.Green/.Rose/.Amber`
variants swap `colorPrimary`/`colorSecondary` only (backgrounds stay identical across
all variants). Selected live in Profile via 5 tappable color swatches. This is the one
piece of "theming" the app already supports — a redesign should preserve or intentionally
replace this swatch-driven accent system.

**Typography:** No type scale/system — sizes are hand-picked per view (10sp section
labels up to 52sp stat numbers). Two font families in use: `sans-serif-medium` for
emphasis/headings, `monospace` for dates, timers, labels, and technical readouts (model
size/RAM, benchmark counts). No custom font files are bundled.

**Shape & elevation:** Cards are `MaterialCardView`, 18dp corner radius, 0dp elevation,
1dp `border_card` stroke — flat, bordered, not shadowed. Buttons/FAB use fully custom
drawables (`bg_stop_button`, `bg_record_button`, `bg_fab`, `bg_tool_btn(_accent)`,
`bg_icon_button`) rather than Material defaults. Section headers are 10–11sp uppercase
letter-spaced labels (`NightJournal.SectionHeader` style / ad-hoc equivalents).

**Key custom components (drawables, no code component library):**
- Radial 3-FAB "new entry" menu (yesterday / today / other day) with label chips
- Month calendar grid built as programmatic `LinearLayout` week-rows (Home, Stats, Recap all reimplement this independently — three near-duplicate calendar widgets)
- Voice recording bottom sheet with 7-bar waveform visualizer and record/stop/play transport
- Mood picker (5 boxes) and mood badges/chips throughout
- Stat "distribution bar" (segmented horizontal bar for mood breakdown) in Weekly Recap

## 3. Known rough edges (candidates to address in a redesign)

- Three independent hand-rolled calendar-grid implementations (Home, Stats, Weekly Recap) with slightly different styling (day-of-week casing MO/Mo, different cell sizes) — a single reusable calendar component would tighten consistency.
- No dark theme despite the app being explicitly a *night* journal.
- Typography is fully ad-hoc — no defined type scale/spacing scale (values are all bespoke dp/sp per screen).
- Mixed iconography sources: hashtag/mood chips vs. custom vector icons vs. monospace text buttons ("DOWNLOAD", "CHANGE", "›") used as tappable affordances instead of real buttons/icons.
- Profile screen is a long, undifferentiated single-column settings dump (appearance, activity buttons, AI model, HF token, AI prompts, benchmark logs, data export/import, about) — could benefit from grouping/visual hierarchy or being split up.

## 4. What to upload to Claude for the redesign

A bundle of every file that defines current visual design has been zipped at:

`/home/omkarwhagholikar/Downloads/playground/archive-NightJournal/design_bundle.zip`

Contents:
- `values/colors.xml`, `values/themes.xml`, `values/attrs.xml`, `values/strings.xml` — full color/theme/text tokens
- All `layout/*.xml` — every screen, dialog, bottom sheet, and list-item layout
- `menu/bottom_nav_menu.xml`
- All `drawable/*.xml` shape/vector definitions (buttons, cards, icons, waveform bars, etc.)

Also worth attaching alongside this doc, since XML layouts alone don't convey final
rendered appearance:
- **Screenshots of each of the 7 screens** (Home, Entries, Stats, Profile, New Entry, Weekly Recap, Recording sheet) in their current state — run the app and capture these; they're the fastest way for Claude to understand actual visual output (spacing, real card shadows/borders, real calendar rendering) versus what the XML implies.
- The app icon / splash asset (`drawable/ic_splash_logo.png`, `drawable/ic_splash_icon.xml`) if brand identity should carry into the new design.

This doc + the zip + screenshots should be enough for Claude to propose a redesign
that's grounded in the actual current implementation rather than guessing.
