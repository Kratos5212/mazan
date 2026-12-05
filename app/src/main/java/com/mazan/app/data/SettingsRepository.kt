package com.mazan.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mazan.app.domain.City
import com.mazan.app.domain.LawParams
import com.mazan.app.domain.RestConfig
import com.mazan.app.domain.RestMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalTime

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class AppSettings(
    val onboardingDone: Boolean = false,
    val creditPoints: Double = 2.25,
    val displayName: String = "",
    val geminiKey: String = "",
    val geminiModel: String = DEFAULT_MODEL,
    val restMode: RestMode = RestMode.SUNSET,
    val city: City = City.TEL_AVIV,
    val minutesBeforeSunset: Int = 20,
    val minutesAfterSunset: Int = 40,
    val fixedStartMinute: Int = 16 * 60,
    val fixedEndMinute: Int = 20 * 60,
    val includeHolidays: Boolean = true,
    val remindersEnabled: Boolean = true,
    val reminderHour: Int = 9,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val lawOverrides: Map<Int, LawParams> = emptyMap(),
    val primaryJobId: Long = 0,
) {
    fun restConfig() = RestConfig(
        mode = restMode, city = city, minutesBeforeSunset = minutesBeforeSunset,
        minutesAfterSunset = minutesAfterSunset,
        fixedStart = LocalTime.of(fixedStartMinute / 60, fixedStartMinute % 60),
        fixedEnd = LocalTime.of(fixedEndMinute / 60, fixedEndMinute % 60),
        includeHolidays = includeHolidays,
    )

    fun law(year: Int) = LawParams.forYear(year, lawOverrides)

    companion object {
        /** Google's alias that always points at the current free-tier Flash model. */
        const val DEFAULT_MODEL = "gemini-flash-latest"
    }
}

class SettingsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }

    private object K {
        val onboarding = booleanPreferencesKey("onboarding_done")
        val credit = doublePreferencesKey("credit_points")
        val name = stringPreferencesKey("display_name")
        val key = stringPreferencesKey("gemini_key")
        val model = stringPreferencesKey("gemini_model")
        val restMode = stringPreferencesKey("rest_mode")
        val city = stringPreferencesKey("city")
        val before = intPreferencesKey("min_before")
        val after = intPreferencesKey("min_after")
        val fixedStart = intPreferencesKey("fixed_start")
        val fixedEnd = intPreferencesKey("fixed_end")
        val holidays = booleanPreferencesKey("holidays")
        val reminders = booleanPreferencesKey("reminders")
        val reminderHour = intPreferencesKey("reminder_hour")
        val theme = stringPreferencesKey("theme")
        val law = stringPreferencesKey("law_overrides")
        val primaryJob = longPreferencesKey("primary_job")
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, def: E): E =
        this[key]?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: def

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            onboardingDone = p[K.onboarding] ?: d.onboardingDone,
            creditPoints = p[K.credit] ?: d.creditPoints,
            displayName = p[K.name] ?: d.displayName,
            geminiKey = p[K.key] ?: d.geminiKey,
            geminiModel = p[K.model]?.takeIf { it.isNotBlank() } ?: d.geminiModel,
            restMode = p.enum(K.restMode, d.restMode),
            city = p.enum(K.city, d.city),
            minutesBeforeSunset = p[K.before] ?: d.minutesBeforeSunset,
            minutesAfterSunset = p[K.after] ?: d.minutesAfterSunset,
            fixedStartMinute = p[K.fixedStart] ?: d.fixedStartMinute,
            fixedEndMinute = p[K.fixedEnd] ?: d.fixedEndMinute,
            includeHolidays = p[K.holidays] ?: d.includeHolidays,
            remindersEnabled = p[K.reminders] ?: d.remindersEnabled,
            reminderHour = p[K.reminderHour] ?: d.reminderHour,
            themeMode = p.enum(K.theme, d.themeMode),
            lawOverrides = p[K.law]?.let { runCatching { json.decodeFromString<Map<Int, LawParams>>(it) }.getOrNull() } ?: emptyMap(),
            primaryJobId = p[K.primaryJob] ?: 0,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(current())
        context.dataStore.edit { p ->
            p[K.onboarding] = next.onboardingDone
            p[K.credit] = next.creditPoints
            p[K.name] = next.displayName
            p[K.key] = next.geminiKey
            p[K.model] = next.geminiModel
            p[K.restMode] = next.restMode.name
            p[K.city] = next.city.name
            p[K.before] = next.minutesBeforeSunset
            p[K.after] = next.minutesAfterSunset
            p[K.fixedStart] = next.fixedStartMinute
            p[K.fixedEnd] = next.fixedEndMinute
            p[K.holidays] = next.includeHolidays
            p[K.reminders] = next.remindersEnabled
            p[K.reminderHour] = next.reminderHour
            p[K.theme] = next.themeMode.name
            p[K.law] = json.encodeToString(next.lawOverrides)
            p[K.primaryJob] = next.primaryJobId
        }
    }
}
