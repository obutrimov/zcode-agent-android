package ru.obutrimov.zcodeagent.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackNavigationTest {

    @Test
    fun scriptAsksShimAndSurvivesItsAbsence() {
        assertEquals(
            "window.ZcodeShim && typeof window.ZcodeShim.backHome === 'function' ? window.ZcodeShim.backHome() : false",
            backHomeScript(),
        )
    }

    @Test
    fun onlyLiteralTrueKeepsAppOpen() {
        assertFalse(shouldLeaveApp("true"))
    }

    @Test
    fun anythingButTrueLeavesApp() {
        val answers = listOf("false", "null", "", "true ", "\"true\"", "1", "tru")
        for (answer in answers) {
            assertTrue("ответ «$answer» не должен удерживать приложение", shouldLeaveApp(answer))
        }
        assertTrue("без ответа приложение сворачивается", shouldLeaveApp(null))
    }

    @Test
    fun splashSwallowsBackOnEveryScreen() {
        for (screen in listOf(BackScreen.PAGE, BackScreen.LINK_INPUT, BackScreen.LOADING)) {
            val action = backAction(splashShown = true, screen = screen, link = null)
            assertEquals("на экране $screen «Назад» проходит сквозь заставку", BackAction.SWALLOW, action)
        }
        val withLink = backAction(splashShown = true, screen = BackScreen.LOADING, link = "saved")
        assertEquals("с сохранённой ссылкой «Назад» проходит сквозь заставку", BackAction.SWALLOW, withLink)
    }

    @Test
    fun pageKeepsWebViewAndShimDecision() {
        assertEquals(BackAction.PAGE, backAction(splashShown = false, screen = BackScreen.PAGE, link = null))
        assertEquals(BackAction.PAGE, backAction(splashShown = false, screen = BackScreen.PAGE, link = "saved"))
    }

    @Test
    fun linkInputScreenLeavesApp() {
        assertEquals(
            "на экране ввода ссылки «Назад» сворачивает приложение",
            BackAction.LEAVE,
            backAction(splashShown = false, screen = BackScreen.LINK_INPUT, link = "saved"),
        )
    }

    @Test
    fun loadingWithSavedLinkOpensLinkInput() {
        assertEquals(
            "под загрузкой и ошибкой «Назад» открывает ввод ссылки",
            BackAction.LINK_INPUT("saved"),
            backAction(splashShown = false, screen = BackScreen.LOADING, link = "saved"),
        )
    }

    @Test
    fun loadingWithoutLinkLeavesApp() {
        assertEquals(BackAction.LEAVE, backAction(splashShown = false, screen = BackScreen.LOADING, link = null))
    }

    @Test
    fun screensOfStates() {
        assertEquals(BackScreen.PAGE, ScreenState.Content.backScreen())
        assertEquals(
            BackScreen.LINK_INPUT,
            ScreenState.LinkInput(draft = "", error = null, savedLink = null).backScreen(),
        )
        assertEquals(BackScreen.LOADING, ScreenState.Loading.backScreen())
        assertEquals(BackScreen.LOADING, ScreenState.Error(LoadErrorKind.RENDERER_CRASH, null).backScreen())
    }

    @Test
    fun openScannerIsClosedByBackOnEveryScreen() {
        for (screen in listOf(BackScreen.PAGE, BackScreen.LINK_INPUT, BackScreen.LOADING)) {
            val action = backAction(splashShown = false, screen = screen, link = null, scanner = ScannerState.OPEN)
            assertEquals("на экране $screen «Назад» не закрыл сканер", BackAction.CLOSE_SCANNER, action)
        }
    }

    @Test
    fun splashOutranksOpenScanner() {
        val action = backAction(splashShown = true, screen = BackScreen.PAGE, link = null, scanner = ScannerState.OPEN)
        assertEquals(BackAction.SWALLOW, action)
    }

    @Test
    fun scannerPanelsAreClosedByBackOnEveryScreen() {
        // Панель отказа в разрешении и недоступности камеры — то же наложение: «Назад» закрывает его, а не
        // сворачивает приложение с открытой панелью.
        for (panel in listOf(ScannerState.DENIED, ScannerState.UNAVAILABLE)) {
            for (screen in listOf(BackScreen.PAGE, BackScreen.LINK_INPUT, BackScreen.LOADING)) {
                val action = backAction(splashShown = false, screen = screen, link = null, scanner = panel)
                assertEquals("панель $panel на экране $screen «Назад» не закрыл", BackAction.CLOSE_SCANNER, action)
            }
        }
    }

    @Test
    fun splashOutranksScannerPanels() {
        val action = backAction(splashShown = true, screen = BackScreen.PAGE, link = null, scanner = ScannerState.DENIED)
        assertEquals(BackAction.SWALLOW, action)
    }

    @Test
    fun approvingSplashSwallowsBackBeforeScanner() {
        for (scanner in listOf(ScannerState.CLOSED, ScannerState.OPEN, ScannerState.DENIED, ScannerState.UNAVAILABLE)) {
            for (screen in listOf(BackScreen.PAGE, BackScreen.LINK_INPUT, BackScreen.LOADING)) {
                val action = backAction(
                    splashShown = false,
                    screen = screen,
                    link = null,
                    scanner = scanner,
                    approvingShown = true,
                )
                assertEquals(
                    "на экране $screen при сканере $scanner «Назад» прошёл сквозь заставку автоодобрения",
                    BackAction.SWALLOW,
                    action,
                )
            }
        }
    }
}
