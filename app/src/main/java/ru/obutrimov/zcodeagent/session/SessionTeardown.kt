package ru.obutrimov.zcodeagent.session

import android.content.Context
import ru.obutrimov.zcodeagent.chat.ChatOrder
import ru.obutrimov.zcodeagent.chat.ChatState
import ru.obutrimov.zcodeagent.icons.PageIcons
import ru.obutrimov.zcodeagent.notify.PageIconBitmap
import ru.obutrimov.zcodeagent.notify.SessionLink
import ru.obutrimov.zcodeagent.notify.SessionStats
import ru.obutrimov.zcodeagent.web.ApprovedNoticeState
import ru.obutrimov.zcodeagent.web.ApprovingGateState
import ru.obutrimov.zcodeagent.web.ArtifactOpener
import ru.obutrimov.zcodeagent.web.ArtifactStore
import ru.obutrimov.zcodeagent.web.ArtifactViewerState
import ru.obutrimov.zcodeagent.web.FileChooser
import ru.obutrimov.zcodeagent.web.PageFailure
import ru.obutrimov.zcodeagent.web.PageStyleState

/**
 * Конец сессии для держателей страницы — одним путём: меню «Отключиться», ответ службы (кнопка уведомления
 * сессии, остановка переднего режима) и новая ссылка возвращают чаты, числа уведомления, состояние соединения,
 * стиль страницы, причину экрана неудачи, значки, строку и заставку автоодобрения, наложение артефакта и
 * колбэк выбора файлов к состоянию без сессии. Избранное остаётся. `WebViewHolder.discard` сбрасывает тем же
 * путём — списки держателей не расходятся. С контекстом очищаются каталог артефактов и кэш значков уведомления.
 */
object SessionTeardown {

    /**
     * [context] — для очистки каталога артефактов и кэша значков; без него сбрасываются только держатели
     * состояния (юнит-тесты).
     */
    fun holders(context: Context? = null) {
        ChatState.reset()
        ChatOrder.reset()
        SessionStats.reset()
        SessionLink.reset()
        PageFailure.reset()
        FileChooser.drop()
        PageIcons.reset()
        PageStyleState.reset()
        ApprovedNoticeState.reset()
        ApprovingGateState.reset()
        ArtifactViewerState.close()
        if (context != null) {
            // Кэш значков — Android Bitmap: без контекста (юнит-тесты) он не наполняется.
            PageIconBitmap.clear()
            // Сразу для проверки и очереди открытия: поколение отменяет ещё не начавшийся показ.
            ArtifactStore.clear(context)
            ArtifactOpener.clear(context)
        }
    }
}
