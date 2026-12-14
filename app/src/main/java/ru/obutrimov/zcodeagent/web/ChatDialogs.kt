package ru.obutrimov.zcodeagent.web

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Диалоги чатов в шапке: активные чаты и избранное; одновременно открыт один. */
enum class ChatDialog { ACTIVE, FAVORITES }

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

    /** Экран [state] сменился: вне принятой страницы диалог закрыт. */
    fun onPage(state: ScreenState) {
        if (state !is ScreenState.Content) hide()
    }
}
