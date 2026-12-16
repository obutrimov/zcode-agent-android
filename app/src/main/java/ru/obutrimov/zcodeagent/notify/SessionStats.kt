package ru.obutrimov.zcodeagent.notify

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.obutrimov.zcodeagent.R

/** Числа уведомления сессии: [active] — выполняющиеся задачи, [attention] — требующие внимания чаты. */
data class SessionNumbers(val active: Int = 0, val attention: Int = 0)

/**
 * Числа уведомления сессии — один держатель на процесс: их присылает шим по дереву задач страницы,
 * сервис обновляет уведомление при изменении чисел и списка активных чатов. Значение переживает уничтожение
 * Activity.
 */
object SessionStats {

    private val _state = MutableStateFlow(SessionNumbers())

    val state: StateFlow<SessionNumbers> = _state.asStateFlow()

    fun onStats(active: Int, attention: Int) {
        _state.value = SessionNumbers(active, attention)
    }

    /** Конец сессии: числа прошлой сессии не должны попасть в уведомление новой до первого шага опроса. */
    fun reset() {
        _state.value = SessionNumbers()
    }
}

/**
 * Текст уведомления сессии по числам [active] активных и [attention] требующих внимания задач: показаны только
 * числа больше нуля, требующее внимания идёт первым; когда есть оба числа, активные называются коротко.
 * null — чисел нет, остаётся прежняя подсказка. Подписи приходят с формой множественного числа.
 */
fun statsText(
    active: Int,
    attention: Int,
    activeLabel: (Int) -> String,
    attentionLabel: (Int) -> String,
    shortActiveLabel: (Int) -> String = activeLabel,
): String? {
    val parts = buildList {
        if (attention > 0) add(attentionLabel(attention))
        if (active > 0) add((if (attention > 0) shortActiveLabel else activeLabel)(active))
    }
    return parts.joinToString(SEPARATOR).ifEmpty { null }
}

private const val SEPARATOR = " · "

/**
 * Текст уведомления сессии по фазе соединения [phase]: при потере и проверке — предупреждение важнее чисел;
 * при восстановлении и устойчивом соединении — числа задач [stats], без чисел — [hint].
 */
fun sessionText(phase: LinkPhase, stats: String?, downText: String, checkText: String, hint: String): String =
    when (phase) {
        LinkPhase.DOWN -> downText
        LinkPhase.CHECK -> checkText
        LinkPhase.RESTORED, LinkPhase.UP -> stats ?: hint
    }

/**
 * Заголовок уведомления сессии по фазе соединения [phase]: активной сессии, потери, проверки или
 * восстановления.
 */
fun sessionTitle(phase: LinkPhase): Int =
    when (phase) {
        LinkPhase.DOWN -> R.string.notification_session_title_down
        LinkPhase.CHECK -> R.string.notification_session_title_check
        LinkPhase.RESTORED -> R.string.notification_session_title_restored
        LinkPhase.UP -> R.string.notification_session_title
    }

/**
 * Текст развёрнутого уведомления сессии по фазе соединения [phase]: при потере и проверке — тот же текст, что у
 * свёрнутого ([downText], [checkText]); при восстановлении и устойчивом соединении — строку чисел [stats], без
 * чисел — [hint].
 */
fun sessionDetail(
    phase: LinkPhase,
    stats: String?,
    downText: String,
    checkText: String,
    hint: String,
): String =
    when (phase) {
        LinkPhase.DOWN -> downText
        LinkPhase.CHECK -> checkText
        LinkPhase.RESTORED, LinkPhase.UP -> stats ?: hint
    }
