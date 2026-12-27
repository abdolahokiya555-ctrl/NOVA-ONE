package com.novaone.agent.autonomy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Stores the latest execution evidence locally, never the provider API key. */
class SharedPreferencesCheckpointStore(
    context: Context,
    private val onCheckpoint: ((TaskCheckpoint) -> Unit)? = null
) : TaskCheckpointStore {
    private val preferences = context.applicationContext.getSharedPreferences("nova_autonomous_tasks", Context.MODE_PRIVATE)

    override suspend fun save(checkpoint: TaskCheckpoint) {
        val json = JSONObject().apply {
            put("taskId", checkpoint.taskId)
            put("goal", checkpoint.goal)
            put("step", checkpoint.step)
            put("status", checkpoint.status.name)
            put("updatedAtMillis", checkpoint.updatedAtMillis)
            put("feedback", JSONArray().apply {
                checkpoint.transcript.forEach { item ->
                    put(JSONObject().apply {
                        put("callId", item.callId)
                        put("toolId", item.toolId)
                        put("success", item.success)
                        put("verified", item.verified)
                        put("summary", item.summary)
                        put("evidence", JSONObject(item.evidence.filterKeys { key ->
                            key !in setOf("content", "visibleControls", "screenshotBase64", "rawText")
                        }))
                    })
                }
            })
        }
        preferences.edit().putString("latest_checkpoint", json.toString()).apply()
        onCheckpoint?.invoke(checkpoint)
    }

    fun latestCheckpoint(): JSONObject? =
        preferences.getString("latest_checkpoint", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
}
