package ru.obutrimov.zcodeagent.session

import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

class AfterDeathRestoreTest {

    private val link = "https://zcode.z.ai/remote/v4/4.0.0/connect"

    private class FakeStore(active: Boolean, link: String?) : SessionStore {
        override val sessionActive: Flow<Boolean> = flowOf(active)
        override val lastLink: Flow<String?> = flowOf(link)
        override suspend fun saveLastLink(link: String) = Unit
        override suspend fun setSessionActive(active: Boolean) = Unit
    }

    private fun plan(
        store: SessionStore = FakeStore(active = true, link = link),
        restarts: () -> Int = { 1 },
        taskExists: () -> Boolean = { true },
        pageLed: () -> Boolean = { false },
    ): RestartPlan = runBlocking {
        AfterDeathRestore(store, restarts, taskExists).plan(pageLed)
    }

    @Test
    fun loadsSavedLinkWhenNobodyLeadsThePage() {
        assertEquals(RestartPlan.Load(link, attempt = 1), plan())
    }

    @Test
    fun leavesPageToLiveActivity() {
        assertEquals(RestartPlan.Leave(attempt = 1), plan(pageLed = { true }))
    }

    @Test
    fun stopsWithoutSession() {
        assertEquals(
            RestartPlan.Stop(RestoreDecision.STOP_NO_SESSION, attempt = 1),
            plan(store = FakeStore(active = false, link = link)),
        )
    }

    @Test
    fun stopsWithoutLink() {
        assertEquals(
            RestartPlan.Stop(RestoreDecision.STOP_NO_LINK, attempt = 1),
            plan(store = FakeStore(active = true, link = null)),
        )
    }

    @Test
    fun stopsWhenTaskRemoved() {
        assertEquals(
            RestartPlan.Stop(RestoreDecision.STOP_TASK_REMOVED, attempt = 1),
            plan(taskExists = { false }),
        )
    }

    @Test
    fun stopsAfterRestartLimit() {
        assertEquals(
            RestartPlan.Stop(RestoreDecision.STOP_BACKOFF, attempt = RESTART_LIMIT),
            plan(restarts = { RESTART_LIMIT }),
        )
    }

    @Test(timeout = 20_000)
    fun waitsForStoreWithoutBlockingCallerThread() {
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            // Как DataStore: чтение завершается на потоке того, кто начал читать первым.
            val store = object : SessionStore {
                override val sessionActive: Flow<Boolean> = flow { emit(withContext(main) { true }) }
                override val lastLink: Flow<String?> = flow { emit(withContext(main) { link }) }
                override suspend fun saveLastLink(link: String) = Unit
                override suspend fun setSessionActive(active: Boolean) = Unit
            }
            val plan = runBlocking(main) {
                AfterDeathRestore(store, restartsInWindow = { 1 }, taskExists = { true })
                    .plan(pageLed = { false })
            }
            assertEquals(RestartPlan.Load(link, attempt = 1), plan)
        } finally {
            main.close()
        }
    }
}
