package ru.obutrimov.zcodeagent.session

import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.icons.PageIcons
import ru.obutrimov.zcodeagent.notify.SessionLink
import ru.obutrimov.zcodeagent.notify.SessionStats
import ru.obutrimov.zcodeagent.web.PageFailure
import ru.obutrimov.zcodeagent.web.PageStyleState

/**
 * Конец сессии для держателей страницы — одним путём: меню «Отключиться», ответ службы (кнопка уведомления
 * сессии, остановка переднего режима) и новая ссылка возвращают чаты, числа уведомления, состояние соединения,
 * стиль страницы, причину экрана неудачи и значки к состоянию без сессии. Избранное остаётся. `WebViewHolder.discard`
 * сбрасывает тем же путём — списки держателей не расходятся.
 */
object SessionTeardown {

    fun holders() {
        ChatState.reset()
        SessionStats.reset()
        SessionLink.reset()
        PageFailure.reset()
        PageIcons.reset()
        PageStyleState.reset()
    }
}
