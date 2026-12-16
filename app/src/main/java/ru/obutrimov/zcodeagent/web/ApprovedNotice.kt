package ru.obutrimov.zcodeagent.web

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.obutrimov.zcodeagent.R

/**
 * Неблокирующая строка «Одобрено: действие — чат»: [text] держится три секунды после последнего показа, замена
 * начинает отсчёт заново, [reset] снимает строку сразу. Время и корутина приходят снаружи — держатель читается
 * JVM-тестами без Android.
 */
class ApprovedNotice(
    private val scope: CoroutineScope? = null,
    private val durationMs: Long = DEFAULT_DURATION_MS,
) {

    private val _text = MutableStateFlow<String?>(null)
    private var hideJob: Job? = null

    val text: StateFlow<String?> = _text.asStateFlow()

    fun show(value: String) {
        hideJob?.cancel()
        _text.value = value
        // Область процесса берёт главный диспетчер на момент показа: держатель не зависит от порядка запуска
        // тестов и от того, кто первым его инициализировал.
        val target = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        hideJob = target.launch {
            delay(durationMs)
            _text.value = null
        }
    }

    /** Конец сессии: строка прежнего подключения не показывается в новом. */
    fun reset() {
        hideJob?.cancel()
        hideJob = null
        _text.value = null
    }

    companion object {
        const val DEFAULT_DURATION_MS = 3_000L
    }
}

/** Строка одобрения одна на процесс: её переживает Activity, конец сессии снимает. */
object ApprovedNoticeState {

    private val notice = ApprovedNotice()

    val text: StateFlow<String?> get() = notice.text

    fun show(value: String) = notice.show(value)

    fun reset() = notice.reset()
}

/** Чат строки одобрения: название, иначе проект, иначе подпись «Задач». */
internal fun approvedNoticeChat(title: String, project: String, tasksLabel: String): String =
    title.ifBlank { project }.ifBlank { tasksLabel }

/** Текст строки одобрения без Android: формат и подписи приходят снаружи — JVM-тест проверяет запасное имя. */
internal fun approvedNoticeText(
    format: String,
    actionLabel: String,
    title: String,
    project: String,
    tasksLabel: String,
): String = format.format(actionLabel, approvedNoticeChat(title, project, tasksLabel))

/** Текст строки «Одобрено: действие — чат»; неизвестное действие строки не даёт. */
fun approvedNoticeText(context: Context, action: String, title: String, project: String): String {
    val actionRes = when (action) {
        "full_access" -> R.string.approved_notice_full_access
        "workflow" -> R.string.approved_notice_workflow
        "subagent" -> R.string.approved_notice_subagent
        else -> return ""
    }
    return approvedNoticeText(
        format = context.getString(R.string.approved_notice_format),
        actionLabel = context.getString(actionRes),
        title = title,
        project = project,
        tasksLabel = context.getString(R.string.chat_project_tasks),
    )
}