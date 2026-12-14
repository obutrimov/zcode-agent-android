package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Test

class LoadErrorKindTest {

    @Test
    fun noNetworkTakesPriorityOverAnyCode() {
        assertEquals(LoadErrorKind.NO_NETWORK, classifyLoadError(-2, networkAvailable = false))
        assertEquals(LoadErrorKind.NO_NETWORK, classifyLoadError(-6, networkAvailable = false))
        assertEquals(LoadErrorKind.NO_NETWORK, classifyLoadError(-1, networkAvailable = false))
    }

    @Test
    fun hostLookupIsDesktopUnreachable() {
        assertEquals(LoadErrorKind.DESKTOP_UNREACHABLE, classifyLoadError(-2, networkAvailable = true))
    }

    @Test
    fun connectErrorIsDesktopUnreachable() {
        assertEquals(LoadErrorKind.DESKTOP_UNREACHABLE, classifyLoadError(-6, networkAvailable = true))
    }

    @Test
    fun timeoutIsDesktopUnreachable() {
        assertEquals(LoadErrorKind.DESKTOP_UNREACHABLE, classifyLoadError(-8, networkAvailable = true))
    }

    @Test
    fun addressUnreachableIsDesktopUnreachable() {
        assertEquals(LoadErrorKind.DESKTOP_UNREACHABLE, classifyLoadError(-9, networkAvailable = true))
    }

    @Test
    fun otherErrorsAreUnknown() {
        assertEquals(LoadErrorKind.UNKNOWN, classifyLoadError(-1, networkAvailable = true))
        assertEquals(LoadErrorKind.UNKNOWN, classifyLoadError(-15, networkAvailable = true))
    }
}
