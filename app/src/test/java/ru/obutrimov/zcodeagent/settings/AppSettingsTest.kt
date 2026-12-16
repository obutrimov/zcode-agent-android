package ru.obutrimov.zcodeagent.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {

    @Test
    fun defaultsMatchUserDecision() {
        val defaults = AppSettings()

        assertEquals("окно дедупликации по умолчанию", 10, defaults.dedupWindowSeconds)
        assertFalse("suppressWhenActive по умолчанию", defaults.suppressWhenActive)
        assertFalse("skipOpenChatDone по умолчанию", defaults.skipOpenChatDone)
        assertFalse("skipOpenChatFailed по умолчанию", defaults.skipOpenChatFailed)
        assertFalse("skipOpenChatInput по умолчанию", defaults.skipOpenChatInput)
        assertFalse("openLastChatOnStart по умолчанию", defaults.openLastChatOnStart)
        assertTrue("keepConnectionAwake по умолчанию", defaults.keepConnectionAwake)
        assertFalse("useLastWorkingLink по умолчанию", defaults.useLastWorkingLink)
        assertTrue("staticStatusIndicator по умолчанию", defaults.staticStatusIndicator)
        assertTrue("staticStatusText по умолчанию", defaults.staticStatusText)
        assertFalse("noBackdropBlur по умолчанию", defaults.noBackdropBlur)
        assertFalse("pageActiveInBackground по умолчанию", defaults.pageActiveInBackground)
        assertTrue("notifyAllChats по умолчанию", defaults.notifyAllChats)
        assertEquals("sessionNotice по умолчанию", SessionNotice.QUIET, defaults.sessionNotice)
        assertEquals("notificationSoundUri по умолчанию", "", defaults.notificationSoundUri)
        assertTrue("showSplash по умолчанию", defaults.showSplash)
        assertFalse("retakeWakeLock по умолчанию", defaults.retakeWakeLock)
        assertFalse("restoreSessionNotice по умолчанию", defaults.restoreSessionNotice)
        assertTrue("clearNoticesOnOpen по умолчанию", defaults.clearNoticesOnOpen)
        assertTrue("mergeChatNotices по умолчанию", defaults.mergeChatNotices)
        assertTrue("showActiveChatsButton по умолчанию", defaults.showActiveChatsButton)
        assertTrue("showPreviousChatButton по умолчанию", defaults.showPreviousChatButton)
        assertTrue("showFavoritesButtons по умолчанию", defaults.showFavoritesButtons)
        assertEquals("backgroundIcon по умолчанию", BackgroundIcon.STATIC, defaults.backgroundIcon)
        assertTrue("showStatusMiniature по умолчанию", defaults.showStatusMiniature)
        assertTrue("favoritesTree по умолчанию", defaults.favoritesTree)
        assertFalse("pinnedChatsGlobal по умолчанию", defaults.pinnedChatsGlobal)
    }

    @Test
    fun chatTreeDefaultsMatchUserDecision() {
        // Избранное — деревом; закреплённые — первыми в своём проекте (вид A), не общим разделом.
        val defaults = AppSettings()
        assertTrue("избранное по умолчанию не деревом", defaults.favoritesTree)
        assertFalse("закреплённые по умолчанию общим разделом", defaults.pinnedChatsGlobal)
    }

    @Test
    fun blockTelemetryDefaultsOff() {
        // Вендор блокировку не поддерживает: без явного включения кадры уходят как раньше.
        assertFalse("blockTelemetry по умолчанию", AppSettings().blockTelemetry)
    }

    @Test
    fun chatRefsDefaultsOff() {
        // Поиск отсылок наблюдает за страницей: без явного включения работы нет.
        assertFalse("chatRefs по умолчанию", AppSettings().chatRefs)
    }

    @Test
    fun blankInputGivesDefault() {
        assertEquals(10, normalizeDedupWindowSeconds(""))
        assertEquals(10, normalizeDedupWindowSeconds("   "))
    }

    @Test
    fun nonNumericInputGivesDefault() {
        assertEquals(10, normalizeDedupWindowSeconds("abc"))
        assertEquals(10, normalizeDedupWindowSeconds("12s"))
        assertEquals(10, normalizeDedupWindowSeconds("1.5"))
    }

    @Test
    fun valueIsClampedToRange() {
        assertEquals(0, normalizeDedupWindowSeconds("-5"))
        assertEquals(3600, normalizeDedupWindowSeconds("99999"))
        assertEquals(0, normalizeDedupWindowSeconds("0"))
        assertEquals(3600, normalizeDedupWindowSeconds("3600"))
    }

    @Test
    fun inRangeValuesPassThrough() {
        assertEquals(7, normalizeDedupWindowSeconds("7"))
        assertEquals(3599, normalizeDedupWindowSeconds("3599"))
    }

    @Test
    fun surroundingWhitespaceIsTrimmed() {
        assertEquals(7, normalizeDedupWindowSeconds(" 7 "))
    }

    @Test
    fun titleScrollDefaultsAreOff() {
        // Автопрокрутка имён выключена, скорость — «По умолчанию»: анимация на главном потоке страницы не бесплатна.
        val settings = AppSettings()
        assertFalse("автопрокрутка имён включена по умолчанию", settings.autoScrollTitles)
        assertEquals("скорость прокрутки не по умолчанию", TitleScrollSpeed.DEFAULT, settings.titleScrollSpeed)
    }

    @Test
    fun pinchZoomDefaultsOn() {
        // Щипок — стандартный жест мобильного браузера: настройка даёт его выключить.
        assertTrue("pinchZoom по умолчанию", AppSettings().pinchZoom)
    }

    @Test
    fun openArtifactsDefaultsOff() {
        // Открытие артефактов запускает внешние приложения и пишет файлы: без явного включения его нет.
        assertFalse("openArtifacts по умолчанию", AppSettings().openArtifacts)
    }

    @Test
    fun hideOnScreenshotsDefaultsOff() {
        // Снимок экрана — обычное действие: без явного включения окно остаётся видимым.
        assertFalse("hideOnScreenshots по умолчанию", AppSettings().hideOnScreenshots)
    }

    @Test
    fun autoApproveDefaultsAreOff() {
        // Автоодобрение выключено, список проектов пуст: агент не отвечает без явного выбора пользователя.
        val defaults = AppSettings()
        assertFalse("autoApproveFullAccess по умолчанию", defaults.autoApproveFullAccess)
        assertFalse("autoApproveFullAccessConfirm по умолчанию", defaults.autoApproveFullAccessConfirm)
        assertFalse("autoApproveWorkflow по умолчанию", defaults.autoApproveWorkflow)
        assertFalse("autoApproveSubagents по умолчанию", defaults.autoApproveSubagents)
        assertEquals("autoApproveProjects по умолчанию", emptyList<String>(), defaults.autoApproveProjects)
    }

    @Test
    fun appLanguageDefaultsToSystem() {
        // По умолчанию язык следует системе; явный выбор — настройка пользователя.
        assertEquals("язык приложения по умолчанию", AppLanguage.SYSTEM, AppSettings().appLanguage)
    }
}
