package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundActionsTest {

    @Test
    fun batteryButtonIsAlwaysShownLast() {
        // «Отключить экономию батареи» стоит всегда — при выданном исключении открывает системный список.
        for (exempt in listOf(false, true)) {
            for (cleaner in listOf(false, true)) {
                val actions = backgroundActions(BackgroundStatus(batteryExempt = exempt, cleanerInstalled = cleaner))
                assertTrue("нет кнопки батареи (исключение=$exempt, очиститель=$cleaner)", BackgroundAction.REQUEST_EXEMPTION in actions)
                assertEquals("кнопка батареи не последняя (исключение=$exempt, очиститель=$cleaner)", BackgroundAction.REQUEST_EXEMPTION, actions.last())
            }
        }
    }

    @Test
    fun cleanerPhoneGetsCleanerScreens() {
        assertEquals(
            listOf(
                BackgroundAction.CLEANER_AUTOSTART,
                BackgroundAction.CLEANER_LOCK_CLEANUP,
                BackgroundAction.CLEANER_PROTECTED,
                BackgroundAction.REQUEST_EXEMPTION,
            ),
            backgroundActions(BackgroundStatus(batteryExempt = true, cleanerInstalled = true)),
        )
    }

    @Test
    fun otherPhonesGetSystemScreens() {
        assertEquals(
            listOf(
                BackgroundAction.BATTERY_SETTINGS,
                BackgroundAction.APP_DETAILS,
                BackgroundAction.REQUEST_EXEMPTION,
            ),
            backgroundActions(BackgroundStatus(batteryExempt = true, cleanerInstalled = false)),
        )
    }
}
