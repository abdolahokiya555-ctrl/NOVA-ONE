package com.novaone.agent.avatar.renderer

import com.novaone.agent.core.state.NovaState

/** Boundary between application events and the isolated 3D renderer. */
interface AvatarRenderer {
    fun renderState(state: NovaState)
    fun renderEvent(event: AvatarEvent)
}

enum class AvatarEvent {
    COMMAND_STARTED,
    COMMAND_SUCCEEDED,
    COMMAND_PARTIAL,
    COMMAND_FAILED,
    MICROPHONE_UNAVAILABLE,
    NETWORK_UNAVAILABLE
}
