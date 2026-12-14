package ru.obutrimov.zcodeagent.web

import android.view.View
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppWebViewTest {

    @Test
    fun disabledSettingNeverKeepsWindow() {
        assertFalse("выключено + GONE", shouldKeepWindowVisible(enabled = false, visibility = View.GONE))
        assertFalse("выключено + INVISIBLE", shouldKeepWindowVisible(enabled = false, visibility = View.INVISIBLE))
    }

    @Test
    fun visibleWindowIsNotOverridden() {
        assertFalse("включено + VISIBLE", shouldKeepWindowVisible(enabled = true, visibility = View.VISIBLE))
    }

    @Test
    fun hiddenWindowStaysVisibleWhenEnabled() {
        assertTrue("включено + GONE", shouldKeepWindowVisible(enabled = true, visibility = View.GONE))
        assertTrue("включено + INVISIBLE", shouldKeepWindowVisible(enabled = true, visibility = View.INVISIBLE))
    }
}
