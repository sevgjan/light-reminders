package io.github.sevgjan.reminders

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Morning summary of the day's reminders: off, or the time to send it. */
enum class Summary(val label: String, val time: String?) {
    OFF("Off", null), SEVEN("07:00", "07:00"), EIGHT("08:00", "08:00"), NINE("09:00", "09:00")
}

class ReminderStore(private val dataStore: DataStore<Preferences>) {
    private val serializer = ListSerializer(Reminder.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    val reminders: Flow<List<Reminder>> = dataStore.data.map { decode(it[REMINDERS]) }

    fun reminder(id: Long): Flow<Reminder?> = reminders.map { list -> list.firstOrNull { it.id == id } }

    val summary: Flow<Summary> = dataStore.data.map { p ->
        Summary.entries.firstOrNull { it.name == p[SUMMARY] } ?: Summary.EIGHT
    }

    suspend fun setSummary(value: Summary) = dataStore.edit { it[SUMMARY] = value.name }

    /** Last day (ISO date) the morning summary went out. */
    suspend fun summarySentOn(): String? = dataStore.data.first()[SUMMARY_SENT]

    suspend fun markSummarySent(day: String) = dataStore.edit { it[SUMMARY_SENT] = day }

    /** Records that the notification permission was requested. Returns true the first time only. */
    suspend fun markAskedForNotifications(): Boolean {
        var first = false
        dataStore.edit { prefs ->
            first = prefs[ASKED_NOTIFICATIONS] != true
            prefs[ASKED_NOTIFICATIONS] = true
        }
        return first
    }

    /** Saves [reminder], replacing the one with the same id or adding it. */
    suspend fun save(reminder: Reminder) = update { list ->
        if (list.any { it.id == reminder.id }) list.map { if (it.id == reminder.id) reminder else it } else list + reminder
    }

    suspend fun delete(id: Long) = update { list -> list.filterNot { it.id == id } }

    suspend fun clearDone() = update { list -> list.filterNot { it.done } }

    suspend fun update(transform: (List<Reminder>) -> List<Reminder>) {
        dataStore.edit { prefs -> prefs[REMINDERS] = json.encodeToString(serializer, transform(decode(prefs[REMINDERS]))) }
    }

    private fun decode(raw: String?): List<Reminder> =
        raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyList()

    private companion object {
        val REMINDERS = stringPreferencesKey("reminders")
        val SUMMARY = stringPreferencesKey("summary")
        val SUMMARY_SENT = stringPreferencesKey("summary_sent")
        val ASKED_NOTIFICATIONS = booleanPreferencesKey("asked_notifications")
    }
}
