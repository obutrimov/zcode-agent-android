package ru.obutrimov.zcodeagent.chat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ранг чата в порядке страницы: [rank] — место с нуля, [pinned] — задача закреплена на странице.
 * Идентификатор [id] — идентификатор сессии чата.
 */
data class ChatOrderEntry(val id: String, val rank: Int, val pinned: Boolean = false)

/**
 * Порядок чатов страницы — один держатель на процесс: идентификатор сессии -> ранг и признак закрепления.
 * Сообщение `order` шима приносит ранги только для списка слежения; конец сессии порядок очищает.
 */
object ChatOrder {

    private val _state = MutableStateFlow<Map<String, ChatOrderEntry>>(emptyMap())

    /** Ранги известных чатов; идентификаторов вне списка слежения здесь нет. */
    val state: StateFlow<Map<String, ChatOrderEntry>> = _state.asStateFlow()

    /**
     * Применяет сообщение `order`: [knownIds] — идентификаторы текущего списка слежения. Неизвестные
     * идентификаторы не запоминаются: сообщение могло прийти после смены списка.
     */
    fun onOrder(items: List<ChatOrderEntry>, knownIds: Set<String>) {
        // Сообщение могло прийти после смены списка слежения: чужие идентификаторы не запоминаются.
        _state.value = items.filter { it.id in knownIds }.associateBy { it.id }
    }

    /** Конец сессии: порядок относится к странице прежнего подключения. */
    fun reset() {
        _state.value = emptyMap()
    }
}