package com.novaone.agent

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ExecutionCoordinatorTest {
    @Test
    fun concurrentTasksNeverOverlap() = runBlocking {
        val coordinator = ExecutionCoordinator()
        val active = AtomicInteger(0)
        val maximum = AtomicInteger(0)

        suspend fun task(name: String) = coordinator.execute(name) {
            val now = active.incrementAndGet()
            maximum.updateAndGet { previous -> maxOf(previous, now) }
            try {
                delay(40)
                name
            } finally {
                active.decrementAndGet()
            }
        }

        val first = async { task("first") }
        val second = async { task("second") }
        assertEquals("first", first.await())
        assertEquals("second", second.await())
        assertEquals(1, maximum.get())
        assertNull(coordinator.activeTask())
    }

    @Test
    fun cancellationReleasesExecutionGate() = runBlocking {
        val coordinator = ExecutionCoordinator()
        val blocked = async {
            coordinator.execute("blocked") {
                delay(60_000)
                "unreachable"
            }
        }
        withTimeout(2_000) {
            while (coordinator.activeTask() != "blocked") delay(5)
        }
        blocked.cancel()

        val result = withTimeout(2_000) {
            coordinator.execute("after-cancel") { "completed" }
        }
        assertEquals("completed", result)
        assertNull(coordinator.activeTask())
    }

    @Test
    fun blankTaskNamesAreRejected() = runBlocking {
        val coordinator = ExecutionCoordinator()
        val rejected = runCatching { coordinator.execute("  ") { true } }
        assertTrue(rejected.isFailure)
    }
}
