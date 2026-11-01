package ru.nasmenu.core.net

import ru.nasmenu.core.model.SessionToken

/** Хранилище токена сессии. В приложении — зашифрованное хранилище Android Keystore, в тестах и демо — память. */
interface TokenStore {
    suspend fun load(): SessionToken?
    suspend fun save(token: SessionToken)
    suspend fun clear()
}

class MemoryTokenStore(@Volatile private var token: SessionToken? = null) : TokenStore {
    override suspend fun load(): SessionToken? = token
    override suspend fun save(token: SessionToken) { this.token = token }
    override suspend fun clear() { token = null }
}
