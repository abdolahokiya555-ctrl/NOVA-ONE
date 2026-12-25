package com.novaone.agent.voice.pipeline

/** Speech pipeline boundary. Concrete STT/decision/TTS adapters are phase 3. */
interface VoicePipeline {
    suspend fun startListening(): VoicePipelineResult
    suspend fun stopListening(): VoicePipelineResult
    suspend fun speak(text: String): VoicePipelineResult
    fun interruptSpeech()
}

data class VoicePipelineResult(
    val successful: Boolean,
    val code: String,
    val message: String
)
