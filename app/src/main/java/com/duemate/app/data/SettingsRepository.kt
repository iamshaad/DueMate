package com.duemate.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "duemate_settings")

class SettingsRepository(private val context: Context) : SettingsProvider {
    private object K {
        val daily = intPreferencesKey("daily_minutes")
        val secondOn = booleanPreferencesKey("second_daily_on")
        val second = intPreferencesKey("second_daily_minutes")
        val dayBefore = stringPreferencesKey("day_before_minutes")
        val deadlineDay = stringPreferencesKey("deadline_day_minutes")
        val finalOffset = intPreferencesKey("final_offset")
        val repeat = intPreferencesKey("deadline_day_repeat")
        val snooze = intPreferencesKey("snooze_minutes")
        val sound = booleanPreferencesKey("sound")
        val vibration = booleanPreferencesKey("vibration")
        val alarmDayBefore = booleanPreferencesKey("alarm_day_before")
        val alarmDeadlineDay = booleanPreferencesKey("alarm_deadline_day")
        val overdue = stringPreferencesKey("overdue_frequency")
        val defReminders = booleanPreferencesKey("default_reminders")
        val defAlarm = booleanPreferencesKey("default_alarm")
        val defDeadline = intPreferencesKey("default_deadline_minutes")
        val zone = stringPreferencesKey("time_zone")
        val theme = stringPreferencesKey("theme")
        val aiOn = booleanPreferencesKey("ai_enabled")
        val aiUrl = stringPreferencesKey("ai_base_url")
        val aiModel = stringPreferencesKey("ai_model")
        val onboarding = booleanPreferencesKey("onboarding_done")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }

    override suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val next = transform(prefs.toSettings())
            prefs[K.daily] = next.dailyMinutes
            prefs[K.secondOn] = next.secondDailyEnabled
            prefs[K.second] = next.secondDailyMinutes
            prefs[K.dayBefore] = next.dayBeforeMinutes.joinToString(",")
            prefs[K.deadlineDay] = next.deadlineDayMinutes.joinToString(",")
            prefs[K.finalOffset] = next.finalOffsetMinutes
            prefs[K.repeat] = next.deadlineDayRepeatMinutes
            prefs[K.snooze] = next.snoozeMinutes
            prefs[K.sound] = next.soundEnabled
            prefs[K.vibration] = next.vibrationEnabled
            prefs[K.alarmDayBefore] = next.alarmDayBefore
            prefs[K.alarmDeadlineDay] = next.alarmDeadlineDay
            prefs[K.overdue] = next.overdueFrequency.name
            prefs[K.defReminders] = next.defaultRemindersEnabled
            prefs[K.defAlarm] = next.defaultAlarmStyle
            prefs[K.defDeadline] = next.defaultDeadlineMinutes
            prefs[K.zone] = next.timeZoneId
            prefs[K.theme] = next.themeMode.name
            prefs[K.aiOn] = next.aiEnabled
            prefs[K.aiUrl] = next.aiBaseUrl
            prefs[K.aiModel] = next.aiModel
            prefs[K.onboarding] = next.onboardingDone
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        fun list(s: String?, fallback: List<Int>) =
            s?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.filter { it in 0..1439 }?.distinct()?.sorted() ?: fallback
        return AppSettings(
            dailyMinutes = this[K.daily] ?: d.dailyMinutes,
            secondDailyEnabled = this[K.secondOn] ?: d.secondDailyEnabled,
            secondDailyMinutes = this[K.second] ?: d.secondDailyMinutes,
            dayBeforeMinutes = list(this[K.dayBefore], d.dayBeforeMinutes),
            deadlineDayMinutes = list(this[K.deadlineDay], d.deadlineDayMinutes),
            finalOffsetMinutes = this[K.finalOffset] ?: d.finalOffsetMinutes,
            deadlineDayRepeatMinutes = this[K.repeat] ?: d.deadlineDayRepeatMinutes,
            snoozeMinutes = this[K.snooze] ?: d.snoozeMinutes,
            soundEnabled = this[K.sound] ?: d.soundEnabled,
            vibrationEnabled = this[K.vibration] ?: d.vibrationEnabled,
            alarmDayBefore = this[K.alarmDayBefore] ?: d.alarmDayBefore,
            alarmDeadlineDay = this[K.alarmDeadlineDay] ?: d.alarmDeadlineDay,
            overdueFrequency = runCatching { OverdueFrequency.valueOf(this[K.overdue] ?: "") }.getOrDefault(d.overdueFrequency),
            defaultRemindersEnabled = this[K.defReminders] ?: d.defaultRemindersEnabled,
            defaultAlarmStyle = this[K.defAlarm] ?: d.defaultAlarmStyle,
            defaultDeadlineMinutes = this[K.defDeadline] ?: d.defaultDeadlineMinutes,
            timeZoneId = this[K.zone] ?: d.timeZoneId,
            themeMode = runCatching { ThemeMode.valueOf(this[K.theme] ?: "") }.getOrDefault(d.themeMode),
            aiEnabled = this[K.aiOn] ?: d.aiEnabled,
            aiBaseUrl = this[K.aiUrl] ?: d.aiBaseUrl,
            aiModel = this[K.aiModel] ?: d.aiModel,
            onboardingDone = this[K.onboarding] ?: d.onboardingDone,
        )
    }
}

/** API key for the optional AI provider. Stored encrypted on-device; never in source or DataStore. */
class SecretStore(context: Context) {
    private val prefs: SharedPreferences by lazy {
        // security-crypto 1.0.0 (stable) API: master key lives in the Android Keystore.
        @Suppress("DEPRECATION")
        val alias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        @Suppress("DEPRECATION")
        EncryptedSharedPreferences.create(
            "duemate_secrets", alias, context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun aiKey(): String? = runCatching { prefs.getString("ai_key", null) }.getOrNull()?.takeIf { it.isNotBlank() }
    fun setAiKey(value: String?) {
        runCatching { prefs.edit().apply { if (value.isNullOrBlank()) remove("ai_key") else putString("ai_key", value.trim()) }.apply() }
    }
}
