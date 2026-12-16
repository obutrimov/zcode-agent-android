package ru.obutrimov.zcodeagent.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCodecTest {

    private val legacy = booleanPreferencesKey(SettingsKeys.LEGACY_REOPEN_LAST_CHAT)
    private val current = booleanPreferencesKey(SettingsKeys.OPEN_LAST_CHAT)

    @Test
    fun emptyPreferencesGiveDefaults() {
        assertEquals(AppSettings(), settingsOf(preferencesOf()))
    }

    @Test
    fun legacyReopenSettingMigrates() {
        val settings = settingsOf(preferencesOf(legacy to true))

        assertTrue("включённая прежняя настройка не перенесена", settings.openLastChatOnStart)
        assertEquals("прочие настройки не по умолчанию", AppSettings(openLastChatOnStart = true), settings)
    }

    @Test
    fun newSettingWinsOverLegacy() {
        assertFalse(settingsOf(preferencesOf(legacy to true, current to false)).openLastChatOnStart)
        assertTrue(settingsOf(preferencesOf(legacy to false, current to true)).openLastChatOnStart)
    }

    @Test
    fun writeDropsLegacyKey() {
        val prefs = mutablePreferencesOf(legacy to true)

        prefs.write(AppSettings())

        assertNull("прежний ключ остался в хранилище", prefs[legacy])
        assertFalse("выключенное значение не записано", prefs[current] ?: true)
    }

    @Test
    fun storedSplashIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.SHOW_SPLASH)

        assertTrue("записанное включение заставки не прочитано", settingsOf(preferencesOf(key to true)).showSplash)
        assertFalse("записанное выключение заставки не прочитано", settingsOf(preferencesOf(key to false)).showSplash)
    }

    @Test
    fun splashWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(showSplash = true))
        assertTrue("включённая заставка не записана", settingsOf(prefs).showSplash)

        prefs.write(AppSettings(showSplash = false))
        assertFalse("выключенная заставка не записана", settingsOf(prefs).showSplash)
    }

    @Test
    fun storedRetakeIsRead() {
        val prefs = preferencesOf(booleanPreferencesKey(SettingsKeys.RETAKE_WAKE_LOCK) to true)

        assertTrue("записанное значение повторного захвата не прочитано", settingsOf(prefs).retakeWakeLock)
    }

    @Test
    fun retakeWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(retakeWakeLock = true))
        assertTrue("включённый повторный захват не записан", settingsOf(prefs).retakeWakeLock)

        prefs.write(AppSettings(retakeWakeLock = false))
        assertFalse("выключенный повторный захват не записан", settingsOf(prefs).retakeWakeLock)
    }

    @Test
    fun storedRestoreIsRead() {
        val prefs = preferencesOf(booleanPreferencesKey(SettingsKeys.RESTORE_SESSION_NOTICE) to true)

        assertTrue("записанное включение возврата не прочитано", settingsOf(prefs).restoreSessionNotice)
    }

    @Test
    fun restoreWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(restoreSessionNotice = true))
        assertTrue("включённый возврат не записан", settingsOf(prefs).restoreSessionNotice)

        prefs.write(AppSettings(restoreSessionNotice = false))
        assertFalse("выключенный возврат не записан", settingsOf(prefs).restoreSessionNotice)
    }

    @Test
    fun roundTripKeepsEverySetting() {
        val changed = AppSettings(
            dedupWindowSeconds = 42,
            suppressWhenActive = true,
            skipOpenChatDone = true,
            skipOpenChatFailed = true,
            skipOpenChatInput = true,
            openLastChatOnStart = true,
            keepConnectionAwake = false,
            useLastWorkingLink = true,
            staticStatusIndicator = false,
            staticStatusText = false,
            noBackdropBlur = true,
            blockTelemetry = true,
            pageActiveInBackground = true,
            notifyAllChats = false,
            sessionNotice = SessionNotice.NONE,
            notificationSoundUri = "content://media/internal/audio/media/31",
            showSplash = false,
            retakeWakeLock = true,
            clearNoticesOnOpen = false,
            mergeChatNotices = false,
            showActiveChatsButton = false,
            showPreviousChatButton = true,
            showFavoritesButtons = false,
            backgroundIcon = BackgroundIcon.HOURGLASS,
            showStatusMiniature = false,
            pinchZoom = true,
            restoreSessionNotice = true,
            favoritesTree = false,
            pinnedChatsGlobal = true,
            chatRefs = true,
        )
        val prefs = mutablePreferencesOf()

        prefs.write(changed)

        assertEquals(changed, settingsOf(prefs))
    }


    @Test
    fun storedBackgroundIconIsRead() {
        val key = stringPreferencesKey(SettingsKeys.BACKGROUND_ICON)

        for (icon in BackgroundIcon.entries) {
            assertEquals(
                "положение $icon не прочитано",
                icon,
                settingsOf(preferencesOf(key to icon.storageName)).backgroundIcon,
            )
        }
    }

    @Test
    fun unknownBackgroundIconGivesStatic() {
        val key = stringPreferencesKey(SettingsKeys.BACKGROUND_ICON)

        assertEquals(
            "незнакомое имя дало не «Без анимации»",
            BackgroundIcon.STATIC,
            settingsOf(preferencesOf(key to "spinner")).backgroundIcon,
        )
        assertEquals(
            "пустое имя дало не «Без анимации»",
            BackgroundIcon.STATIC,
            settingsOf(preferencesOf(key to "")).backgroundIcon,
        )
    }

    @Test
    fun backgroundIconWritesBothWays() {
        val prefs = mutablePreferencesOf()

        for (icon in BackgroundIcon.entries) {
            prefs.write(AppSettings(backgroundIcon = icon))
            assertEquals("положение $icon не записано", icon, settingsOf(prefs).backgroundIcon)
        }
    }

    @Test
    fun storedChatNoticeFlagsAreRead() {
        // Значения по умолчанию при чтении — противоположные записанным: не прочитанный ключ выдаёт себя.
        val opposite = AppSettings(clearNoticesOnOpen = false, mergeChatNotices = false)
        val on = preferencesOf(
            booleanPreferencesKey(SettingsKeys.CLEAR_NOTICES_ON_OPEN) to true,
            booleanPreferencesKey(SettingsKeys.MERGE_CHAT_NOTICES) to true,
        )
        val off = preferencesOf(
            booleanPreferencesKey(SettingsKeys.CLEAR_NOTICES_ON_OPEN) to false,
            booleanPreferencesKey(SettingsKeys.MERGE_CHAT_NOTICES) to false,
        )

        assertTrue("записанное включение снятия не прочитано", settingsOf(on, opposite).clearNoticesOnOpen)
        assertTrue("записанное включение объединения не прочитано", settingsOf(on, opposite).mergeChatNotices)
        assertFalse("записанное выключение снятия не прочитано", settingsOf(off).clearNoticesOnOpen)
        assertFalse("записанное выключение объединения не прочитано", settingsOf(off).mergeChatNotices)
    }

    @Test
    fun chatNoticeFlagsWriteBothWays() {
        val prefs = mutablePreferencesOf()
        val opposite = AppSettings(clearNoticesOnOpen = false, mergeChatNotices = false)

        prefs.write(AppSettings(clearNoticesOnOpen = true, mergeChatNotices = true))
        assertTrue("включённое снятие не записано", settingsOf(prefs, opposite).clearNoticesOnOpen)
        assertTrue("включённое объединение не записано", settingsOf(prefs, opposite).mergeChatNotices)

        prefs.write(AppSettings(clearNoticesOnOpen = false, mergeChatNotices = false))
        assertFalse("выключенное снятие не записано", settingsOf(prefs).clearNoticesOnOpen)
        assertFalse("выключенное объединение не записано", settingsOf(prefs).mergeChatNotices)
    }

    // --- Кнопки шапки: чтение и запись трёх настроек (пункт 7.38). ---

    @Test
    fun storedChatButtonsFlagsAreRead() {
        // Значения по умолчанию при чтении — выключенные: не прочитанный ключ выдаёт себя; ключ проверяется
        // один, поэтому перепутанные имена полей видны сразу.
        val opposite = AppSettings(showActiveChatsButton = false, showPreviousChatButton = false, showFavoritesButtons = false)
        val active = booleanPreferencesKey(SettingsKeys.SHOW_ACTIVE_CHATS_BUTTON)
        val previous = booleanPreferencesKey(SettingsKeys.SHOW_PREVIOUS_CHAT_BUTTON)
        val favorites = booleanPreferencesKey(SettingsKeys.SHOW_FAVORITES_BUTTONS)

        assertTrue("записанное включение активных чатов не прочитано", settingsOf(preferencesOf(active to true), opposite).showActiveChatsButton)
        assertTrue("записанное включение предыдущего чата не прочитано", settingsOf(preferencesOf(previous to true), opposite).showPreviousChatButton)
        assertTrue("записанное включение избранного не прочитано", settingsOf(preferencesOf(favorites to true), opposite).showFavoritesButtons)

        assertFalse("записанное выключение активных чатов не прочитано", settingsOf(preferencesOf(active to false)).showActiveChatsButton)
        assertFalse("записанное выключение предыдущего чата не прочитано", settingsOf(preferencesOf(previous to false)).showPreviousChatButton)
        assertFalse("записанное выключение избранного не прочитано", settingsOf(preferencesOf(favorites to false)).showFavoritesButtons)
    }

    @Test
    fun chatButtonsFlagsWriteBothWays() {
        val prefs = mutablePreferencesOf()
        val opposite = AppSettings(showActiveChatsButton = false, showPreviousChatButton = false, showFavoritesButtons = false)

        prefs.write(AppSettings(showActiveChatsButton = true, showPreviousChatButton = false, showFavoritesButtons = false))
        assertTrue("включённые активные чаты не записаны", settingsOf(prefs, opposite).showActiveChatsButton)

        prefs.write(AppSettings(showActiveChatsButton = false, showPreviousChatButton = true, showFavoritesButtons = false))
        assertTrue("включённый предыдущий чат не записан", settingsOf(prefs, opposite).showPreviousChatButton)
        assertFalse("выключенные активные чаты не записаны", settingsOf(prefs).showActiveChatsButton)

        prefs.write(AppSettings(showActiveChatsButton = false, showPreviousChatButton = false, showFavoritesButtons = true))
        assertTrue("включённое избранное не записано", settingsOf(prefs, opposite).showFavoritesButtons)
        assertFalse("выключенный предыдущий чат не записан", settingsOf(prefs).showPreviousChatButton)
    }

    @Test
    fun storedTitleScrollReadsAndWrites() {
        val autoscroll = booleanPreferencesKey(SettingsKeys.AUTO_SCROLL_TITLES)
        val rate = floatPreferencesKey(SettingsKeys.TITLE_SCROLL_RATE)

        assertTrue("включённая автопрокрутка не прочитана", settingsOf(preferencesOf(autoscroll to true)).autoScrollTitles)
        assertEquals("скорость не прочитана", TitleScrollSpeed.SLOW, settingsOf(preferencesOf(rate to 0.5f)).titleScrollSpeed)

        val prefs = mutablePreferencesOf()
        prefs.write(AppSettings(autoScrollTitles = true, titleScrollSpeed = TitleScrollSpeed.FASTEST))
        val read = settingsOf(prefs)
        assertTrue("включённая автопрокрутка не записана", read.autoScrollTitles)
        assertEquals("скорость не записана", TitleScrollSpeed.FASTEST, read.titleScrollSpeed)
    }

    @Test
    fun unfamiliarTitleScrollRateGivesDefault() {
        val rate = floatPreferencesKey(SettingsKeys.TITLE_SCROLL_RATE)
        assertEquals("незнакомый множитель читается не по умолчанию", TitleScrollSpeed.DEFAULT, settingsOf(preferencesOf(rate to 0.25f)).titleScrollSpeed)
    }

    // --- Автоодобрение: четыре переключателя и список проектов (пункт 7.45). ---

    @Test
    fun autoApproveSettingsRoundTrip() {
        val changed = AppSettings(
            autoApproveFullAccess = true,
            autoApproveFullAccessConfirm = true,
            autoApproveWorkflow = true,
            autoApproveSubagents = true,
            autoApproveProjects = listOf("local::proj-main", "", "remote::site"),
        )
        val prefs = mutablePreferencesOf()

        prefs.write(changed)

        assertEquals(changed, settingsOf(prefs))
    }

    @Test
    fun storedAutoApproveFlagsAreRead() {
        val prefs = preferencesOf(
            booleanPreferencesKey(SettingsKeys.AUTO_APPROVE_FULL_ACCESS) to true,
            booleanPreferencesKey(SettingsKeys.AUTO_APPROVE_FULL_ACCESS_CONFIRM) to true,
            booleanPreferencesKey(SettingsKeys.AUTO_APPROVE_WORKFLOW) to true,
            booleanPreferencesKey(SettingsKeys.AUTO_APPROVE_SUBAGENTS) to true,
        )

        val settings = settingsOf(prefs)

        assertTrue("полный доступ не прочитан", settings.autoApproveFullAccess)
        assertTrue("подтверждение полного доступа не прочитано", settings.autoApproveFullAccessConfirm)
        assertTrue("рабочие процессы не прочитаны", settings.autoApproveWorkflow)
        assertTrue("субагенты не прочитаны", settings.autoApproveSubagents)
    }

    @Test
    fun storedAutoApproveProjectsAreRead() {
        val key = stringPreferencesKey(SettingsKeys.AUTO_APPROVE_PROJECTS)
        val prefs = preferencesOf(key to "[\"local::proj-main\",\"\",\"remote::site\"]")

        assertEquals(
            listOf("local::proj-main", "", "remote::site"),
            settingsOf(prefs).autoApproveProjects,
        )
    }

    @Test
    fun brokenAutoApproveProjectsJsonReadsEmpty() {
        val key = stringPreferencesKey(SettingsKeys.AUTO_APPROVE_PROJECTS)
        val malformed = preferencesOf(key to "[не JSON")
        val notArray = preferencesOf(key to "{\"project\":\"local::p\"}")

        assertEquals("битый JSON дал непустой список", emptyList<String>(), settingsOf(malformed).autoApproveProjects)
        assertEquals("JSON-объект дал непустой список", emptyList<String>(), settingsOf(notArray).autoApproveProjects)
    }

    @Test
    fun mixedAutoApproveProjectsArrayReadsEmpty() {
        val key = stringPreferencesKey(SettingsKeys.AUTO_APPROVE_PROJECTS)
        val mixed = preferencesOf(key to "[\"local::p\",1]")
        val nested = preferencesOf(key to "[\"local::p\",[\"remote::p\"]]")

        assertEquals("нестроковый элемент дал непустой список", emptyList<String>(), settingsOf(mixed).autoApproveProjects)
        assertEquals("вложенный массив дал непустой список", emptyList<String>(), settingsOf(nested).autoApproveProjects)
    }

    // --- Миниатюра состояния на значке телефона (пункт 7.42). ---

    @Test
    fun storedShowStatusMiniatureIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.SHOW_STATUS_MINIATURE)

        assertFalse(
            "записанное выключение миниатюры не прочитано",
            settingsOf(preferencesOf(key to false)).showStatusMiniature,
        )
        assertTrue(
            "записанное включение миниатюры не прочитано",
            settingsOf(preferencesOf(key to true), AppSettings(showStatusMiniature = false)).showStatusMiniature,
        )
    }

    @Test
    fun missingShowStatusMiniatureGivesDefault() {
        assertTrue(
            "отсутствие ключа дало не значение по умолчанию",
            settingsOf(preferencesOf()).showStatusMiniature,
        )
        assertFalse(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(showStatusMiniature = false)).showStatusMiniature,
        )
    }

    @Test
    fun showStatusMiniatureWritesBothWays() {
        val prefs = mutablePreferencesOf()
        val opposite = AppSettings(showStatusMiniature = true)

        prefs.write(AppSettings(showStatusMiniature = false))
        assertFalse(
            "выключенная миниатюра не записана",
            settingsOf(prefs, opposite).showStatusMiniature,
        )

        prefs.write(AppSettings(showStatusMiniature = true))
        assertTrue("включённая миниатюра не записана", settingsOf(prefs).showStatusMiniature)
    }

    // --- Масштабирование страницы щипком (пункт 7.50). ---

    @Test
    fun storedPinchZoomIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.PINCH_ZOOM)
        val defaults = AppSettings(pinchZoom = true)

        assertTrue(
            "записанное включение масштабирования не прочитано",
            settingsOf(preferencesOf(key to true)).pinchZoom,
        )
        assertFalse(
            "записанное выключение масштабирования не прочитано",
            settingsOf(preferencesOf(key to false), defaults).pinchZoom,
        )
    }

    @Test
    fun missingPinchZoomGivesDefaults() {
        // Отсутствие ключа даёт значение defaults: у boolean нет незнакомого имени.
        assertTrue(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(pinchZoom = true)).pinchZoom,
        )
        assertFalse(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(pinchZoom = false)).pinchZoom,
        )
    }

    @Test
    fun pinchZoomWritesBothWays() {
        val prefs = mutablePreferencesOf()
        val opposite = AppSettings(pinchZoom = true)

        prefs.write(AppSettings(pinchZoom = true))
        assertTrue("включённое масштабирование не записано", settingsOf(prefs).pinchZoom)

        prefs.write(AppSettings(pinchZoom = false))
        assertFalse(
            "выключенное масштабирование не записано",
            settingsOf(prefs, opposite).pinchZoom,
        )
    }

    // --- Открытие артефактов (пункты 7.51–7.52). ---

    @Test
    fun storedOpenArtifactsIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.OPEN_ARTIFACTS)
        // Значение по умолчанию противоположно записанному: не прочитанный ключ выдаёт себя.
        assertTrue(
            "записанное включение открытия артефактов не прочитано",
            settingsOf(preferencesOf(key to true), AppSettings(openArtifacts = false)).openArtifacts,
        )
        assertFalse(
            "записанное выключение открытия артефактов не прочитано",
            settingsOf(preferencesOf(key to false), AppSettings(openArtifacts = true)).openArtifacts,
        )
    }

    @Test
    fun openArtifactsWritesBothWays() {
        val prefs = mutablePreferencesOf()
        val opposite = AppSettings(openArtifacts = true)

        prefs.write(AppSettings(openArtifacts = true))
        assertTrue("включённое открытие артефактов не записано", settingsOf(prefs).openArtifacts)

        prefs.write(AppSettings(openArtifacts = false))
        assertFalse(
            "выключенное открытие артефактов не записано",
            settingsOf(prefs, opposite).openArtifacts,
        )
    }

    // --- Блокировка телеметрии страницы (пункт 7.35). ---

    @Test
    fun storedBlockTelemetryIsRead() {
        assertEquals("ключ блокировки телеметрии", "block_telemetry", SettingsKeys.BLOCK_TELEMETRY)
        val key = booleanPreferencesKey(SettingsKeys.BLOCK_TELEMETRY)

        assertTrue(
            "записанное включение блокировки не прочитано",
            settingsOf(preferencesOf(key to true), AppSettings(blockTelemetry = false)).blockTelemetry,
        )
        assertFalse(
            "записанное выключение блокировки не прочитано",
            settingsOf(preferencesOf(key to false), AppSettings(blockTelemetry = true)).blockTelemetry,
        )
    }

    @Test
    fun missingBlockTelemetryGivesDefaults() {
        assertFalse(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(blockTelemetry = false)).blockTelemetry,
        )
        assertTrue(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(blockTelemetry = true)).blockTelemetry,
        )
    }

    @Test
    fun blockTelemetryWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(blockTelemetry = true))
        assertTrue(
            "включённая блокировка не записана",
            settingsOf(prefs, AppSettings(blockTelemetry = false)).blockTelemetry,
        )

        prefs.write(AppSettings(blockTelemetry = false))
        assertFalse(
            "выключенная блокировка не записана",
            settingsOf(prefs, AppSettings(blockTelemetry = true)).blockTelemetry,
        )
    }

    // --- Скрытие окна на снимках экрана (этап 6, шаг 2). ---

    @Test
    fun hideOnScreenshotsKeyHasExpectedName() {
        assertEquals("hide_on_screenshots", SettingsKeys.HIDE_ON_SCREENSHOTS)
    }

    @Test
    fun storedHideOnScreenshotsIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.HIDE_ON_SCREENSHOTS)

        assertTrue(
            "записанное включение скрытия не прочитано",
            settingsOf(preferencesOf(key to true), AppSettings(hideOnScreenshots = false)).hideOnScreenshots,
        )
        assertFalse(
            "записанное выключение скрытия не прочитано",
            settingsOf(preferencesOf(key to false), AppSettings(hideOnScreenshots = true)).hideOnScreenshots,
        )
    }

    @Test
    fun missingHideOnScreenshotsGivesDefaults() {
        assertFalse(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(hideOnScreenshots = false)).hideOnScreenshots,
        )
        assertTrue(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(hideOnScreenshots = true)).hideOnScreenshots,
        )
    }

    @Test
    fun foreignTypeHideOnScreenshotsGivesDefaults() {
        val prefs = preferencesOf(stringPreferencesKey(SettingsKeys.HIDE_ON_SCREENSHOTS) to "true")

        assertTrue(
            "чужой тип дал не defaults",
            settingsOf(prefs, AppSettings(hideOnScreenshots = true)).hideOnScreenshots,
        )
        assertFalse(
            "чужой тип дал не defaults",
            settingsOf(prefs, AppSettings(hideOnScreenshots = false)).hideOnScreenshots,
        )
    }

    @Test
    fun hideOnScreenshotsWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(hideOnScreenshots = true))
        assertTrue(
            "включённое скрытие не записано",
            settingsOf(prefs, AppSettings(hideOnScreenshots = false)).hideOnScreenshots,
        )

        prefs.write(AppSettings(hideOnScreenshots = false))
        assertFalse(
            "выключенное скрытие не записано",
            settingsOf(prefs, AppSettings(hideOnScreenshots = true)).hideOnScreenshots,
        )
    }

    // --- Дерево чатов (пункт 7.49): вид избранного и общий раздел закреплённых. ---

    @Test
    fun chatTreeKeysHaveExpectedNames() {
        assertEquals("favorites_tree", SettingsKeys.FAVORITES_TREE)
        assertEquals("pinned_chats_global", SettingsKeys.PINNED_CHATS_GLOBAL)
    }

    // --- Отсылки к другим чатам (пункт 7.41): ключ chat_refs. ---

    @Test
    fun chatRefsKeyHasExpectedName() {
        assertEquals("chat_refs", SettingsKeys.CHAT_REFS)
    }

    @Test
    fun storedChatRefsIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.CHAT_REFS)

        assertTrue(
            "записанное включение отсылок не прочитано",
            settingsOf(preferencesOf(key to true), AppSettings(chatRefs = false)).chatRefs,
        )
        assertFalse(
            "записанное выключение отсылок не прочитано",
            settingsOf(preferencesOf(key to false), AppSettings(chatRefs = true)).chatRefs,
        )
    }

    @Test
    fun missingChatRefsGivesDefaults() {
        assertFalse(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(chatRefs = false)).chatRefs,
        )
        assertTrue(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(chatRefs = true)).chatRefs,
        )
    }

    @Test
    fun foreignTypeChatRefsGivesDefaults() {
        // Ключ того же имени с чужим типом не должен включать настройку.
        val prefs = preferencesOf(stringPreferencesKey(SettingsKeys.CHAT_REFS) to "true")

        assertTrue(
            "чужой тип дал не defaults",
            settingsOf(prefs, AppSettings(chatRefs = true)).chatRefs,
        )
        assertFalse(
            "чужой тип дал не defaults",
            settingsOf(prefs, AppSettings(chatRefs = false)).chatRefs,
        )
    }

    @Test
    fun chatRefsWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(chatRefs = true))
        assertTrue(
            "включённые отсылки не записаны",
            settingsOf(prefs, AppSettings(chatRefs = false)).chatRefs,
        )

        prefs.write(AppSettings(chatRefs = false))
        assertFalse(
            "выключенные отсылки не записаны",
            settingsOf(prefs, AppSettings(chatRefs = true)).chatRefs,
        )
    }

    @Test
    fun storedFavoritesTreeIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.FAVORITES_TREE)

        assertTrue(
            "записанное включение дерева избранного не прочитано",
            settingsOf(preferencesOf(key to true), AppSettings(favoritesTree = false)).favoritesTree,
        )
        assertFalse(
            "записанное выключение дерева избранного не прочитано",
            settingsOf(preferencesOf(key to false), AppSettings(favoritesTree = true)).favoritesTree,
        )
    }

    @Test
    fun missingFavoritesTreeGivesDefaults() {
        assertTrue(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(favoritesTree = true)).favoritesTree,
        )
        assertFalse(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(favoritesTree = false)).favoritesTree,
        )
    }

    @Test
    fun favoritesTreeWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(favoritesTree = false))
        assertFalse(
            "выключенное дерево избранного не записано",
            settingsOf(prefs, AppSettings(favoritesTree = true)).favoritesTree,
        )

        prefs.write(AppSettings(favoritesTree = true))
        assertTrue(
            "включённое дерево избранного не записано",
            settingsOf(prefs, AppSettings(favoritesTree = false)).favoritesTree,
        )
    }

    @Test
    fun storedPinnedChatsGlobalIsRead() {
        val key = booleanPreferencesKey(SettingsKeys.PINNED_CHATS_GLOBAL)

        assertTrue(
            "записанное включение общего раздела не прочитано",
            settingsOf(preferencesOf(key to true), AppSettings(pinnedChatsGlobal = false)).pinnedChatsGlobal,
        )
        assertFalse(
            "записанное выключение общего раздела не прочитано",
            settingsOf(preferencesOf(key to false), AppSettings(pinnedChatsGlobal = true)).pinnedChatsGlobal,
        )
    }

    @Test
    fun missingPinnedChatsGlobalGivesDefaults() {
        assertTrue(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(pinnedChatsGlobal = true)).pinnedChatsGlobal,
        )
        assertFalse(
            "отсутствие ключа дало не defaults",
            settingsOf(preferencesOf(), AppSettings(pinnedChatsGlobal = false)).pinnedChatsGlobal,
        )
    }

    @Test
    fun pinnedChatsGlobalWritesBothWays() {
        val prefs = mutablePreferencesOf()

        prefs.write(AppSettings(pinnedChatsGlobal = true))
        assertTrue(
            "включённый общий раздел не записан",
            settingsOf(prefs, AppSettings(pinnedChatsGlobal = false)).pinnedChatsGlobal,
        )

        prefs.write(AppSettings(pinnedChatsGlobal = false))
        assertFalse(
            "выключенный общий раздел не записан",
            settingsOf(prefs, AppSettings(pinnedChatsGlobal = true)).pinnedChatsGlobal,
        )
    }

    // --- Язык приложения (пункт 7.27). ---

    @Test
    fun appLanguageKeyAndStoredValuesAreRead() {
        assertEquals("app_language", SettingsKeys.APP_LANGUAGE)
        val key = stringPreferencesKey(SettingsKeys.APP_LANGUAGE)

        val read = AppLanguage.entries.map { language ->
            settingsOf(preferencesOf(key to language.storageName)).appLanguage
        }

        assertEquals(AppLanguage.entries.toList(), read)
    }

    @Test
    fun missingAppLanguageGivesSystem() {
        assertEquals(AppLanguage.SYSTEM, settingsOf(preferencesOf()).appLanguage)
    }

    @Test
    fun unknownAppLanguageGivesSystem() {
        val key = stringPreferencesKey(SettingsKeys.APP_LANGUAGE)

        assertEquals(AppLanguage.SYSTEM, settingsOf(preferencesOf(key to "klingon")).appLanguage)
        assertEquals(AppLanguage.SYSTEM, settingsOf(preferencesOf(key to "")).appLanguage)
    }

    @Test
    fun foreignTypeAppLanguageGivesSystem() {
        val prefs = preferencesOf(booleanPreferencesKey(SettingsKeys.APP_LANGUAGE) to true)

        assertEquals(
            "чужой тип дал не SYSTEM",
            AppLanguage.SYSTEM,
            settingsOf(prefs, AppSettings(appLanguage = AppLanguage.EN)).appLanguage,
        )
    }

    @Test
    fun appLanguageWritesAllValues() {
        val read = AppLanguage.entries.map { language ->
            val prefs = mutablePreferencesOf()
            prefs.write(AppSettings(appLanguage = language))
            settingsOf(prefs).appLanguage
        }

        assertEquals(AppLanguage.entries.toList(), read)
    }
}
