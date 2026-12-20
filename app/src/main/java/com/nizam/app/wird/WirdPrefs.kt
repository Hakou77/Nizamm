package com.nizam.app.wird

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nizam.core.wird.WirdReminderKey
import kotlinx.coroutines.flow.first
import java.time.LocalDate

private val Context.wirdPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "nizam_wird_prefs",
)

/**
 * Tracks delivered (wirdId, date) reminder keys atomically so a reminder fires
 * at most once even across retries or process restarts.
 */
class WirdPrefs(private val context: Context) {

    private object Keys {
        val DELIVERED = stringSetPreferencesKey("delivered_keys")
    }

    private fun encode(key: WirdReminderKey): String = "${key.wirdId}|${key.date}"

    private fun decode(raw: String): WirdReminderKey? {
        val idx = raw.lastIndexOf('|')
        if (idx <= 0 || idx == raw.lastIndex) return null
        val id = raw.substring(0, idx)
        val date = runCatching { LocalDate.parse(raw.substring(idx + 1)) }.getOrNull() ?: return null
        return WirdReminderKey(id, date)
    }

    suspend fun deliveredKeys(): Set<WirdReminderKey> {
        val raw = context.wirdPrefsDataStore.data.first()[Keys.DELIVERED].orEmpty()
        return raw.mapNotNull(::decode).toSet()
    }

    /** Atomically claims [key]. Returns true only on the first claim. */
    suspend fun claim(key: WirdReminderKey, pruneBefore: LocalDate): Boolean {
        val encoded = encode(key)
        var claimed = false
        context.wirdPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.DELIVERED].orEmpty()
            if (encoded in current) return@edit
            val pruned = current.filter { entry ->
                val d = decode(entry)?.date
                d == null || !d.isBefore(pruneBefore)
            }.toMutableSet()
            pruned += encoded
            prefs[Keys.DELIVERED] = pruned
            claimed = true
        }
        return claimed
    }
}
