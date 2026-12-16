package ru.obutrimov.zcodeagent.web

/**
 * «Назад» на принятой странице: сначала историю WebView проходит Activity, затем открытый чат уводит в список
 * шим, и лишь затем приложение сворачивается.
 */

/**
 * Скрипт для WebView.evaluateJavascript: true — шим увёл открытый чат в список чатов, иначе выхода из чата не было.
 * Без шима на странице скрипт отвечает false, а не падает.
 */
fun backHomeScript(): String =
    "window.ZcodeShim && typeof window.ZcodeShim.backHome === 'function' ? window.ZcodeShim.backHome() : false"

/** Сворачивать ли приложение по ответу на [backHomeScript]: удерживает его только дословное true. */
fun shouldLeaveApp(answer: String?): Boolean = answer != "true"

/** Экран, на котором нажали «Назад»: вид состояния Activity без деталей компоновки. */
enum class BackScreen {
    /** Принятая страница. */
    PAGE,

    /** Ввод ссылки. */
    LINK_INPUT,

    /** Загрузка или ошибка: под ними может быть сохранённая ссылка. */
    LOADING,
}

/** Что делает приложение по системному «Назад». */
sealed interface BackAction {
    /** Нажатие погашено: заставка запуска не пускает навигацию сквозь себя. */
    data object SWALLOW : BackAction

    /** Решает Activity: история WebView, затем запрос шиму, затем сворачивание. */
    data object PAGE : BackAction

    /** Сворачивание приложения. */
    data object LEAVE : BackAction

    /** Экран ввода ссылки поверх загрузки или ошибки: [link] — черновик и сохранённая ссылка. */
    data class LINK_INPUT(val link: String) : BackAction

    /** Открыт сканер QR-кода: «Назад» закрывает его, экран под ним не меняется. */
    data object CLOSE_SCANNER : BackAction
}

/** Экран Activity для решения по «Назад». */
fun ScreenState.backScreen(): BackScreen = when (this) {
    ScreenState.Content -> BackScreen.PAGE
    is ScreenState.LinkInput -> BackScreen.LINK_INPUT
    ScreenState.Loading, is ScreenState.Error -> BackScreen.LOADING
}

/**
 * Решение по системному «Назад». Заставка важнее экрана: на холодном старте нажатие иначе сворачивало приложение
 * или меняло невидимый экран под заставкой, и принятая страница оставалась за экраном ввода ссылки.
 * Заставка автоодобрения гасит нажатие, пока шим ведёт чат под ней.
 * Наложение сканера QR-кода — видоискатель, панель отказа в разрешении или недоступности камеры — «Назад»
 * только закрывает ([ScannerState.shown]) — на любом экране, кроме заставки.
 */
fun backAction(
    splashShown: Boolean,
    screen: BackScreen,
    link: String?,
    scanner: ScannerState = ScannerState.CLOSED,
    approvingShown: Boolean = false,
): BackAction = when {
    splashShown -> BackAction.SWALLOW
    approvingShown -> BackAction.SWALLOW
    scanner.shown -> BackAction.CLOSE_SCANNER
    screen == BackScreen.PAGE -> BackAction.PAGE
    screen == BackScreen.LINK_INPUT -> BackAction.LEAVE
    link != null -> BackAction.LINK_INPUT(link)
    else -> BackAction.LEAVE
}
