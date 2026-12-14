package ru.obutrimov.zcodeagent.session

import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class ExitKindTest {

    @Test
    fun signalNineIsCleanerKill() {
        assertEquals(ExitKind.CLEANER_KILL, classifyExit(ApplicationExitInfo.REASON_SIGNALED, 9))
    }

    @Test
    fun otherSignalIsCrash() {
        assertEquals(ExitKind.CRASH, classifyExit(ApplicationExitInfo.REASON_SIGNALED, 11))
    }

    @Test
    fun userRequestIsSwipeFromRecents() {
        assertEquals(ExitKind.TASK_REMOVED, classifyExit(ApplicationExitInfo.REASON_USER_REQUESTED, 9))
    }

    @Test
    fun lowMemoryIsReportedAsIs() {
        assertEquals(ExitKind.LOW_MEMORY, classifyExit(ApplicationExitInfo.REASON_LOW_MEMORY, 9))
    }

    @Test
    fun crashNativeAndAnrAreCrash() {
        assertEquals(ExitKind.CRASH, classifyExit(ApplicationExitInfo.REASON_CRASH, 0))
        assertEquals(ExitKind.CRASH, classifyExit(ApplicationExitInfo.REASON_CRASH_NATIVE, 0))
        assertEquals(ExitKind.CRASH, classifyExit(ApplicationExitInfo.REASON_ANR, 0))
    }

    @Test
    fun stopAndUpdateBySystemAreSystem() {
        assertEquals(ExitKind.SYSTEM, classifyExit(ApplicationExitInfo.REASON_USER_STOPPED, 9))
        assertEquals(ExitKind.SYSTEM, classifyExit(ApplicationExitInfo.REASON_PACKAGE_UPDATED, 0))
    }
}
