package com.duemate.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.duemate.app.data.AppSettings
import com.duemate.app.ui.AppNav
import com.duemate.app.ui.theme.DueMateTheme

/** Something the system asked us to do when opening the app. Consumed once by the navigation host. */
sealed interface LaunchEvent {
    val id: Long
    data class Shared(val text: String, override val id: Long = System.nanoTime()) : LaunchEvent
    data class OpenTask(val taskId: Long, override val id: Long = System.nanoTime()) : LaunchEvent
}

class MainActivity : ComponentActivity() {
    private var event by mutableStateOf<LaunchEvent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) event = parse(intent)
        val app = application as DueMateApp
        setContent {
            val settings by app.settingsRepository.settings.collectAsState(initial = AppSettings())
            DueMateTheme(settings.themeMode) {
                AppNav(event = event, onEventConsumed = { event = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parse(intent)?.let { event = it }
    }

    private fun parse(intent: Intent?): LaunchEvent? {
        intent ?: return null
        return when (intent.action) {
            ACTION_OPEN_TASK -> intent.getLongExtra(EXTRA_TASK_ID, -1).takeIf { it >= 0 }?.let { LaunchEvent.OpenTask(it) }
            Intent.ACTION_SEND -> {
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                // Browsers send the page title as the subject and the URL as the text; keep both.
                val combined = if (subject.isNotBlank() && !text.contains(subject)) "$subject\n$text" else text
                combined.takeIf { it.isNotBlank() }?.let { LaunchEvent.Shared(it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val parts = intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT)?.map { it.toString() }.orEmpty()
                parts.joinToString("\n").takeIf { it.isNotBlank() }?.let { LaunchEvent.Shared(it) }
            }
            Intent.ACTION_PROCESS_TEXT ->
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { LaunchEvent.Shared(it) }
            else -> null
        }
    }

    companion object {
        const val ACTION_OPEN_TASK = "com.duemate.app.action.OPEN_TASK"
        const val EXTRA_TASK_ID = "task_id"
    }
}
