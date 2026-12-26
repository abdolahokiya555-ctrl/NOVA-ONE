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
 * Local conversation and stateless Gemini step storage.
 * Chat transcript is bounded to 40 entries. Gemini steps are bounded by the client
 * to a fixed number of complete turns, preserving model output steps for store=false.
 */
object ConversationMemory {
    private val HISTORY = stringPreferencesKey("chat_history")
    private val GEMINI_STEPS = stringPreferencesKey("gemini_steps_by_agent")
    private const val MAX_ENTRIES = 40

    suspend fun append(context: Context, speaker: String, message: String) {
        context.novaMemoryStore.edit { prefs ->
            val history = decode(prefs[HISTORY].orEmpty()).toMutableList()
            history.add(ChatEntry(speaker, message, System.currentTimeMillis()))
            prefs[HISTORY] = encode(history.takeLast(MAX_ENTRIES))
        }
    }

    suspend fun load(context: Context): List<ChatEntry> {
        val prefs = context.novaMemoryStore.data.first()
        return decode(prefs[HISTORY].orEmpty())
    }

    suspend fun loadGeminiSteps(context: Context, agent: AgentId): List<JSONObject> {
        val prefs = context.novaMemoryStore.data.first()
        val root = runCatching { JSONObject(prefs[GEMINI_STEPS].orEmpty()) }
            .getOrElse { JSONObject() }
        val saved = root.optJSONArray(agent.name) ?: JSONArray()
        return (0 until saved.length()).mapNotNull { index ->
            val step = saved.optJSONObject(index)?.let { JSONObject(it.toString()) } ?: return@mapNotNull null
            // Migrate older NOVA builds that stored user_input.content as a bare string.
            if (step.optString("type") == "user_input" && step.opt("content") is String) {
                val text = step.optString("content")
                step.put("content", JSONArray().put(
                    JSONObject().put("type", "text").put("text", text)
                ))
            }
            step
        }
    }

    suspend fun saveGeminiSteps(
        context: Context,
        agent: AgentId,
        steps: List<JSONObject>
    ) {
        context.novaMemoryStore.edit { prefs ->
            val root = runCatching { JSONObject(prefs[GEMINI_STEPS].orEmpty()) }
                .getOrElse { JSONObject() }
            val saved = JSONArray()
            steps.forEach { step -> saved.put(JSONObject(step.toString())) }
            root.put(agent.name, saved)
            prefs[GEMINI_STEPS] = root.toString()
        }
    }

    suspend fun clear(context: Context) {
        context.novaMemoryStore.edit {
            it.remove(HISTORY)
            it.remove(GEMINI_STEPS)
        }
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
