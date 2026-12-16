package ru.obutrimov.zcodeagent.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagWhitelistTest {

    private val visibilityFields =
        setOf("stage", "shown", "windowVis", "viewVis", "attached", "resumed")

    @Test
    fun webviewVisibilityAllowsExactlyVisibilityFields() {
        val actual = Diag.allowedFields["webview_visibility"]
        assertEquals(visibilityFields, actual)
    }

    @Test
    fun webviewVisibilityForbidsSensitiveFields() {
        val actual = Diag.allowedFields["webview_visibility"].orEmpty()
        val leaked = actual intersect setOf("url", "sid", "query")
        assertTrue("в белый список попали запрещённые поля: $leaked", leaked.isEmpty())
    }

    @Test
    fun oauthStartAllowsOnlyHost() {
        assertEquals(setOf("host"), Diag.allowedFields["oauth_start"])
    }

    @Test
    fun notificationEventsAllowNoText() {
        val notificationFields =
            setOf("stage", "ok", "name", "state", "kind", "open", "reason", "pending")
        val events = setOf(
            "shim_injected",
            "bridge_attached",
            "bridge_counter",
            "ws_state",
            "notify_in",
            "notify_shown",
            "notify_dropped",
            "notify_open",
            "chat_switch",
            "favorite_save",
        )
        for (event in events) {
            val declared = Diag.allowedFields[event]
            assertTrue("события $event нет в белом списке", declared != null)
            val fields = declared.orEmpty()
            assertTrue("у события $event нет полей", fields.isNotEmpty())
            // dropped — логический маркер только у notify_open; остальным событиям поле остаётся запрещённым
            val allowed = if (event == "notify_open") notificationFields + "dropped" else notificationFields
            val extra = fields - allowed
            assertTrue("у события $event лишние поля: $extra", extra.isEmpty())
            val leaked = fields intersect setOf("title", "body", "text", "tag", "url")
            assertTrue("у события $event запрещённые поля: $leaked", leaked.isEmpty())
        }
    }

    @Test
    fun valuesLoseControlCharsAndLength() {
        assertEquals("управляющий символ не заменён пробелом", "a b", Diag.renderValue("a\nb"))
        assertEquals("длинное значение не обрезано до 64 символов", "x".repeat(64), Diag.renderValue("x".repeat(100)))
    }

    @Test
    fun bridgeSettingsAndOpenEventsAllowOnlyTheirFields() {
        assertEquals(setOf("reason"), Diag.allowedFields["bridge_dropped"])
        assertEquals(setOf("ok"), Diag.allowedFields["settings_save"])
        assertEquals(setOf("pending", "dropped"), Diag.allowedFields["notify_open"])
    }

    @Test
    fun restoreEventsAllowOnlyTheirFields() {
        assertEquals(setOf("attempt", "decision"), Diag.allowedFields["service_restart"])
        assertEquals(setOf("attempt"), Diag.allowedFields["restore_done"])
        assertEquals(setOf("reason"), Diag.allowedFields["restore_failed"])
        assertEquals(setOf("attempt"), Diag.allowedFields["page_takeover"])
    }

    @Test
    fun wakeLockEventAllowsOnlyFlag() {
        assertEquals(setOf("on"), Diag.allowedFields["wake_lock"])
    }

    @Test
    fun exitEventAllowsOnlyKind() {
        assertEquals(setOf("kind"), Diag.allowedFields["prev_exit"])
    }

    @Test
    fun linkAdoptedAllowsOnlyChanged() {
        assertEquals(
            "у link_adopted единственное поле changed — без URL и sid",
            setOf("changed"),
            Diag.allowedFields["link_adopted"],
        )
    }

    @Test
    fun visibilityKeptAllowsNoFields() {
        assertEquals(
            "у webview_visibility_kept нет полей — событие только фиксирует подмену видимости",
            emptySet<String>(),
            Diag.allowedFields["webview_visibility_kept"],
        )
    }

    @Test
    fun chatEventsAllowOnlyTheirFields() {
        assertEquals(
            "у favorite_changed единственное поле on — без названия и ключа чата",
            setOf("on"),
            Diag.allowedFields["favorite_changed"],
        )
        assertEquals(setOf("ok"), Diag.allowedFields["favorite_save"])
        assertEquals(setOf("kind"), Diag.allowedFields["chat_switch"])
        assertEquals(
            "у chat_renamed единственное поле ok — без названий и ключей чата",
            setOf("ok"),
            Diag.allowedFields["chat_renamed"],
        )
    }

    @Test
    fun statsEventAllowsOnlyNumbers() {
        assertEquals(
            "у session_stats только числа — без названий и ключей чатов",
            setOf("active", "attention"),
            Diag.allowedFields["session_stats"],
        )
    }

    @Test
    fun soundAppliedAllowsOnlyChanged() {
        assertEquals(
            "у sound_applied единственное поле changed — без URI и названий звука",
            setOf("changed"),
            Diag.allowedFields["sound_applied"],
        )
    }

    @Test
    fun splashShownAllowsNoFields() {
        assertEquals(
            "у splash_shown нет полей — событие только фиксирует показ заставки",
            emptySet<String>(),
            Diag.allowedFields["splash_shown"],
        )
    }

    @Test
    fun appLaunchAllowsOnlyKind() {
        assertEquals(
            "у app_launch единственное поле kind — вид запуска приложения, без названий чатов и данных ссылки",
            setOf("kind"),
            Diag.allowedFields["app_launch"],
        )
    }

    @Test
    fun wakeRetakeAllowsNoFields() {
        assertEquals(
            "у wake_retake нет полей — событие только фиксирует повторный захват замка",
            emptySet<String>(),
            Diag.allowedFields["wake_retake"],
        )
    }


    @Test
    fun linkStateAllowsOnAndState() {
        assertEquals(
            "у link_state поля on и state — имя состояния транспорта из списка, без текста страницы",
            setOf("on", "state"),
            Diag.allowedFields["link_state"],
        )
    }

    @Test
    fun linkAlertAllowsOnAndKept() {
        assertEquals("у link_alert поля on и kept — без текста страницы", setOf("on", "kept"), Diag.allowedFields["link_alert"])
    }

    @Test
    fun linkRestoredAllowsNoFields() {
        assertEquals(
            "у link_restored нет полей — событие только фиксирует объявленное звуком восстановление",
            emptySet<String>(),
            Diag.allowedFields["link_restored"],
        )
    }

    @Test
    fun noticeRestoredAllowsNoFields() {
        assertEquals(
            "у notice_restored нет полей — событие только фиксирует возврат смахнутого уведомления",
            emptySet<String>(),
            Diag.allowedFields["notice_restored"],
        )
    }

    @Test
    fun qrEventsAllowOnlyOutcomeFields() {
        assertEquals(
            "у camera_permission единственное поле granted",
            setOf("granted"),
            Diag.allowedFields["camera_permission"],
        )
        assertEquals(
            "у qr_scan единственное поле result — без текста QR и ссылки",
            setOf("result"),
            Diag.allowedFields["qr_scan"],
        )
    }

    @Test
    fun pageFailureAllowsOnlyReason() {
        assertEquals(
            "у page_failure единственное поле reason — имя причины без текста страницы",
            setOf("reason"),
            Diag.allowedFields["page_failure"],
        )
    }


    @Test
    fun autoApproveEventAllowsKindAndElsewhere() {
        assertEquals(
            "у auto_approve только kind и elsewhere — без названий, ключей и идентификаторов",
            setOf("kind", "elsewhere"),
            Diag.allowedFields["auto_approve"],
        )
    }

    @Test
    fun autoApproveSwitchAllowsOnlyFlag() {
        assertEquals(
            "у auto_approve_switch единственное поле on",
            setOf("on"),
            Diag.allowedFields["auto_approve_switch"],
        )
    }

    @Test
    fun noticeCountEventsAllowOnlyNumber() {
        // Снятие и объединение уведомлений: только число — без названий чатов и текста уведомлений.
        assertEquals(setOf("n"), Diag.allowedFields["notify_cleared"])
        assertEquals(setOf("n"), Diag.allowedFields["notify_merged"])
    }

    @Test
    fun artifactEventsAllowOnlyOutcomeFields() {
        // Открытие артефакта: только вид и причина отказа — без имён файлов и содержимого.
        assertEquals(setOf("kind"), Diag.allowedFields["artifact_opened"])
        assertEquals(setOf("reason"), Diag.allowedFields["artifact_open_failed"])
    }

    @Test
    fun fileChooserAllowsOnlyResultAndCount() {
        assertEquals(
            "у file_chooser только result и count — без имён, адресов, типов и размеров",
            setOf("result", "count"),
            Diag.allowedFields["file_chooser"],
        )
    }
}
