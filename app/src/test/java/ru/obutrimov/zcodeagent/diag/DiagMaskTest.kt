package ru.obutrimov.zcodeagent.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DiagMaskTest {

    @Test
    fun maskSidNullReturnsDash() {
        assertEquals("—", maskSid(null))
    }

    @Test
    fun maskSidEmptyReturnsDash() {
        assertEquals("—", maskSid(""))
    }

    @Test
    fun maskSidOneToFourCharsFullyHidden() {
        assertEquals("…", maskSid("a"))
        assertEquals("…", maskSid("abcd"))
    }

    @Test
    fun maskSidFiveToEightKeepsFirstAndLast() {
        assertEquals("a…e", maskSid("abcde"))
        assertEquals("a…h", maskSid("abcdefgh"))
    }

    @Test
    fun maskSidNineAndMoreKeepsFourAndFour() {
        assertEquals("abcd…fghi", maskSid("abcdefghi"))
        assertEquals("abcd…wxyz", maskSid("abcd1234wxyz"))
    }

    @Test
    fun maskSidUiPathNeverRevealsLongSid() {
        val sid = "3fa85f64-5717-4562-b3fc-2c963f66afa6"
        val masked = maskSid(sid)
        assertEquals("3fa8…afa6", masked)
        assertFalse(masked.contains("5717-4562-b3fc-2c963f66"))
    }
}
