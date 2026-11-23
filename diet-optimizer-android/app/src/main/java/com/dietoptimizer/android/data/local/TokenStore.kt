package com.dietoptimizer.android.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

private val Context.dataStore by preferencesDataStore(name = "diet_optimizer_prefs")

class TokenStore(private val context: Context) {

    private object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("jwt_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val USER_EMAIL = stringPreferencesKey("user_email")
    }

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedRefreshToken: String? = null

    @Volatile
    private var cachedEmail: String? = null

    val tokenFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        val token = prefs[Keys.ACCESS_TOKEN]
        cachedToken = token
        cachedRefreshToken = prefs[Keys.REFRESH_TOKEN]
        cachedEmail = prefs[Keys.USER_EMAIL]
        token
    }

    val emailFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        val email = prefs[Keys.USER_EMAIL]
        cachedEmail = email
        email
    }

    suspend fun loadInitialToken(): String? {
        val prefs = context.dataStore.data.first()
        val token = prefs[Keys.ACCESS_TOKEN]
        cachedToken = token
        cachedRefreshToken = prefs[Keys.REFRESH_TOKEN]
        cachedEmail = prefs[Keys.USER_EMAIL]
        return token
    }

    fun getTokenBlocking(): String? = cachedToken

    fun getRefreshTokenBlocking(): String? = cachedRefreshToken

    fun getEmailBlocking(): String? = cachedEmail

    suspend fun saveSession(accessToken: String, refreshToken: String?, email: String) {
        cachedToken = accessToken
        cachedRefreshToken = refreshToken
        cachedEmail = email
        context.dataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = accessToken
            if (!refreshToken.isNullOrBlank()) {
                prefs[Keys.REFRESH_TOKEN] = refreshToken
            } else {
                prefs.remove(Keys.REFRESH_TOKEN)
            }
            prefs[Keys.USER_EMAIL] = email
        }
    }

    fun saveSessionBlocking(accessToken: String, refreshToken: String?, email: String) {
        runBlocking {
            saveSession(accessToken, refreshToken, email)
        }
    }

    suspend fun clearSession() {
        cachedToken = null
        cachedRefreshToken = null
        cachedEmail = null
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.REFRESH_TOKEN)
            prefs.remove(Keys.USER_EMAIL)
        }
    }

    fun clearSessionBlocking() {
        runBlocking {
            clearSession()
        }
    }
}
