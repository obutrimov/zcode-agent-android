package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannerStateTest {

    @Test
    fun grantedCameraOpensScannerAtOnce() {
        assertEquals(ScanRequest.OPEN, scanRequest(cameraGranted = true))
    }

    @Test
    fun missingPermissionAsksSystem() {
        assertEquals(ScanRequest.ASK_PERMISSION, scanRequest(cameraGranted = false))
    }

    @Test
    fun permissionAnswerSelectsScannerState() {
        assertEquals(ScannerState.OPEN, scannerAfterPermission(granted = true))
        assertEquals(ScannerState.DENIED, scannerAfterPermission(granted = false))
    }

    @Test
    fun deniedAndUnavailablePanelsAreShownScanner() {
        // Панель отказа и недоступности камеры — то же наложение: «Назад» закрывает и его.
        assertFalse(ScannerState.CLOSED.shown)
        assertTrue(ScannerState.OPEN.shown)
        assertTrue(ScannerState.DENIED.shown)
        assertTrue(ScannerState.UNAVAILABLE.shown)
    }

    @Test
    fun closingKeepsSingleOutcomePerRun() {
        assertEquals("cancelled", ScannerState.OPEN.closeResult())
        assertEquals("отказ в разрешении закрывается тем же исходом", "cancelled", ScannerState.DENIED.closeResult())
        // У недоступности камеры исход уже записан при переходе — закрытие панели его не повторяет.
        assertNull("недоступность камеры получила второй исход", ScannerState.UNAVAILABLE.closeResult())
        assertNull(ScannerState.CLOSED.closeResult())
    }
}
