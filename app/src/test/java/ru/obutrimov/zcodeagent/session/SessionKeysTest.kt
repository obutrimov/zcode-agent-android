package ru.obutrimov.zcodeagent.session

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionKeysTest {

    @Test
    fun keysAreStable() {
        assertEquals("lastLink", SessionKeys.LAST_LINK)
        assertEquals("sessionActive", SessionKeys.SESSION_ACTIVE)
    }
}
