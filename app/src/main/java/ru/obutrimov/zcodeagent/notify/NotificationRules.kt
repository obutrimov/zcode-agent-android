package ru.obutrimov.zcodeagent.notify

import android.app.NotificationManager
import android.os.SystemClock
import ru.obutrimov.zcodeagent.settings.AppSettings

/** Событие, пришедшее из шима страницы. */
data class IncomingNotification(
    val title: String,
    val body: String,
    val tag: String,
    val originOpen: Boolean?,
    /** Ключ переводов заголовка от шима; null — таблицы страницы нет. */
    val id: String? = null,
    /** Название задачи от шима; null — шим его не распознал, текст разбирается по префиксам. */
    val taskTitle: String? = null,
    /** Идентификатор сессии чата — связь уведомления с чатом; null — шим сессию не знает. */
    val sessionId: String? = null,
    /** У завершённой задачи есть фоновая работа — «Новое сообщение в чате» вместо «Задача завершена». */
    val backgroundWork: Boolean = false,
)

/** Причина, по которой событие не показывается. */
enum class DropReason { DEDUP, ACTIVE, OPEN_CHAT }

/** Решение о показе события. */
sealed interface NotificationDecision {
    data class Show(val kind: NotificationKind, val taskTitle: String?) : NotificationDecision
    data class Drop(val reason: DropReason) : NotificationDecision
}

/**
 * Окно дедупликации: ключ, пропущенный меньше windowSeconds секунд назад, не пропускается;
 * окно ноль и меньше не отбрасывает ничего. Вызывается только на главном потоке.
 */
class DedupGate(private val nowMs: () -> Long) {

    // Порядок доступа, а не вставки: повторно пропущенный ключ не остаётся самым старым и не вытесняется первым.
    private val lastAllowed = LinkedHashMap<String, Long>(16, 0.75f, true)

    fun allow(key: String, windowSeconds: Int): Boolean {
        val now = nowMs()
        val last = lastAllowed[key]
        if (windowSeconds > 0 && last != null && now - last < windowSeconds * 1000L) return false
        // Таблица не растёт с потоком событий: место новому ключу освобождает самый старый.
        if (last == null && lastAllowed.size >= MAX_KEYS) lastAllowed.remove(lastAllowed.keys.first())
        lastAllowed[key] = now
        return true
    }

    private companion object {
        const val MAX_KEYS = 200
    }
}

/** Общая для процесса память окна дедупликации: переживает recreate() Activity. */
object DedupMemory {
    val gate: DedupGate = DedupGate { SystemClock.elapsedRealtime() }
}

/** Правила показа уведомлений. */
object NotificationRules {

    /** Ключ дедупликации: тег, заголовок, текст и признак фоновой работы с длинами — «Новое сообщение в
     * чате» не повтор «Задачи завершена», границы полей не спутать с содержимым. */
    fun dedupKey(input: IncomingNotification): String =
        listOf(input.tag, input.title, input.body, if (input.backgroundWork) "1" else "")
            .joinToString("") { "${it.length}:$it" }

    /**
     * Решение по порядку: дедупликация, подавление в активном приложении, открытый чат.
     * Параметр [nowMs] не участвует в решении: окно считает сам [DedupGate] по своим часам.
     */
    fun decide(
        input: IncomingNotification,
        settings: AppSettings,
        appActive: Boolean,
        dedup: DedupGate,
        nowMs: Long,
    ): NotificationDecision = decide(classifyNotification(input.id, input.title), input, settings, appActive, dedup, nowMs)

    /** Та же цепочка для уже известного типа события: вызывающий код не считает тип повторно. */
    fun decide(
        kind: NotificationKind,
        input: IncomingNotification,
        settings: AppSettings,
        appActive: Boolean,
        dedup: DedupGate,
        nowMs: Long,
    ): NotificationDecision {
        if (!dedup.allow(dedupKey(input), settings.dedupWindowSeconds)) {
            return NotificationDecision.Drop(DropReason.DEDUP)
        }
        if (appActive && settings.suppressWhenActive) {
            return NotificationDecision.Drop(DropReason.ACTIVE)
        }
        if (appActive && input.originOpen == true && skipsOpenChat(kind, settings)) {
            return NotificationDecision.Drop(DropReason.OPEN_CHAT)
        }
        return NotificationDecision.Show(kind, taskTitleOf(kind, input.body, input.taskTitle))
    }

    /** Флаг «не показывать при открытом чате» есть только у трёх типов событий. */
    private fun skipsOpenChat(kind: NotificationKind, settings: AppSettings): Boolean = when (kind) {
        NotificationKind.TASK_DONE -> settings.skipOpenChatDone
        NotificationKind.TASK_FAILED -> settings.skipOpenChatFailed
        NotificationKind.NEEDS_INPUT -> settings.skipOpenChatInput
        NotificationKind.ATTENTION -> false
    }
}

/** Уведомления не покажутся: отключены системой или канал события выключен пользователем. */
fun notificationsBlocked(enabled: Boolean, channelImportance: Int?): Boolean =
    !enabled || channelImportance == NotificationManager.IMPORTANCE_NONE
