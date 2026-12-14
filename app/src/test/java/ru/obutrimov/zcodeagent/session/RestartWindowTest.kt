package ru.obutrimov.zcodeagent.session

import org.junit.Assert.assertEquals
import org.junit.Test

class RestartWindowTest {

    private class MemoryStorage(var marks: List<Long> = emptyList()) : RestartStorage {
        override fun load(): List<Long> = marks

        override fun save(marks: List<Long>) {
            this.marks = marks
        }
    }

    private val window = 10 * 60_000L

    @Test
    fun countsOnlyMarksInsideWindow() {
        val storage = MemoryStorage(listOf(1_000L, 2_000L, 3_000L))
        val restarts = RestartWindow(storage, window)
        val now = 2_000L + window

        assertEquals(2, restarts.count(now))
        assertEquals(3, restarts.record(now))
        assertEquals(listOf(2_000L, 3_000L, now), storage.marks)
    }

    @Test
    fun dropsMarksFromBeforeReboot() {
        // После перезагрузки elapsedRealtime меньше меток, записанных до неё.
        val storage = MemoryStorage(listOf(9_000_000L, 9_100_000L))

        assertEquals(1, RestartWindow(storage, window).record(5_000L))
    }

    @Test
    fun survivesThroughStorage() {
        val storage = MemoryStorage()
        RestartWindow(storage, window).record(1_000L)

        assertEquals(2, RestartWindow(storage, window).record(2_000L))
    }

    @Test
    fun emptyStorageGivesOne() {
        assertEquals(1, RestartWindow(MemoryStorage(), window).record(7_000L))
    }
}
