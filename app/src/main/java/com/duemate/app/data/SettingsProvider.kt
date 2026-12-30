package com.duemate.app.data

/** Anything that can hand out the current settings; lets the reminder logic be tested without Android. */
fun interface SettingsProvider {
    suspend fun current(): AppSettings
}
