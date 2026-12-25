package com.novaone.agent.core.state

/** Canonical lifecycle states shared by voice, executor, and avatar layers. */
enum class NovaState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    EXECUTING,
    ERROR,
    PERMISSION_REQUIRED
}

/** A state transition is explicit; rejected transitions carry a reason. */
data class StateTransition(
    val from: NovaState,
    val to: NovaState,
    val accepted: Boolean,
    val reason: String? = null
)

interface NovaStateController {
    val currentState: NovaState
    fun transitionTo(next: NovaState): StateTransition
}
