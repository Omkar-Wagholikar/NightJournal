package com.example.nightjournal.utils

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.example.nightjournal.R

object ThemeManager {

    private const val PREFS = "nj_prefs"
    private const val KEY_THEME = "app_theme"
    private const val KEY_NIGHT = "night_mode"

    enum class NightMode(val delegateMode: Int, val displayName: String) {
        SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, "System"),
        LIGHT (AppCompatDelegate.MODE_NIGHT_NO,            "Light"),
        DARK  (AppCompatDelegate.MODE_NIGHT_YES,           "Dark")
    }

    enum class AppTheme(val themeResId: Int, val displayName: String, val swatchColor: Int) {
        PURPLE(R.style.Theme_NightJournal_Purple, "Classic",  0xFF08B74F.toInt()),
        BLUE  (R.style.Theme_NightJournal_Blue,   "Ocean",    0xFF1D4ED8.toInt()),
        GREEN (R.style.Theme_NightJournal_Green,  "Forest",   0xFF059669.toInt()),
        ROSE  (R.style.Theme_NightJournal_Rose,   "Rose",     0xFFBE185D.toInt()),
        AMBER (R.style.Theme_NightJournal_Amber,  "Amber",    0xFFB45309.toInt())
    }

    fun getTheme(context: Context): AppTheme {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_THEME, AppTheme.PURPLE.name) ?: return AppTheme.PURPLE
        return runCatching { AppTheme.valueOf(name) }.getOrDefault(AppTheme.PURPLE)
    }

    fun setTheme(context: Context, theme: AppTheme) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_THEME, theme.name).apply()
    }

    fun apply(activity: Activity) {
        activity.setTheme(getTheme(activity).themeResId)
    }

    fun getNightMode(context: Context): NightMode {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_NIGHT, NightMode.SYSTEM.name) ?: return NightMode.SYSTEM
        return runCatching { NightMode.valueOf(name) }.getOrDefault(NightMode.SYSTEM)
    }

    fun setNightMode(context: Context, mode: NightMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_NIGHT, mode.name).apply()
        AppCompatDelegate.setDefaultNightMode(mode.delegateMode)
    }

    /** Re-applies the persisted night mode — call once on app start. */
    fun applyNightMode(context: Context) {
        AppCompatDelegate.setDefaultNightMode(getNightMode(context).delegateMode)
    }
}
