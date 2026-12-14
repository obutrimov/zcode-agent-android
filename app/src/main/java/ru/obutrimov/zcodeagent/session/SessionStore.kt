package ru.obutrimov.zcodeagent.session

import kotlinx.coroutines.flow.Flow

/** Хранение последней ссылки подключения и флага активной сессии. */
interface SessionStore {
    val lastLink: Flow<String?>
    val sessionActive: Flow<Boolean>

    suspend fun saveLastLink(link: String)
    suspend fun setSessionActive(active: Boolean)
}

/** Ключи DataStore сессии. */
object SessionKeys {
    const val LAST_LINK = "lastLink"
    const val SESSION_ACTIVE = "sessionActive"
}
