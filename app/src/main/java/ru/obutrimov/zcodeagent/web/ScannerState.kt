package ru.obutrimov.zcodeagent.web

/** Состояние сканера QR-кода ссылки: закрыт, открыт, разрешение на камеру не дано, камера недоступна. */
enum class ScannerState {
    CLOSED,
    OPEN,
    DENIED,
    UNAVAILABLE,
}

/** Что делать по нажатию «Сканировать QR-код». */
enum class ScanRequest {
    OPEN,
    ASK_PERMISSION,
}

/** Камера уже разрешена — сканер открывается сразу, иначе систему просит о разрешении Activity. */
fun scanRequest(cameraGranted: Boolean): ScanRequest =
    if (cameraGranted) ScanRequest.OPEN else ScanRequest.ASK_PERMISSION

/** Состояние сканера по ответу системы на запрос разрешения. */
fun scannerAfterPermission(granted: Boolean): ScannerState =
    if (granted) ScannerState.OPEN else ScannerState.DENIED

/**
 * Сканер показан наложением — видоискатель, панель отказа в разрешении или недоступности камеры. «Назад»
 * закрывает любое из них; исход закрытия для diag выбирает [closeResult].
 */
val ScannerState.shown: Boolean
    get() = this != ScannerState.CLOSED

/**
 * Исход закрытия наложения для diag — один на прогон сканера. У недоступности камеры исход уже записан при
 * переходе (`unavailable`), закрытие панели его не повторяет; закрытого сканера закрывать нечего.
 */
fun ScannerState.closeResult(): String? = when (this) {
    ScannerState.OPEN, ScannerState.DENIED -> "cancelled"
    ScannerState.CLOSED, ScannerState.UNAVAILABLE -> null
}
