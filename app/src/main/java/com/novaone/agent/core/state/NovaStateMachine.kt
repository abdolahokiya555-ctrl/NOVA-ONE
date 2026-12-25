package com.novaone.agent.core.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StateTransitionRecord(
    val from: NovaState,
    val to: NovaState,
    val accepted: Boolean,
    val reason: String?,
    val timestamp: Long
)

class NovaStateMachine(initial: NovaState = NovaState.IDLE) : NovaStateController {
    private val lock = Any()
    private val mutableState = MutableStateFlow(initial)
    val state: StateFlow<NovaState> = mutableState.asStateFlow()

    override val currentState: NovaState
        get() = mutableState.value

    private val allowedTransitions: Map<NovaState, Set<NovaState>> = mapOf(
        NovaState.IDLE to setOf(NovaState.LISTENING, NovaState.THINKING, NovaState.EXECUTING, NovaState.PERMISSION_REQUIRED, NovaState.ERROR),
        NovaState.LISTENING to setOf(NovaState.THINKING, NovaState.IDLE, NovaState.ERROR, NovaState.PERMISSION_REQUIRED),
        NovaState.THINKING to setOf(NovaState.SPEAKING, NovaState.EXECUTING, NovaState.LISTENING, NovaState.IDLE, NovaState.ERROR, NovaState.PERMISSION_REQUIRED),
        NovaState.SPEAKING to setOf(NovaState.LISTENING, NovaState.EXECUTING, NovaState.IDLE, NovaState.ERROR),
        NovaState.EXECUTING to setOf(NovaState.SPEAKING, NovaState.IDLE, NovaState.ERROR, NovaState.PERMISSION_REQUIRED),
        NovaState.ERROR to setOf(NovaState.IDLE, NovaState.LISTENING, NovaState.THINKING),
        NovaState.PERMISSION_REQUIRED to setOf(NovaState.IDLE, NovaState.LISTENING, NovaState.EXECUTING, NovaState.ERROR)
    )

    override fun transitionTo(next: NovaState): StateTransition = synchronized(lock) {
        val previous = mutableState.value
        val allowed = next in allowedTransitions.getValue(previous)
        if (allowed) mutableState.value = next
        StateTransition(previous, next, allowed, if (allowed) null else "TRANSITION_NOT_ALLOWED")
    }

    fun transitionRecord(next: NovaState): StateTransitionRecord {
        val transition = transitionTo(next)
        return StateTransitionRecord(transition.from, transition.to, transition.accepted,
            transition.reason, System.currentTimeMillis())
    }
}
