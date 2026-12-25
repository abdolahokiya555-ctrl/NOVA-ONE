package com.novaone.agent.executor

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ExecutionTelemetryEvent(
    val commandId: String,
    val action: NovaAction,
    val source: String,
    val status: ActionStatus,
    val code: String,
    val startedAt: Long,
    val completedAt: Long
) {
    val durationMs: Long get() = (completedAt - startedAt).coerceAtLeast(0L)

    init {
        require(commandId.isNotBlank())
        require(source.isNotBlank())
        require(code.isNotBlank())
        require(startedAt > 0L)
        require(completedAt >= startedAt)
    }

    fun toJsonLine(): String = """{"commandId":"${escape(commandId)}","action":"$action","source":"${escape(source)}","status":"$status","code":"${escape(code)}","startedAt":$startedAt,"completedAt":$completedAt,"durationMs":$durationMs}"""

    private fun escape(value: String): String = buildString {
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
    }
}

fun interface ExecutionTelemetrySink {
    suspend fun record(event: ExecutionTelemetryEvent)
}

/** Stores metadata only. Raw prompts and text-field contents are deliberately excluded. */
class FileExecutionTelemetrySink(context: Context) : ExecutionTelemetrySink {
    private val file = File(context.applicationContext.filesDir, "nova_execution_telemetry.jsonl")

    override suspend fun record(event: ExecutionTelemetryEvent) {
        withContext(Dispatchers.IO) {
            synchronized(FILE_LOCK) {
                file.appendText(event.toJsonLine() + "\n", Charsets.UTF_8)
            }
        }
    }

    companion object {
        private val FILE_LOCK = Any()
    }
}

object ExecutionTelemetryFailureLogger {
    fun log(error: Exception) {
        Log.e("NOVA-ExecutionTelemetry", "Could not persist execution telemetry.", error)
    }
}
