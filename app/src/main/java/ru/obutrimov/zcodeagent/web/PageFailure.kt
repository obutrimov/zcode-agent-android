package ru.obutrimov.zcodeagent.web

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Экран неудачи подключения — один держатель на процесс: шим читает причину из волокон страницы (корневой
 * компонент экрана). Значение переживает уничтожение Activity.
 */
object PageFailure {

    private val _reason = MutableStateFlow<String?>(null)

    /** null — экрана неудачи нет (новый документ сообщает это первым шагом) или страница ещё не ответила. */
    val reason: StateFlow<String?> = _reason.asStateFlow()

    fun onFailure(reason: String?) {
        _reason.value = reason
    }

    /** Конец сессии: экран неудачи прошлой сессии не должен показаться в новой. */
    fun reset() {
        _reason.value = null
    }
}

// Причины, которые лечит новый QR-код: ссылка больше не существует или сессия закрыта. Остальные — компьютер
// офлайн, конфликт устройств, не та учётная запись — нового QR-кода не требуют.
private val EXPIRED = setOf("session-not-found", "session-expired")

/** Показывать ли подсказку об устаревшей ссылке: только для причин, которые лечит новый QR-код. */
fun linkExpired(reason: String?): Boolean = reason in EXPIRED
