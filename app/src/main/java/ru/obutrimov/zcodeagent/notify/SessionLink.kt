package ru.obutrimov.zcodeagent.notify

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Соединение страницы — один держатель на процесс: шим сообщает его по точному состоянию транспорта страницы, а
 * без точного состояния — по оболочке (нарисован список или чат, плашки переподключения нет). Значение переживает
 * уничтожение Activity.
 */
object SessionLink {

    private val _state = MutableStateFlow<Boolean?>(null)

    /** null — страница ещё не ответила: состояние соединения неизвестно. */
    val state: StateFlow<Boolean?> = _state.asStateFlow()

    fun onLink(on: Boolean) {
        _state.value = on
    }

    /** Конец сессии: состояние прошлой сессии не должно попасть в уведомление новой. */
    fun reset() {
        _state.value = null
    }
}
