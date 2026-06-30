# 10. Theming System

## Overview

NightJournal uses Android's **theme overlay** system. There is one base dark theme (`Theme.NightJournal`) declared in the manifest, and five overlay styles (`Theme.NightJournal.Purple`, `.Blue`, `.Green`, `.Rose`, `.Amber`) that override the accent color attributes. The base theme handles dark backgrounds and common styles; the overlay supplies the accent colors.

---

## Theme Application Chain

```
1. Android system reads manifest: android:theme="@style/Theme.NightJournal"
        │
        ▼
2. MainActivity.getTheme() called (before setContentView)
        │ super.getTheme() returns Resources.Theme with manifest theme applied
        │ .applyStyle(themeResId, force=true)  ← overlays user's choice
        ▼
3. setContentView(binding.root)
        │ All views inflate with the fully merged theme
        ▼
4. Views reference theme attributes (e.g., ?attr/colorPrimary, ?attr/bgSurface)
        │ Resolved from the merged theme at inflate time
        ▼
5. User changes theme → ThemeManager.setTheme() → requireActivity().recreate()
        │ Activity destroyed and recreated
        │ getTheme() called again with new themeResId
        ▼
6. All views reinflated with new theme
```

---

## Theme Definitions

### Base Theme

```xml
<!-- res/values/themes.xml -->
<style name="Theme.NightJournal" parent="Theme.MaterialComponents.DayNight.NoActionBar">
    <!-- Dark backgrounds -->
    <item name="android:windowBackground">@color/bg_deep</item>
    <item name="colorSurface">@color/bg_surface</item>
    <item name="colorBackground">@color/bg_deep</item>

    <!-- Default accent (purple) — overridden by overlay themes -->
    <item name="colorPrimary">@color/accent_purple</item>
    <item name="colorPrimaryVariant">@color/accent_purple_dark</item>
    <item name="colorSecondary">@color/accent_purple</item>

    <!-- Custom attribute -->
    <item name="bgSurface">@color/bg_surface</item>

    <!-- Typography -->
    <item name="android:textColorPrimary">@color/text_primary</item>
    <item name="android:textColorSecondary">@color/text_secondary</item>
    <item name="android:textColorHint">@color/text_hint</item>

    <!-- Bottom navigation -->
    <item name="bottomNavigationStyle">@style/BottomNav</item>
</style>
```

### Overlay Themes (one per color variant)

```xml
<!-- Purple overlay (Midnight) -->
<style name="Theme_NightJournal_Purple">
    <item name="colorPrimary">@color/accent_purple</item>
    <item name="colorPrimaryVariant">@color/accent_purple_dark</item>
    <item name="colorSecondary">@color/accent_purple</item>
    <item name="bgSurface">@color/surface_purple</item>
</style>

<!-- Blue overlay (Ocean) -->
<style name="Theme_NightJournal_Blue">
    <item name="colorPrimary">@color/accent_blue</item>
    <item name="colorPrimaryVariant">@color/accent_blue_dark</item>
    <item name="colorSecondary">@color/accent_blue</item>
    <item name="bgSurface">@color/surface_blue</item>
</style>

<!-- Green (Forest), Rose, Amber follow the same pattern -->
```

Each overlay defines only the attributes that differ. The base `Theme.NightJournal` provides everything else (dark backgrounds, typography, component styles).

---

## Custom Theme Attributes

```xml
<!-- res/values/attrs.xml -->
<declare-styleable name="NightJournalTheme">
    <attr name="bgSurface" format="color" />
</declare-styleable>
```

`bgSurface` is used for card/surface backgrounds that need to adapt to the active theme color. In `CalendarAdapter`:

```kotlin
val tv = TypedValue()
context.theme.resolveAttribute(R.attr.bgSurface, tv, true)
holder.vTileBg.background = tileBg(tv.data, cornerPx)
```

`resolveAttribute(attr, tv, true)` resolves the attribute from the current theme into `tv.data` (an ARGB integer). This is how theme-aware colors are applied in code (as opposed to XML `?attr/bgSurface`).

---

## Color Resources

### Background Colors (theme-independent base)

```xml
<!-- res/values/colors.xml -->
<color name="bg_deep">#0F0D1A</color>       <!-- near-black background -->
<color name="bg_surface">#1A1625</color>    <!-- card/surface background -->
```

### Mood Colors (fixed across all themes)

```xml
<color name="mood_joyful">#8B5CF6</color>
<color name="mood_joyful_bg">#2D1F4E</color>
<color name="mood_good">#10B981</color>
<color name="mood_good_bg">#1A3028</color>
<color name="mood_okay">#F59E0B</color>
<color name="mood_okay_bg">#3A2C0F</color>
<color name="mood_calm">#3B82F6</color>
<color name="mood_calm_bg">#1A2540</color>
<color name="mood_low">#EF4444</color>
<color name="mood_low_bg">#3A1A1A</color>
```

Mood colors are **not** theme attributes — they're fixed color resources. This intentional: moods represent the user's emotional state, not the app's styling. They remain constant regardless of which accent theme is active.

### Waveform Colors

```xml
<color name="wave_bright">#FFFFFF</color>      <!-- loud: bright white -->
<color name="wave_active">#B8A0E0</color>      <!-- normal: soft purple-white -->
<color name="wave_inactive">#3D3550</color>    <!-- quiet: dim dark purple -->
<color name="wave_saved">#6B5B9A</color>       <!-- static mini waveform: mid purple -->
```

### Text Colors

```xml
<color name="text_primary">#F0EAF8</color>     <!-- bright, main readable text -->
<color name="text_secondary">#9C8FC0</color>   <!-- dimmer supporting text -->
<color name="text_hint">#5A5278</color>        <!-- very subtle: placeholders -->
<color name="border_subtle">#2D2840</color>    <!-- light borders on chips/cards -->
```

### Tag Colors

```xml
<color name="tag_work_bg">#1E1E3A</color>
<color name="tag_work_text">#6B8CFF</color>
<color name="tag_sleep_bg">#1E2D2D</color>
<color name="tag_sleep_text">#4DB8B8</color>
```

---

## Component Styles

### Card Style (used for all CardView items)

```xml
<style name="NightJournalCard">
    <item name="cardCornerRadius">14dp</item>
    <item name="cardElevation">0dp</item>
    <item name="cardBackgroundColor">?attr/bgSurface</item>
</style>
```

- **14dp corners:** consistent rounded aesthetic
- **0dp elevation:** no drop shadow. Cards are distinguished from the background by color difference alone (dark surface on darker background). Elevation shadows look inconsistent on dark UIs.
- **`?attr/bgSurface`:** adapts to active theme

### EditText Style

```xml
<style name="NightJournalEditText">
    <item name="android:background">@drawable/bg_edit_text</item>
    <item name="android:textColor">@color/text_primary</item>
    <item name="android:textColorHint">@color/text_hint</item>
    <item name="android:paddingStart">12dp</item>
    <item name="android:paddingEnd">12dp</item>
    <item name="android:paddingTop">10dp</item>
    <item name="android:paddingBottom">10dp</item>
</style>
```

### Mood Box Style (applied programmatically)

Mood boxes don't have a static XML style because they need dynamic colors from MoodUtils. The GradientDrawable background is created in `setupMoodChips()`:

```kotlin
GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = 12 * density
    setColor(style.bgColor)
    if (selected) setStroke((2 * density).toInt(), style.dotColor)
}
```

---

## Dark Theme Design Principles

NightJournal is **dark-mode only** — there is no light theme. Key design decisions:

### 1. Layered Darkness
```
Background:  #0F0D1A  (near-black, slight purple tint)
Surface:     #1A1625  (slightly lighter, card backgrounds)
Elevated:    #251E35  (mood boxes, selected states)
```
Three tiers of darkness create visual hierarchy without any shadows.

### 2. No Elevation Shadows
All cards use `elevation="0dp"`. Shadows look wrong on dark backgrounds (they'd need to be lighter, not darker, which Android doesn't support by default). Color-based depth is used instead.

### 3. Saturated Accent Colors
Accent colors (mood colors, theme accents) are fully saturated (`#8B5CF6`, `#10B981`, etc.) to pop against the dark backgrounds. Light, washed-out colors would disappear.

### 4. Muted Text Hierarchy
```
Primary:    #F0EAF8  (95% white, slight purple tint) — main text
Secondary:  #9C8FC0  (desaturated purple)           — supporting text
Hint:       #5A5278  (very dark purple)             — placeholders
```
Pure `#FFFFFF` text on dark backgrounds causes eye strain. The slight purple tint integrates with the app palette.

### 5. Consistent Corner Radius
- Cards: 14dp
- Mood boxes: 12dp
- Calendar day tiles: 8dp
- Tag chips: 8dp (Material chip default)

---

## Theme Switching UX

When the user taps a different theme swatch in the Profile screen:

```
1. ThemeManager.setTheme(context, theme)
       │ Saves enum name to SharedPreferences synchronously (.apply())
       ▼
2. requireActivity().recreate()
       │ Android tears down the Activity:
       │   - onPause(), onStop(), onDestroy() called
       │   - Activity and Fragment instances destroyed
       │   - ViewModels SURVIVE (Activity.recreate() preserves ViewModels)
       ▼
3. Activity recreated: onCreate() called
       │ getTheme() called first
       │   super.getTheme() applies manifest base theme
       │   applyStyle(ThemeManager.getTheme(this).themeResId, true) applies new overlay
       ▼
4. setContentView() inflates all layouts with new theme colors
       ▼
5. Fragments reattach, observe same ViewModels (no data reload needed)
       ▼
6. User sees the new theme instantly
```

**ViewModels survive `recreate()`** — the `ViewModelStore` is preserved across configuration changes and `recreate()`. This means:
- All journal entry data stays loaded (no db re-query)
- Recording state is preserved (if recording was in progress — it shouldn't be from Profile, but theoretically)
- No "blinking" or reload spinner

The transition is seamless: the Activity recreates, the ViewModels provide data immediately, and the new theme colors are applied on the first draw.
