package com.novaone.agent

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.novaMemoryStore by preferencesDataStore(name = "nova_conversation_memory")

data class ChatEntry(
    val speaker: String,
    val message: String,
    val timestamp: Long
)

/**
 * Small, private on-device conversation history.
 * Keeps only the latest 40 entries and never uploads them.
 */
object ConversationMemory {
    private val HISTORY = stringPreferencesKey("chat_history")
    private const val MAX_ENTRIES = 40

    suspend fun append(context: Context, speaker: String, message: String) {
        context.novaMemoryStore.edit { prefs ->
            val history = decode(prefs[HISTORY].orEmpty()).toMutableList()
            history.add(ChatEntry(speaker, message, System.currentTimeMillis()))
            val bounded = history.takeLast(MAX_ENTRIES)
            prefs[HISTORY] = encode(bounded)
        }
    }

    suspend fun load(context: Context): List<ChatEntry> {
        val prefs = context.novaMemoryStore.data.first()
        return decode(prefs[HISTORY].orEmpty())
    }

    suspend fun clear(context: Context) {
        context.novaMemoryStore.edit { it.remove(HISTORY) }
    }

    private fun encode(entries: List<ChatEntry>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject().apply {
                put("speaker", entry.speaker)
                put("message", entry.message)
                put("timestamp", entry.timestamp)
            })
        }
        return array.toString()
    }

    private fun decode(raw: String): List<ChatEntry> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                ChatEntry(
                    speaker = item.optString("speaker"),
                    message = item.optString("message"),
                    timestamp = item.optLong("timestamp")
                )
            }.takeLast(MAX_ENTRIES)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
