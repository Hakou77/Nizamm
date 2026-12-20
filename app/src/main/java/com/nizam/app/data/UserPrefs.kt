package com.nizam.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nizam.core.charging.ChargingModeController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

enum class WakeMode(val labelAr: String) {
    PRAYER("حسب مرسى الصلاة"),
    MANUAL("وقت يدوي"),
}

data class UserPrefsData(
    val adhanMidFocusBanner: Boolean = true,
    val coffeeCutoffTime: LocalTime? = LocalTime.of(14, 0),
    val wakeMode: WakeMode = WakeMode.PRAYER,
    val manualWakeTime: LocalTime = LocalTime.of(7, 0),
    val extraAllowedPackages: Set<String> = emptySet(),
    val lastFocusLabel: String = "",
    val lastFocusTargetMinutes: Int = 25,
    val recentTags: List<String> = emptyList(),
)

private val Context.nizamPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "nizam_user_prefs",
)

/**
 * Lightweight user preferences stored in DataStore (zero Room schema changes).
 * Stores only explicit user choices and recall of the user's own vocabulary —
 * never inferred schedules or suggestions.
 */
class UserPrefs(private val context: Context) {

    private object Keys {
        val ADHAN_MID_FOCUS = booleanPreferencesKey("adhan_mid_focus_banner")
        val COFFEE_CUTOFF = stringPreferencesKey("coffee_cutoff_time") // "HH:mm" or "" for none
        val WAKE_MODE = stringPreferencesKey("wake_mode")
        val MANUAL_WAKE = stringPreferencesKey("manual_wake_time")
        val EXTRA_ALLOWED = stringSetPreferencesKey("extra_allowed_packages")
        val LAST_FOCUS_LABEL = stringPreferencesKey("last_focus_label")
        val LAST_FOCUS_TARGET = intPreferencesKey("last_focus_target_minutes")
        val RECENT_TAGS = stringPreferencesKey("recent_tags") // newline-free semicolon list, newest first
    }

    val flow: Flow<UserPrefsData> = context.nizamPrefsDataStore.data.map { prefs ->
        val rawCutoff = prefs[Keys.COFFEE_CUTOFF]
        val cutoff = when (rawCutoff) {
            null -> LocalTime.of(14, 0)
            "" -> null
            else -> runCatching { LocalTime.parse(rawCutoff) }.getOrNull()
        }
        val mode = prefs[Keys.WAKE_MODE]
            ?.let { runCatching { WakeMode.valueOf(it) }.getOrNull() }
            ?: WakeMode.PRAYER
        val manualWake = prefs[Keys.MANUAL_WAKE]
            ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
            ?: LocalTime.of(7, 0)
        val tags = prefs[Keys.RECENT_TAGS]
            ?.split(';')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        UserPrefsData(
            adhanMidFocusBanner = prefs[Keys.ADHAN_MID_FOCUS] ?: true,
            coffeeCutoffTime = cutoff,
            wakeMode = mode,
            manualWakeTime = manualWake,
            extraAllowedPackages = prefs[Keys.EXTRA_ALLOWED].orEmpty(),
            lastFocusLabel = prefs[Keys.LAST_FOCUS_LABEL].orEmpty(),
            lastFocusTargetMinutes = prefs[Keys.LAST_FOCUS_TARGET] ?: 25,
            recentTags = tags,
        )
    }

    suspend fun read(): UserPrefsData = flow.first()

    suspend fun saveSettingsPrefs(
        adhanMidFocusBanner: Boolean,
        coffeeCutoffTime: LocalTime?,
        wakeMode: WakeMode,
        manualWakeTime: LocalTime,
        extraAllowedPackages: Set<String>,
    ) {
        val cleanPackages = extraAllowedPackages
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        context.nizamPrefsDataStore.edit { prefs ->
            prefs[Keys.ADHAN_MID_FOCUS] = adhanMidFocusBanner
            prefs[Keys.COFFEE_CUTOFF] = coffeeCutoffTime?.toString().orEmpty()
            prefs[Keys.WAKE_MODE] = wakeMode.name
            prefs[Keys.MANUAL_WAKE] = manualWakeTime.toString()
            prefs[Keys.EXTRA_ALLOWED] = cleanPackages
        }
    }

    suspend fun saveLastFocus(label: String, targetMinutes: Int) {
        val clean = label.trim()
        if (clean.isEmpty()) return
        context.nizamPrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_FOCUS_LABEL] = clean
            prefs[Keys.LAST_FOCUS_TARGET] = targetMinutes
        }
    }

    suspend fun recordTags(tags: List<String>) {
        val clean = tags.map { it.trim().replace(";", "") }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return
        context.nizamPrefsDataStore.edit { prefs ->
            val existing = prefs[Keys.RECENT_TAGS]
                ?.split(';')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val merged = (clean + existing).distinct().take(24)
            prefs[Keys.RECENT_TAGS] = merged.joinToString(";")
        }
    }

    companion object {
        fun resolveWakeOverride(date: LocalDate, zone: ZoneId, prefs: UserPrefsData): Instant? =
            if (prefs.wakeMode == WakeMode.MANUAL) {
                ChargingModeController.manualWakeInstant(date, prefs.manualWakeTime, zone)
            } else {
                null
            }
    }
}
