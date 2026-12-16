package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NotificationKindTest {

    @Before
    fun installVendorTables() {
        VendorNotificationResources.install()
    }

    private val vendorTitles = mapOf(
        // завершённые задачи, в том числе off-peak
        "任务已完成" to NotificationKind.TASK_DONE,
        "Task completed" to NotificationKind.TASK_DONE,
        "タスクが完了しました" to NotificationKind.TASK_DONE,
        "Задача завершена" to NotificationKind.TASK_DONE,
        "작업 완료" to NotificationKind.TASK_DONE,
        "闲时任务已完成" to NotificationKind.TASK_DONE,
        "Idle-time task finished" to NotificationKind.TASK_DONE,
        "アイドル時間タスクが終了しました" to NotificationKind.TASK_DONE,
        "Задача на время простоя завершена" to NotificationKind.TASK_DONE,
        "유휴 시간 작업 완료" to NotificationKind.TASK_DONE,
        // упавшие задачи, в том числе off-peak
        "任务出错" to NotificationKind.TASK_FAILED,
        "Task error occurred" to NotificationKind.TASK_FAILED,
        "タスクでエラーが発生しました" to NotificationKind.TASK_FAILED,
        "Ошибка в задаче" to NotificationKind.TASK_FAILED,
        "작업 오류가 발생했습니다" to NotificationKind.TASK_FAILED,
        "闲时任务失败" to NotificationKind.TASK_FAILED,
        "Idle-time task failed" to NotificationKind.TASK_FAILED,
        "アイドル時間タスクが失敗しました" to NotificationKind.TASK_FAILED,
        "Ошибка задачи на время простоя" to NotificationKind.TASK_FAILED,
        "유휴 시간 작업 실패" to NotificationKind.TASK_FAILED,
        // вопросы, запросы разрешения, ожидание одобрения плана
        "需要你的回复" to NotificationKind.NEEDS_INPUT,
        "Your response is needed" to NotificationKind.NEEDS_INPUT,
        "回答が必要です" to NotificationKind.NEEDS_INPUT,
        "Требуется ваш ответ" to NotificationKind.NEEDS_INPUT,
        "응답이 필요합니다" to NotificationKind.NEEDS_INPUT,
        "需要你的确认" to NotificationKind.NEEDS_INPUT,
        "Your confirmation is needed" to NotificationKind.NEEDS_INPUT,
        "確認が必要です" to NotificationKind.NEEDS_INPUT,
        "Требуется ваше подтверждение" to NotificationKind.NEEDS_INPUT,
        "확인이 필요합니다" to NotificationKind.NEEDS_INPUT,
        "计划等待确认" to NotificationKind.NEEDS_INPUT,
        "Plan awaiting approval" to NotificationKind.NEEDS_INPUT,
        "プランの承認待ち" to NotificationKind.NEEDS_INPUT,
        "План ожидает одобрения" to NotificationKind.NEEDS_INPUT,
        "계획 승인 대기 중" to NotificationKind.NEEDS_INPUT,
        // локали, добавленные в 4.2.0: испанский, португальский, индонезийский, хинди, турецкий
        "Tarea completada" to NotificationKind.TASK_DONE,
        "Tarefa concluída" to NotificationKind.TASK_DONE,
        "Tugas selesai" to NotificationKind.TASK_DONE,
        "टास्क पूरा हुआ" to NotificationKind.TASK_DONE,
        "Görev tamamlandı" to NotificationKind.TASK_DONE,
        "Tarea en tiempo inactivo finalizada" to NotificationKind.TASK_DONE,
        "Tarefa de horário ocioso concluída" to NotificationKind.TASK_DONE,
        "Tugas waktu senggang selesai" to NotificationKind.TASK_DONE,
        "खाली समय का टास्क पूरा हुआ" to NotificationKind.TASK_DONE,
        "Boş zaman görevi tamamlandı" to NotificationKind.TASK_DONE,
        "Se produjo un error en la tarea" to NotificationKind.TASK_FAILED,
        "Ocorreu um erro na tarefa" to NotificationKind.TASK_FAILED,
        "Terjadi kesalahan pada tugas" to NotificationKind.TASK_FAILED,
        "टास्क में गड़बड़ी हुई" to NotificationKind.TASK_FAILED,
        "Görev sırasında hata oluştu" to NotificationKind.TASK_FAILED,
        "Error en la tarea en tiempo inactivo" to NotificationKind.TASK_FAILED,
        "Falha na tarefa de horário ocioso" to NotificationKind.TASK_FAILED,
        "Tugas waktu senggang gagal" to NotificationKind.TASK_FAILED,
        "खाली समय का टास्क विफल हुआ" to NotificationKind.TASK_FAILED,
        "Boş zaman görevi başarısız oldu" to NotificationKind.TASK_FAILED,
        "Se necesita tu respuesta" to NotificationKind.NEEDS_INPUT,
        "Sua resposta é necessária" to NotificationKind.NEEDS_INPUT,
        "Tanggapan Anda diperlukan" to NotificationKind.NEEDS_INPUT,
        "आपका जवाब ज़रूरी है" to NotificationKind.NEEDS_INPUT,
        "Yanıtınız gerekiyor" to NotificationKind.NEEDS_INPUT,
        "Se necesita tu confirmación" to NotificationKind.NEEDS_INPUT,
        "Sua confirmação é necessária" to NotificationKind.NEEDS_INPUT,
        "Konfirmasi Anda diperlukan" to NotificationKind.NEEDS_INPUT,
        "आपकी पुष्टि ज़रूरी है" to NotificationKind.NEEDS_INPUT,
        "Onayınız gerekiyor" to NotificationKind.NEEDS_INPUT,
        "Plan pendiente de aprobación" to NotificationKind.NEEDS_INPUT,
        "Plano aguardando aprovação" to NotificationKind.NEEDS_INPUT,
        "Rencana menunggu persetujuan" to NotificationKind.NEEDS_INPUT,
        "प्लान को मंज़ूरी का इंतज़ार है" to NotificationKind.NEEDS_INPUT,
        "Plan onay bekliyor" to NotificationKind.NEEDS_INPUT,
    )

    private val bodyPrefixes = listOf(
        "任务：",
        "Task: ",
        "タスク: ",
        "Задача: ",
        "작업: ",
        "Tarea: ",
        "Tarefa: ",
        "Tugas: ",
        "टास्क: ",
        "Görev: ",
    )

    @Test
    fun everyVendorTitleClassifies() {
        assertEquals("70 заголовков: пять локалей 4.0.0 и пять локалей 4.2.0", 70, vendorTitles.size)
        for ((title, kind) in vendorTitles) {
            assertEquals("заголовок «$title»", kind, classifyNotification(title))
        }
    }

    @Test
    fun unknownAndBlankTitleGiveAttention() {
        assertEquals(NotificationKind.ATTENTION, classifyNotification("Соединение восстановлено"))
        assertEquals(NotificationKind.ATTENTION, classifyNotification(""))
        assertEquals(NotificationKind.ATTENTION, classifyNotification("   "))
    }

    @Test
    fun taskTitlePrefixStrippedForAllLocales() {
        for (prefix in bodyPrefixes) {
            assertEquals(
                "префикс «$prefix»",
                "Отчёт за неделю",
                taskTitleOf(NotificationKind.TASK_DONE, prefix + "Отчёт за неделю"),
            )
            assertEquals(
                "префикс «$prefix» у упавшей задачи",
                "Сборка упала",
                taskTitleOf(NotificationKind.TASK_FAILED, prefix + "  Сборка упала  "),
            )
        }
    }

    @Test
    fun genericBodyGivesNoTaskTitle() {
        assertNull(taskTitleOf(NotificationKind.TASK_DONE, "Задача завершена"))
        assertNull(taskTitleOf(NotificationKind.TASK_DONE, ""))
        assertNull(taskTitleOf(NotificationKind.TASK_FAILED, "Что-то пошло не так"))
        assertNull(taskTitleOf(NotificationKind.TASK_DONE, "Task completed"))
    }

    @Test
    fun inputKindGivesNoTaskTitle() {
        assertNull(taskTitleOf(NotificationKind.NEEDS_INPUT, "Задача: Выбор варианта"))
        assertNull(taskTitleOf(NotificationKind.ATTENTION, "Task: Что-то ещё"))
    }

    @Test
    fun inputKindTakesTaskTitleFromShim() {
        assertEquals("Выбор варианта", taskTitleOf(NotificationKind.NEEDS_INPUT, "Какой вариант?", "Выбор варианта"))
    }

    @Test
    fun attentionBodyKeepsBothLines() {
        assertEquals("Заголовок\nТекст страницы", attentionBody("Заголовок", "Текст страницы"))
    }

    @Test
    fun attentionBodyFallsBackToTitle() {
        assertEquals("Заголовок", attentionBody("Заголовок", ""))
    }

    @Test
    fun collapsedLineIsTheFirstTextLine() {
        // Уведомление о вопросе: название чата, под ним запрос — свёрнутое показывает название.
        assertEquals("Отчёт", collapsedLine("Отчёт\nЗапустить: npm test"))
        // Однострочный текст («Задача завершена», «Ошибка в задаче») — как есть.
        assertEquals("Задача: Отчёт", collapsedLine("Задача: Отчёт"))
        // Пустая первая строка — весь текст, как раньше.
        assertEquals("\nЗапустить: npm test", collapsedLine("\nЗапустить: npm test"))
        assertEquals("", collapsedLine(""))
    }

    @Test
    fun chatMessageMarksDoneWithBackgroundWork() {
        // «Новое сообщение в чате» — только завершение с признаком: вопрос и ошибка признака не несут.
        assertTrue(isChatMessage(NotificationKind.TASK_DONE, backgroundWork = true))
        assertFalse(isChatMessage(NotificationKind.TASK_DONE, backgroundWork = false))
        assertFalse(isChatMessage(NotificationKind.NEEDS_INPUT, backgroundWork = true))
        assertFalse(isChatMessage(NotificationKind.TASK_FAILED, backgroundWork = true))
    }

    @Test
    fun eventTextNamesDoneAndFailedChats() {
        // Текст завершения и ошибки — название чата; без названия — текст страницы; вопрос не меняется (7.43).
        assertEquals("Отчёт", eventText(NotificationKind.TASK_DONE, "Отчёт", "Задача: Отчёт"))
        assertEquals("Отчёт", eventText(NotificationKind.TASK_FAILED, "Отчёт", "Задача: Отчёт"))
        assertEquals("Задача: Отчёт", eventText(NotificationKind.TASK_DONE, null, "Задача: Отчёт"))
        assertEquals("Вопрос", eventText(NotificationKind.NEEDS_INPUT, "Отчёт", "Вопрос"))
    }

    @Test
    fun mergeTypeDistinguishesChatMessages() {
        // Тип объединения (7.36) различает «Новое сообщение в чате» и «Задача завершена» одного чата.
        assertEquals(
            "notification.completed:bg",
            mergeType(NotificationKind.TASK_DONE, "notification.completed", "Задача завершена", backgroundWork = true),
        )
        assertEquals(
            "notification.completed",
            mergeType(NotificationKind.TASK_DONE, "notification.completed", "Задача завершена", backgroundWork = false),
        )
        assertEquals(
            "notification.completed",
            mergeType(NotificationKind.NEEDS_INPUT, "notification.completed", "Задача завершена", backgroundWork = true),
        )
        assertEquals(
            "Задача завершена:bg",
            mergeType(NotificationKind.TASK_DONE, null, "Задача завершена", backgroundWork = true),
        )
    }
}
