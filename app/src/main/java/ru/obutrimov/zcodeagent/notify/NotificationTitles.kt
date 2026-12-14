package ru.obutrimov.zcodeagent.notify

/**
 * Запасные таблицы уведомлений: заголовки и префиксы пяти локалей веб-клиента ZCode 4.0.0 — они работают,
 * пока шим не загрузил таблицу переводов страницы, — и соответствие id сообщения типу события.
 */
object NotificationTitles {

    /** Заголовок уведомления страницы и тип события. */
    val TITLE_KINDS: Map<String, NotificationKind> = mapOf(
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

    /** Тип события по id сообщения — ключу переводов, который шим узнал по заголовку. */
    val ID_KINDS: Map<String, NotificationKind> = mapOf(
        "notification.completed" to NotificationKind.TASK_DONE,
        "offPeak.notify.completed.title" to NotificationKind.TASK_DONE,
        "notification.error" to NotificationKind.TASK_FAILED,
        "offPeak.notify.failed.title" to NotificationKind.TASK_FAILED,
        "notification.inputRequired" to NotificationKind.NEEDS_INPUT,
        "notification.permissionRequired" to NotificationKind.NEEDS_INPUT,
        "notification.planApprovalRequired" to NotificationKind.NEEDS_INPUT,
        "plugin.discovery.confirmTitle" to NotificationKind.ATTENTION,
    )

    /** Префиксы текста «Задача: {title}». */
    val BODY_PREFIXES: List<String> = listOf("任务：", "Task: ", "タスク: ", "Задача: ", "작업: ")
}
