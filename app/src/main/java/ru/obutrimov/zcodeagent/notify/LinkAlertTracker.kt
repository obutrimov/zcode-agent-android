package ru.obutrimov.zcodeagent.notify

/**
 * Признаки уведомления о потере соединения и действия сервиса по сигналам слежения ([LinkWatch]).
 *
 * Слежение знает лишь, что разрыв уже показан, и не знает ни о смахивании, ни о смерти процесса. Поэтому
 * каждое действие над показанным уведомлением сверяется с экраном ([isShown]): смахнутое в этом разрыве
 * не возвращается. Все вызовы — на главном потоке.
 *
 * @param alerted уведомление пережило смерть процесса и считается показанным; его текст на экране не известен.
 * @param publish публикует уведомление; аргумент — текст проверки вместо потери; false — уведомление не показано.
 */
class LinkAlertTracker(
    alerted: Boolean = false,
    private val isShown: () -> Boolean,
    private val publish: (check: Boolean) -> Boolean,
    private val cancel: () -> Unit,
    private val diag: (name: String, fields: Map<String, Any?>) -> Unit,
) {
    // Текущий разрыв уже получил своё уведомление: нового показа до конца разрыва нет.
    private var alerted = alerted

    // Показанное уведомление с текстом проверки; пережившее смерть процесса — с неизвестным текстом (stale);
    // смахнуто в этом разрыве — до конца разрыва не возвращается.
    private var check = false
    private var stale = alerted
    private var gone = false

    /** Сигнал слежения: показать или вернуть текст потери, сменить текст на проверку, снять. */
    fun onSignal(signal: LinkAlert) {
        when (signal) {
            LinkAlert.LOST -> when {
                gone -> Unit
                // Один разрыв — одна публикация: не показанное (разрешение, канал) до конца разрыва не повторяется.
                !alerted -> {
                    alerted = true
                    if (publish(false)) diag("link_alert", mapOf("on" to 1))
                }
                // Смахнутое после показа — или не показанное вовсе: в этом разрыве не возвращается.
                !isShown() -> gone = true
                // На экране текст проверки — короткий возврат возвращает текст потери беззвучно; после смерти
                // процесса текст на экране не известен, тем же путём чинится оставшийся текст проверки.
                check || stale -> {
                    if (publish(false) && check) diag("link_short_return", emptyMap())
                    check = false
                    stale = false
                }
            }
            LinkAlert.CHECK -> when {
                gone || !alerted -> Unit
                // Смахнутое вручную уведомление проверкой не возвращается.
                !isShown() -> gone = true
                publish(true) -> {
                    check = true
                    stale = false
                }
            }
            LinkAlert.NONE -> clear()
        }
    }

    /** Разрыв кончился или слежение снято: показанное уведомление снято, признаки сброшены. */
    fun clear() {
        if (alerted && isShown()) {
            cancel()
            diag("link_alert", mapOf("on" to 0))
        }
        alerted = false
        check = false
        stale = false
        gone = false
    }
}
