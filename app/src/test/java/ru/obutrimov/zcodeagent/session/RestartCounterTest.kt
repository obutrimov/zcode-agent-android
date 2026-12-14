package ru.obutrimov.zcodeagent.session

import org.junit.Assert.assertEquals
import org.junit.Test

class RestartCounterTest {

    private class MemoryStorage(override var day: Long = 0L, override var count: Int = 0) : RestartCountStorage {
        override fun save(day: Long, count: Int) {
            this.day = day
            this.count = count
        }
    }

    @Test
    fun countsRestartsOfTheSameDay() {
        val counter = RestartCounter(MemoryStorage())
        assertEquals(1, counter.record(20_000L))
        assertEquals(2, counter.record(20_000L))
        assertEquals(2, counter.today(20_000L))
    }

    @Test
    fun newDayStartsFromOne() {
        val counter = RestartCounter(MemoryStorage(day = 20_000L, count = 5))
        assertEquals(1, counter.record(20_001L))
        assertEquals(1, counter.today(20_001L))
    }

    @Test
    fun survivesThroughStorage() {
        val storage = MemoryStorage()
        RestartCounter(storage).record(20_000L)
        assertEquals(2, RestartCounter(storage).record(20_000L))
    }

    @Test
    fun otherDayShowsNothing() {
        val counter = RestartCounter(MemoryStorage(day = 20_000L, count = 5))
        assertEquals(0, counter.today(20_001L))
    }
}
