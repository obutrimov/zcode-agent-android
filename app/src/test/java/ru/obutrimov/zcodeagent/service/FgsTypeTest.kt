package ru.obutrimov.zcodeagent.service

import org.junit.Assert.assertEquals
import org.junit.Test

class FgsTypeTest {

    @Test
    fun api28NoType() {
        assertEquals(FgsType.NONE, selectFgsType(26))
        assertEquals(FgsType.NONE, selectFgsType(28))
    }

    @Test
    fun api29DataSync() {
        assertEquals(FgsType.DATA_SYNC, selectFgsType(29))
    }

    @Test
    fun api33DataSync() {
        assertEquals(FgsType.DATA_SYNC, selectFgsType(33))
    }

    @Test
    fun api34RemoteMessaging() {
        assertEquals(FgsType.REMOTE_MESSAGING, selectFgsType(34))
    }

    @Test
    fun api36RemoteMessaging() {
        assertEquals(FgsType.REMOTE_MESSAGING, selectFgsType(36))
    }
}
