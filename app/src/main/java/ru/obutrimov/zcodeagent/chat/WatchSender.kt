package ru.obutrimov.zcodeagent.chat

import ru.obutrimov.zcodeagent.bridge.BridgeProtocol

/**
 * Отправка списка слежения шиму — одна на процесс: страницу готовит и фон без Activity, и экран, и один и тот же
 * список не должен уходить дважды. При готовности страницы список уходит всегда — у нового шима его нет. Иначе —
 * только отличившийся от отправленного: при приёме страницы экраном (захват фоновой страницы не приносит готовности
 * заново — изменение, случившееся раньше, не теряется) и при каждом изменении списка.
 */
object WatchSender {

    private var sent: String? = null

    /** Скрипт для шима при готовности страницы — всегда. */
    fun onPageReady(refs: List<ChatRef>): String = send(refs)

    /**
     * Скрипт для шима, когда список изменился или страница принята экраном; null — страница экраном не принята или
     * этот список уже отправлен.
     */
    fun onList(refs: List<ChatRef>, pageAccepted: Boolean): String? {
        if (!pageAccepted) return null
        if (scriptOf(refs) == sent) return null
        return send(refs)
    }

    /** Состояние одного процесса мешает следующему тесту. */
    internal fun reset() {
        sent = null
    }

    private fun scriptOf(refs: List<ChatRef>) = BridgeProtocol.watchChatsScript(refs)

    private fun send(refs: List<ChatRef>): String {
        val script = scriptOf(refs)
        sent = script
        return script
    }
}
