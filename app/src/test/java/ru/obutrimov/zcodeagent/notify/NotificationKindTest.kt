package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationKindTest {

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
    )

    private val bodyPrefixes = listOf("任务：", "Task: ", "タスク: ", "Задача: ", "작업: ")

    @Test
    fun everyVendorTitleClassifies() {
        assertEquals("таблица брифа содержит 35 строк", 35, vendorTitles.size)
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
}
