package com.duemate.app.data

import java.time.ZoneId

enum class OverdueFrequency(val label: String, val everyNDays: Int) {
    OFF("Off", 0),
    DAILY("Daily", 1),
    EVERY_3_DAYS("Every 3 days", 3),
}

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

/** Everything the user can tune. Times are minutes since local midnight. */
data class AppSettings(
    val dailyMinutes: Int = 9 * 60,
    val secondDailyEnabled: Boolean = false,
    val secondDailyMinutes: Int = 20 * 60,
    val dayBeforeMinutes: List<Int> = listOf(9 * 60, 14 * 60, 20 * 60),
    val deadlineDayMinutes: List<Int> = listOf(9 * 60, 14 * 60, 18 * 60),
    /** Extra reminder this many minutes before the deadline instant on the final day. 0 = off. */
    val finalOffsetMinutes: Int = 60,
    /** On the final day, repeat every N minutes after the last listed time until the deadline. 0 = off. */
    val deadlineDayRepeatMinutes: Int = 120,
    val snoozeMinutes: Int = 60,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    /** For alarm-style tasks: which days use the alarm sound. */
    val alarmDayBefore: Boolean = true,
    val alarmDeadlineDay: Boolean = true,
    val overdueFrequency: OverdueFrequency = OverdueFrequency.DAILY,
    val defaultRemindersEnabled: Boolean = true,
    val defaultAlarmStyle: Boolean = false,
    /** Cutoff assumed when a deadline has a date but no time. 23:59 by default. */
    val defaultDeadlineMinutes: Int = 23 * 60 + 59,
    /** Blank = use the device time zone. */
    val timeZoneId: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val aiEnabled: Boolean = false,
    val aiBaseUrl: String = "https://api.openai.com/v1",
    val aiModel: String = "gpt-4o-mini",
    val onboardingDone: Boolean = false,
) {
    fun zone(): ZoneId = runCatching {
        if (timeZoneId.isBlank()) ZoneId.systemDefault() else ZoneId.of(timeZoneId.trim())
    }.getOrElse { ZoneId.systemDefault() }

    companion object {
        const val OVERDUE_MAX_DAYS = 14
    }
}
