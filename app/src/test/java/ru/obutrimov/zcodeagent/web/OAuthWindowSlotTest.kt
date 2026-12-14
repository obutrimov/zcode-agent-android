package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class OAuthWindowSlotTest {

    private class FakeWindow(val name: String)

    private val closed = mutableListOf<FakeWindow>()
    private val slot = OAuthWindowSlot<FakeWindow> { closed += it }

    @Test
    fun newWindowClosesPrevious() {
        val first = FakeWindow("first")
        val second = FakeWindow("second")
        slot.show(first)
        slot.show(second)
        assertEquals(listOf(first), closed)
        assertSame(second, slot.window)
    }

    @Test
    fun closeIsIdempotent() {
        val window = FakeWindow("only")
        slot.show(window)
        slot.close()
        slot.close()
        assertEquals(listOf(window), closed)
        assertNull(slot.window)
    }

    @Test
    fun showingSameWindowAgainKeepsIt() {
        val window = FakeWindow("same")
        slot.show(window)
        slot.show(window)
        assertEquals(emptyList<FakeWindow>(), closed)
        assertSame(window, slot.window)
    }

    @Test
    fun closeWithoutWindowDoesNothing() {
        slot.close()
        assertEquals(emptyList<FakeWindow>(), closed)
        assertNull(slot.window)
    }
}
