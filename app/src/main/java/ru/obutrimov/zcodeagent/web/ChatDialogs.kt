package ru.obutrimov.zcodeagent.web

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.obutrimov.zcodeagent.chat.ChatState

/** Диалоги чатов в шапке: активные чаты, избранное и выбор чата по отсылке; одновременно открыт один. */
enum class ChatDialog { ACTIVE, FAVORITES, REFS }

/**
 * Какой диалог чатов открыт. Открыт он только на принятой странице: с уходом страницы — отключение (из меню или
 * кнопкой уведомления сессии), ошибка, загрузка — диалог закрывается и в новой сессии не возвращается.
 */
class ChatDialogs {
    private val _shown = MutableStateFlow<ChatDialog?>(null)

    val shown: StateFlow<ChatDialog?> = _shown.asStateFlow()

    fun show(dialog: ChatDialog) {
        _shown.value = dialog
    }

    fun hide() {
        _shown.value = null
    }

    /**
     * Экран [state] сменился: вне принятой страницы диалог закрыт. Кандидаты отсылки относятся к ушедшей
     * странице: без очистки тот же список после возврата не открыл бы диалог — равный список StateFlow не
     * эмитит, и LaunchedEffect(references) не перезапускается.
     */
    fun onPage(state: ScreenState) {
        if (state !is ScreenState.Content) {
            hide()
            ChatState.clearRefs()
        }
    }

    /**
     * Запрос на открытие чата из уведомления [request]: непустой запрос закрывает диалог. Посторонний интент
     * (null) диалог не трогает — перезапуск из лаунчера не должен закрывать список чатов. Кандидаты отсылки
     * очищаются вместе с диалогом: повторное нажатие той же плашки присылает тот же список.
     */
    fun onOpenRequest(request: OpenTaskRequest?) {
        if (request != null) {
            hide()
            ChatState.clearRefs()
        }
    }
}
