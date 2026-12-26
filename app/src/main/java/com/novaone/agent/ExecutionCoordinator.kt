package com.novaone.agent

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference

/**
 * Serializes side-effecting device tasks. The Mutex is fair: waiting callers
 * acquire it in arrival order. Cancellation of a caller releases the lock,
 * and activeTask is cleared in every exit path.
 *
 * This coordinator does not grant permissions or perform actions itself.
 * Callers must obtain user approval and use an explicit, allow-listed action.
 */
class ExecutionCoordinator {
    private val gate = Mutex()
    private val active = AtomicReference<String?>(null)

    fun activeTask(): String? = active.get()

    suspend fun <T> execute(
        taskName: String,
        action: suspend () -> T
    ): T {
        require(taskName.isNotBlank()) { "taskName must not be blank" }
        return gate.withLock {
            active.set(taskName)
            try {
                action()
            } finally {
                active.set(null)
            }
        }
    }
}
