package ru.obutrimov.zcodeagent.service

/** Тип foreground service, доступный на данном уровне API. */
enum class FgsType {
    NONE,
    DATA_SYNC,
    REMOTE_MESSAGING,
}

/** ≤ 28 — без типа; 29..33 — dataSync; ≥ 34 — remoteMessaging. */
fun selectFgsType(sdkInt: Int): FgsType = when {
    sdkInt <= 28 -> FgsType.NONE
    sdkInt <= 33 -> FgsType.DATA_SYNC
    else -> FgsType.REMOTE_MESSAGING
}
