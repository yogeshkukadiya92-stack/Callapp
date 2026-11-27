package com.callflow.app.data.session

import android.content.Context

enum class ThemeMode { LIGHT, DARK }

/** Device appearance survives process restarts and signing out. */
class ThemePreferences(context: Context) {
    internal val preferences = context.applicationContext.getSharedPreferences("callflow_appearance", Context.MODE_PRIVATE)
    val currentMode: ThemeMode
        get() = when (preferences.getString("mode", null)) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.DARK.name -> ThemeMode.DARK
            // No choice saved yet: start in light mode.
            else -> ThemeMode.LIGHT
        }

    fun setMode(mode: ThemeMode) {
        preferences.edit().putString("mode", mode.name).apply()
    }
}
