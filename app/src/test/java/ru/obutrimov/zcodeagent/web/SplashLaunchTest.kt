package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import ru.obutrimov.zcodeagent.notify.EventNotifier

class SplashLaunchTest {

    private val notice = EventNotifier.ACTION_OPEN_EVENT

    @Test
    fun recreateWinsOverOtherKinds() {
        assertEquals(Launch.RECREATE, launchOf(notice, restored = true, recreated = true))
        assertEquals(Launch.RECREATE, launchOf(null, restored = false, recreated = true))
    }

    @Test
    fun noticeOnlyForFreshLaunchByNotification() {
        assertEquals(Launch.NOTICE, launchOf(notice, restored = false, recreated = false))
        assertEquals(
            "воссозданная системой Activity — запуск, даже если задача пришла из уведомления",
            Launch.START,
            launchOf(notice, restored = true, recreated = false),
        )
        assertEquals(Launch.START, launchOf("android.intent.action.MAIN", restored = false, recreated = false))
        assertEquals(Launch.START, launchOf(null, restored = true, recreated = false))
    }

    @Test
    fun startFollowsSettingAndReturnFollowsPolicy() {
        assertEquals(true, splashOf(Launch.START, sessionActive = false, SplashPolicy(), show = true))
        assertEquals(false, splashOf(Launch.START, sessionActive = false, SplashPolicy(), show = false))
        assertNull("настройка не прочитана — запуск ждёт", splashOf(Launch.START, sessionActive = false, SplashPolicy(), show = null))
        assertEquals(
            "вариант A: возврат к активной сессии — запуск",
            true,
            splashOf(Launch.START, sessionActive = true, SplashPolicy(), show = true),
        )
        assertEquals(
            "вариант B: возврат к активной сессии — не запуск",
            false,
            splashOf(Launch.START, sessionActive = true, SplashPolicy(returnIsLaunch = false), show = true),
        )
    }

    @Test
    fun recreateNeverStartsShow() {
        assertEquals(false, splashOf(Launch.RECREATE, sessionActive = false, SplashPolicy(), show = true))
    }

    @Test
    fun noticeFollowsPolicy() {
        assertEquals(false, splashOf(Launch.NOTICE, sessionActive = false, SplashPolicy(), show = true))
        assertEquals(
            true,
            splashOf(Launch.NOTICE, sessionActive = false, SplashPolicy(noticeIsLaunch = true), show = true),
        )
    }

    @Test
    fun launchKindNames() {
        assertEquals("cold", launchKind(Launch.START, sessionActive = false, firstInProcess = true))
        assertEquals("empty", launchKind(Launch.START, sessionActive = false, firstInProcess = false))
        assertEquals("return", launchKind(Launch.START, sessionActive = true, firstInProcess = true))
        assertEquals("notice", launchKind(Launch.NOTICE, sessionActive = false, firstInProcess = true))
        assertEquals("recreate", launchKind(Launch.RECREATE, sessionActive = true, firstInProcess = false))
    }
}
