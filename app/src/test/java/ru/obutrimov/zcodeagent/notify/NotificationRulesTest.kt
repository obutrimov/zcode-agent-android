package ru.obutrimov.zcodeagent.notify

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.obutrimov.zcodeagent.settings.AppSettings

class NotificationRulesTest {

    @Before
    fun installVendorTables() {
        VendorNotificationResources.install()
    }

    private fun input(
        title: String = "Task completed",
        body: String = "Task: Отчёт за неделю",
        originOpen: Boolean? = null,
        tag: String = "event-1",
        id: String? = null,
        taskTitle: String? = null,
    ) = IncomingNotification(title = title, body = body, tag = tag, originOpen = originOpen, id = id, taskTitle = taskTitle)

    private fun show(kind: NotificationKind, taskTitle: String? = null) =
        NotificationDecision.Show(kind = kind, taskTitle = taskTitle)

    /** Решение для события в фоне с настройками по умолчанию: правила активного приложения не участвуют. */
    private fun decideInBackground(input: IncomingNotification) =
        NotificationRules.decide(input, AppSettings(), appActive = false, dedup = DedupGate { 0L }, nowMs = 0L)

    @Test
    fun duplicateInsideWindowDropped() {
        var now = 0L
        val gate = DedupGate { now }
        assertTrue(gate.allow("key", 10))
        now = 9_999L
        assertFalse(gate.allow("key", 10))
    }

    @Test
    fun duplicateAfterWindowShown() {
        var now = 0L
        val gate = DedupGate { now }
        assertTrue(gate.allow("key", 10))
        now = 9_999L
        assertFalse(gate.allow("key", 10))
        now = 10_000L
        assertTrue(gate.allow("key", 10))
    }

    @Test
    fun zeroWindowNeverDedup() {
        var now = 0L
        val gate = DedupGate { now }
        assertTrue(gate.allow("key", 0))
        assertTrue(gate.allow("key", 0))
        assertTrue(gate.allow("key", -5))
    }

    @Test
    fun differentContentNotDedup() {
        val gate = DedupGate { 0L }
        val first = input(body = "Task: Первый")
        val second = input(body = "Task: Второй")
        assertEquals(show(NotificationKind.TASK_DONE, "Первый"), NotificationRules.decide(first, AppSettings(), appActive = false, dedup = gate, nowMs = 0L))
        assertEquals(show(NotificationKind.TASK_DONE, "Второй"), NotificationRules.decide(second, AppSettings(), appActive = false, dedup = gate, nowMs = 0L))
    }

    @Test
    fun suppressedInActiveApp() {
        val settings = AppSettings(suppressWhenActive = true)
        val decision = NotificationRules.decide(input(originOpen = false), settings, appActive = true, dedup = DedupGate { 0L }, nowMs = 0L)
        assertEquals(NotificationDecision.Drop(DropReason.ACTIVE), decision)
    }

    @Test
    fun shownInActiveAppByDefault() {
        val decision = NotificationRules.decide(input(originOpen = false), AppSettings(), appActive = true, dedup = DedupGate { 0L }, nowMs = 0L)
        assertEquals(show(NotificationKind.TASK_DONE, "Отчёт за неделю"), decision)
    }

    @Test
    fun skipOpenChatDropsOnlyWhenChatIsOpen() {
        val settings = AppSettings(skipOpenChatDone = true)
        assertEquals(
            NotificationDecision.Drop(DropReason.OPEN_CHAT),
            NotificationRules.decide(input(originOpen = true), settings, appActive = true, dedup = DedupGate { 0L }, nowMs = 0L),
        )
        assertEquals(
            show(NotificationKind.TASK_DONE, "Отчёт за неделю"),
            NotificationRules.decide(input(originOpen = false), settings, appActive = true, dedup = DedupGate { 0L }, nowMs = 0L),
        )
        assertEquals(
            show(NotificationKind.TASK_DONE, "Отчёт за неделю"),
            NotificationRules.decide(input(originOpen = null), settings, appActive = true, dedup = DedupGate { 0L }, nowMs = 0L),
        )
    }

    @Test
    fun skipOpenChatIsPerType() {
        val settings = AppSettings(skipOpenChatDone = true)
        val failed = NotificationRules.decide(
            input(title = "Task error occurred", originOpen = true),
            settings,
            appActive = true,
            dedup = DedupGate { 0L },
            nowMs = 0L,
        )
        assertEquals(show(NotificationKind.TASK_FAILED, "Отчёт за неделю"), failed)
        val needsInput = NotificationRules.decide(
            input(title = "Your response is needed", body = "Какой вариант?", originOpen = true),
            settings,
            appActive = true,
            dedup = DedupGate { 0L },
            nowMs = 0L,
        )
        assertEquals(show(NotificationKind.NEEDS_INPUT), needsInput)
    }

    @Test
    fun backgroundIgnoresForegroundRules() {
        val settings = AppSettings(
            suppressWhenActive = true,
            skipOpenChatDone = true,
            skipOpenChatFailed = true,
            skipOpenChatInput = true,
        )
        val decision = NotificationRules.decide(input(originOpen = true), settings, appActive = false, dedup = DedupGate { 0L }, nowMs = 0L)
        assertEquals(show(NotificationKind.TASK_DONE, "Отчёт за неделю"), decision)
    }

    @Test
    fun attentionHasNoOpenChatFlag() {
        val settings = AppSettings(
            skipOpenChatDone = true,
            skipOpenChatFailed = true,
            skipOpenChatInput = true,
        )
        val decision = NotificationRules.decide(
            input(title = "Соединение восстановлено", body = "Страница перезагружена", originOpen = true),
            settings,
            appActive = true,
            dedup = DedupGate { 0L },
            nowMs = 0L,
        )
        assertEquals(show(NotificationKind.ATTENTION), decision)
    }

    @Test
    fun decisionCarriesKindAndTaskTitle() {
        assertEquals(
            show(NotificationKind.TASK_DONE, "Отчёт за неделю"),
            NotificationRules.decide(
                input(title = "Задача завершена", body = "Задача: Отчёт за неделю"),
                AppSettings(),
                appActive = false,
                dedup = DedupGate { 0L },
                nowMs = 0L,
            ),
        )
            assertEquals(
                show(NotificationKind.NEEDS_INPUT),
                NotificationRules.decide(
                    input(title = "Требуется ваш ответ", body = "Какой вариант?"),
                    AppSettings(),
                    appActive = false,
                    dedup = DedupGate { 0L },
                    nowMs = 0L,
                ),
            )
        }

    @Test
    fun dedupKeyDoesNotCollideAcrossFields() {
        val first = input(tag = "a\u0000b", title = "c")
        val second = input(tag = "a", title = "b\u0000c")
        assertNotEquals(
            "тег одного события с заголовком другого склеиваются в один ключ",
            NotificationRules.dedupKey(first),
            NotificationRules.dedupKey(second),
        )
        assertEquals(
            "одинаковые события дают разные ключи",
            NotificationRules.dedupKey(first),
            NotificationRules.dedupKey(input(tag = "a\u0000b", title = "c")),
        )
    }

    @Test
    fun gateEvictsOldestKeyAtCapacity() {
        val gate = DedupGate { 1_000L }
        for (index in 0 until 200) {
            assertTrue("ключ $index не допущен", gate.allow("key-$index", 10))
        }
        assertTrue("201-й ключ не допущен", gate.allow("key-200", 10))
        assertTrue("вытесненный ключ не допущен повторно", gate.allow("key-0", 10))
        assertFalse("ключ 200-й не отброшен внутри окна", gate.allow("key-199", 10))
    }

    @Test
    fun skipOpenChatDropsFailedWhenChatOpen() {
        val decision = NotificationRules.decide(
            input(title = "Task error occurred", originOpen = true),
            AppSettings(skipOpenChatFailed = true),
            appActive = true,
            dedup = DedupGate { 0L },
            nowMs = 0L,
        )
        assertEquals(NotificationDecision.Drop(DropReason.OPEN_CHAT), decision)
    }

    @Test
    fun skipOpenChatDropsInputWhenChatOpen() {
        val decision = NotificationRules.decide(
            input(title = "Your response is needed", body = "Какой вариант?", originOpen = true),
            AppSettings(skipOpenChatInput = true),
            appActive = true,
            dedup = DedupGate { 0L },
            nowMs = 0L,
        )
        assertEquals(NotificationDecision.Drop(DropReason.OPEN_CHAT), decision)
    }

    @Test
    fun dedupGoesBeforeSuppression() {
        val settings = AppSettings(suppressWhenActive = true)
        val gate = DedupGate { 0L }
        val first = NotificationRules.decide(input(), settings, appActive = true, dedup = gate, nowMs = 0L)
        assertEquals(NotificationDecision.Drop(DropReason.ACTIVE), first)
        val repeat = NotificationRules.decide(input(), settings, appActive = true, dedup = gate, nowMs = 0L)
        assertEquals(NotificationDecision.Drop(DropReason.DEDUP), repeat)
    }

    @Test
    fun suppressionGoesBeforeOpenChatRule() {
        val decision = NotificationRules.decide(
            input(originOpen = true),
            AppSettings(suppressWhenActive = true, skipOpenChatDone = true),
            appActive = true,
            dedup = DedupGate { 0L },
            nowMs = 0L,
        )
        assertEquals(NotificationDecision.Drop(DropReason.ACTIVE), decision)
    }

    @Test
    fun blockedWhenChannelDisabled() {
        assertTrue(
            "уведомления включены, но канал отключён",
            notificationsBlocked(enabled = true, channelImportance = NotificationManager.IMPORTANCE_NONE),
        )
        assertFalse(
            "уведомления включены и канал работает",
            notificationsBlocked(enabled = true, channelImportance = NotificationManager.IMPORTANCE_DEFAULT),
        )
        assertFalse("канал ещё не создан", notificationsBlocked(enabled = true, channelImportance = null))
        assertTrue(
            "уведомления отключены системой",
            notificationsBlocked(enabled = false, channelImportance = NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    @Test
    fun shimTaskTitleUsedForDoneFailedAndInput() {
        // Префикса «Заголовок→ » нет в BODY_PREFIXES: название даёт только шим.
        assertEquals(
            "завершённая задача",
            show(NotificationKind.TASK_DONE, "Отчёт за неделю"),
            decideInBackground(input(body = "Заголовок→ Отчёт за неделю", taskTitle = "Отчёт за неделю")),
        )
        assertEquals(
            "упавшая задача",
            show(NotificationKind.TASK_FAILED, "Сборка упала"),
            decideInBackground(input(title = "Task error occurred", body = "Заголовок→ Сборка упала", taskTitle = "Сборка упала")),
        )
        // Вопрос: название от шима идёт в решение — по нему нажатие открывает тот чат.
        assertEquals(
            "вопрос",
            show(NotificationKind.NEEDS_INPUT, "Выбор варианта"),
            decideInBackground(input(title = "Your response is needed", body = "Заголовок→ Выбор варианта", taskTitle = "Выбор варианта")),
        )
        // Вопрос без названия от шима: тело вопроса префикс не несёт, названия нет.
        assertEquals(
            "вопрос без названия от шима",
            show(NotificationKind.NEEDS_INPUT),
            decideInBackground(input(title = "Your response is needed", body = "Какой вариант выбрать?")),
        )
        assertEquals(
            "незнакомый тип",
            show(NotificationKind.ATTENTION),
            decideInBackground(input(title = "Соединение восстановлено", body = "Görev: Что-то ещё", taskTitle = "Что-то ещё")),
        )
        // Без названия из шима текст разбирается по BODY_PREFIXES, как раньше.
        for (prefix in NotificationTitles.BODY_PREFIXES) {
            assertEquals(
                "префикс «$prefix»",
                show(NotificationKind.TASK_DONE, "Отчёт за неделю"),
                decideInBackground(input(body = prefix + "Отчёт за неделю")),
            )
        }
    }

    @Test
    fun kindComesFromIdWhenTitleIsUnknown() {
        assertEquals(
            "завершённая задача",
            show(NotificationKind.TASK_DONE, "Отчёт за неделю"),
            decideInBackground(
                input(
                    title = "Görev tamamlandı",
                    body = "Görev: Отчёт за неделю",
                    id = "notification.completed",
                    taskTitle = "Отчёт за неделю",
                ),
            ),
        )
        assertEquals(
            "вопрос",
            show(NotificationKind.NEEDS_INPUT),
            decideInBackground(
                input(title = "Se necesita tu respuesta", body = "¿Qué opción eliges?", id = "notification.inputRequired"),
            ),
        )
        // Без id заголовок новой локали узнаётся резервной таблицей ресурсов, название — её префиксом.
        assertEquals(
            "завершённая задача без id",
            show(NotificationKind.TASK_DONE, "Отчёт за неделю"),
            decideInBackground(input(title = "Görev tamamlandı", body = "Görev: Отчёт за неделю")),
        )
        // Незнакомый заголовок без id по-прежнему даёт ATTENTION — без названия, даже с известным префиксом.
        assertEquals(
            show(NotificationKind.ATTENTION),
            decideInBackground(input(title = "Соединение восстановлено", body = "Görev: Отчёт за неделю")),
        )
    }

    @Test
    fun shimFieldsDoNotChangeDedupKey() {
        val plain = input(title = "Görev tamamlandı", body = "Görev: Отчёт")
        val withShim = plain.copy(id = "notification.completed", taskTitle = "Отчёт")
        assertEquals(
            "ключ дедупликации изменился",
            "7:event-116:Görev tamamlandı12:Görev: Отчёт0:",
            NotificationRules.dedupKey(withShim),
        )
        // Повтор события без полей шима попадает в тот же ключ и отбрасывается внутри окна.
        val gate = DedupGate { 0L }
        assertEquals(
            show(NotificationKind.TASK_DONE, "Отчёт"),
            NotificationRules.decide(withShim, AppSettings(), appActive = false, dedup = gate, nowMs = 0L),
        )
        assertEquals(
            NotificationDecision.Drop(DropReason.DEDUP),
            NotificationRules.decide(plain, AppSettings(), appActive = false, dedup = gate, nowMs = 0L),
        )
    }

    @Test
    fun backgroundWorkDistinguishesDedupKey() {
        val plain = input(title = "Задача завершена", body = "Задача: Отчёт")
        val busy = plain.copy(backgroundWork = true)
        assertNotEquals(
            "признак фоновой работы не меняет ключ дедупликации",
            NotificationRules.dedupKey(plain),
            NotificationRules.dedupKey(busy),
        )
        // «Новое сообщение в чате» и «Задача завершена» одного чата — разные события: второй не повтор первого.
        val gate = DedupGate { 0L }
        assertEquals(
            show(NotificationKind.TASK_DONE, "Отчёт"),
            NotificationRules.decide(busy, AppSettings(), appActive = false, dedup = gate, nowMs = 0L),
        )
        assertNotEquals(
            NotificationDecision.Drop(DropReason.DEDUP),
            NotificationRules.decide(plain, AppSettings(), appActive = false, dedup = gate, nowMs = 0L),
        )
    }
    }
