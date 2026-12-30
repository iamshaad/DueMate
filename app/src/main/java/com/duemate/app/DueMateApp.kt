package com.duemate.app

import android.app.Application
import com.duemate.app.data.AppDatabase
import com.duemate.app.data.SecretStore
import com.duemate.app.data.SettingsRepository
import com.duemate.app.data.TaskRepository
import com.duemate.app.extraction.DeadlineExtractor
import com.duemate.app.extraction.UrlFetcher
import com.duemate.app.reminders.AndroidAlarmBackend
import com.duemate.app.reminders.MaintenanceWorker
import com.duemate.app.reminders.NotificationHelper
import com.duemate.app.reminders.ReminderCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Hand-rolled service locator: small enough that a DI framework would only add build time. */
class DueMateApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var database: AppDatabase; private set
    lateinit var tasks: TaskRepository; private set
    lateinit var settingsRepository: SettingsRepository; private set
    lateinit var secrets: SecretStore; private set
    lateinit var notifications: NotificationHelper; private set
    lateinit var alarmBackend: AndroidAlarmBackend; private set
    lateinit var coordinator: ReminderCoordinator; private set
    val extractor = DeadlineExtractor()
    val fetcher = UrlFetcher()

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.build(this)
        tasks = TaskRepository(database.taskDao())
        settingsRepository = SettingsRepository(this)
        secrets = SecretStore(this)
        notifications = NotificationHelper(this)
        alarmBackend = AndroidAlarmBackend(this)
        coordinator = ReminderCoordinator(
            store = tasks,
            settings = settingsRepository,
            alarms = alarmBackend,
            canScheduleExact = { alarmBackend.canScheduleExact() },
        )
        appScope.launch {
            notifications.createDefaultChannels(settingsRepository.current())
            coordinator.rescheduleAll() // covers process restarts and app updates
        }
        MaintenanceWorker.enqueue(this)
    }
}
