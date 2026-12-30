package com.duemate.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.duemate.app.DueMateApp
import com.duemate.app.data.AppSettings
import com.duemate.app.data.Backup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DueMateApp

    val settings = app.settingsRepository.settings
    fun hasAiKey(): Boolean = app.secrets.aiKey() != null

    /** Saves a setting and immediately re-plans every reminder so the change applies to existing tasks too. */
    fun update(transform: (AppSettings) -> AppSettings) = viewModelScope.launch {
        app.settingsRepository.update(transform)
        val s = app.settingsRepository.current()
        app.notifications.createDefaultChannels(s)
        app.coordinator.rescheduleAll()
    }

    fun setAiKey(key: String?) = app.secrets.setAiKey(key)

    fun sendTestNotification() = viewModelScope.launch { app.notifications.showTest(app.settingsRepository.current()) }

    fun export(uri: Uri, onDone: (String) -> Unit) = viewModelScope.launch {
        val msg = withContext(Dispatchers.IO) {
            runCatching {
                val json = Backup.export(app.tasks.all())
                app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
                "Backup saved."
            }.getOrElse { "Couldn't save the backup: ${it.message}" }
        }
        onDone(msg)
    }

    fun import(uri: Uri, onDone: (String) -> Unit) = viewModelScope.launch {
        val msg = withContext(Dispatchers.IO) {
            runCatching {
                val json = app.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                val incoming = Backup.parse(json)
                var added = 0
                incoming.forEach { t ->
                    if (app.tasks.findDuplicate(t.title, t.deadlineAt, t.sourceUrl) == null) {
                        val id = app.tasks.insert(t)
                        app.coordinator.onTaskChanged(id)
                        added++
                    }
                }
                "Imported $added task${if (added == 1) "" else "s"}" +
                    if (incoming.size > added) " (${incoming.size - added} duplicates skipped)." else "."
            }.getOrElse { "Import failed: ${it.message}" }
        }
        onDone(msg)
    }
}
