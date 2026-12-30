package com.glarry.filemanager.core.design

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("Follow system"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED black"),
    MARK_LIGHT("Mark Warm (Light)"),
    MARK_DARK("Mark Espresso (Dark)")
}

/**
 * Persists the user's theme choice. [GlarryApp] calls [init] once; the flow is available
 * immediately so the very first frame already uses the right palette.
 */
object ThemePreferences {

    private const val PREFS_NAME = "glarry_preferences"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_DYNAMIC = "dynamic_color"

    private val _mode = MutableStateFlow(ThemeMode.SYSTEM)
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()

    private val _dynamicColor = MutableStateFlow(false)
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val store = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = store
            _mode.value = runCatching {
                ThemeMode.valueOf(store.getString(KEY_THEME, ThemeMode.SYSTEM.name)!!)
            }.getOrDefault(ThemeMode.SYSTEM)
            _dynamicColor.value = store.getBoolean(KEY_DYNAMIC, false)
        }
    }

    fun setMode(mode: ThemeMode) {
        if (_mode.value == mode) return
        _mode.value = mode
        prefs?.edit()?.putString(KEY_THEME, mode.name)?.apply()
    }

    /** Material You: derive the accent + surfaces from the user's wallpaper (Android 12+). */
    fun setDynamicColor(enabled: Boolean) {
        if (_dynamicColor.value == enabled) return
        _dynamicColor.value = enabled
        prefs?.edit()?.putBoolean(KEY_DYNAMIC, enabled)?.apply()
    }
}
