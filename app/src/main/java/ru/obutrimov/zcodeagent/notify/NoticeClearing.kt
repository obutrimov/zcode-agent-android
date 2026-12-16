package ru.obutrimov.zcodeagent.notify

import ru.obutrimov.zcodeagent.chat.ChatRef
import ru.obutrimov.zcodeagent.web.OpenTaskRequest

/**
 * Когда снимаются уведомления о событиях открытого чата (пункт 7.30). Решения без Android-вызовов; присвоение
 * шапки, показ и снятие уведомлений остаются в Activity и [EventNotifier].
 *
 * Два случая: Activity вернулась на экран ([onResume]) и шапка чатов изменилась ([onHeader]). Первое значение
 * шапки — чат, который и так на экране: по нему снятие идёт в [onResume], в том числе после пересоздания Activity.
 * Шапка того же чата (переименование, правка избранного) снятия не даёт. Запрос из уведомления ([noticeRequest])
 * держит снятие, пока страница не покажет чат, которого он просит: чат, стоявший на экране до нажатия, мог
 * показаться лишь на миг — страница восстановила его, пока открывается другой. Запрос без названия чата не
 * называет: его не исполняет ни один показанный чат, снятие ждёт ухода из приложения ([onStop]).
 */
class NoticeClearing(private val appActive: () -> Boolean) {

    /** Запрос из уведомления: ждёт страницы, отдан шиму или ждёт исполнения; null — запроса нет. */
    var noticeRequest: OpenTaskRequest? = null

    private var shown = false
    private var current: ChatRef? = null

    /** Приложение вернулось на экран: чат, чьи уведомления снять, либо null. */
    fun onResume(): ChatRef? = clearTarget(appActive(), noticeRequest != null, current)

    /** Шапка изменилась и показывает чат [next]: чат, чьи уведомления снять, либо null. */
    fun onHeader(next: ChatRef?): ChatRef? {
        val request = noticeRequest
        if (request != null && request.fulfilledBy(next)) noticeRequest = null
        val anotherChat = shown && current?.sameAs(next) != true
        shown = true
        current = next
        return if (anotherChat && noticeRequest == null) clearTarget(appActive(), false, next) else null
    }

    /** Пользователь ушёл из приложения: неисполненный запрос больше не откладывает снятие. */
    fun onStop() {
        noticeRequest = null
    }
}
