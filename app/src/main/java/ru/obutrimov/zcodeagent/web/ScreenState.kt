package ru.obutrimov.zcodeagent.web

import ru.obutrimov.zcodeagent.link.LinkError

/** Состояние экрана. Живёт в Activity, не сохраняется между пересозданиями. */
sealed interface ScreenState {

    data class LinkInput(
        val draft: String,
        val error: LinkError?,
        val savedLink: String?,
    ) : ScreenState

    data object Loading : ScreenState

    data object Content : ScreenState

    data class Error(
        val kind: LoadErrorKind,
        val httpStatus: Int?,
    ) : ScreenState
}
