package ru.obutrimov.zcodeagent.web

import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Test

class SecureWindowTest {

    @Test
    fun enabledSetsSecureFlag() {
        var call: Pair<Int, Int>? = null
        val window = SecureWindow { flags, mask -> call = flags to mask }

        window.apply(true)

        assertEquals(WindowManager.LayoutParams.FLAG_SECURE to WindowManager.LayoutParams.FLAG_SECURE, call)
    }

    @Test
    fun disabledClearsSecureFlag() {
        var call: Pair<Int, Int>? = null
        val window = SecureWindow { flags, mask -> call = flags to mask }

        window.apply(false)

        assertEquals(0 to WindowManager.LayoutParams.FLAG_SECURE, call)
    }
}