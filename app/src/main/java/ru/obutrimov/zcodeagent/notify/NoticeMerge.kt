package ru.obutrimov.zcodeagent.notify

/** Диапазон номеров уведомлений о событиях: не пересекается с уведомлением сессии (1001) и о потере (1002). */
internal const val FIRST_NOTICE_ID = 2000
internal const val LAST_NOTICE_ID = 2999

/** Показанное уведомление события: тег разобран в ключ связи, тип и число событий читаны из extras. */
data class ShownNotice(val key: NoticeKey?, val id: Int, val type: String, val count: Int)

/** Где показать событие: номер уведомления и число событий в нём после показа. */
data class NoticeSlot(val key: NoticeKey?, val id: Int, val count: Int)

/**
 * Слот события [type] чата с ключом [key]. При включённом объединении событие того же чата и того же типа заменяет
 * показанное уведомление — тот же номер, число событий на единицу больше; иначе — новый номер с числом 1.
 * Шторка читается ([shown]) только когда объединение возможно; без связи с чатом уведомление всегда новое.
 */
fun noticeSlot(
    merge: Boolean,
    key: NoticeKey?,
    type: String,
    shown: () -> List<ShownNotice>,
    newId: () -> Int,
): NoticeSlot {
    val posted = if (merge && key != null) shown().firstOrNull { it.key == key && it.type == type } else null
    return if (posted != null) NoticeSlot(key, posted.id, posted.count + 1) else NoticeSlot(key, newId(), 1)
}

/**
 * Начальный номер уведомлений нового процесса — выше наибольшего из показанных: непрочитанные уведомления
 * погибшего процесса остаются в шторке, и первое событие нового процесса не должно заменять уведомление с тем же
 * номером. Исчерпан диапазон — с начала.
 */
fun firstNoticeId(shownIds: List<Int>): Int {
    val highest = shownIds.filter { it in FIRST_NOTICE_ID..LAST_NOTICE_ID }.maxOrNull() ?: (FIRST_NOTICE_ID - 1)
    return if (highest >= LAST_NOTICE_ID) FIRST_NOTICE_ID else highest + 1
}
