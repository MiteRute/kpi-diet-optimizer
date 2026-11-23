package com.dietoptimizer.android.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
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
        val HAS_PASSWORD = booleanPreferencesKey("has_password")
    }

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedRefreshToken: String? = null

    @Volatile
    private var cachedEmail: String? = null

    @Volatile
    private var cachedHasPassword: Boolean = true

    val tokenFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        val token = prefs[Keys.ACCESS_TOKEN]
        cachedToken = token
        cachedRefreshToken = prefs[Keys.REFRESH_TOKEN]
        cachedEmail = prefs[Keys.USER_EMAIL]
        cachedHasPassword = prefs[Keys.HAS_PASSWORD] ?: true
        token
    }

    val emailFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        val email = prefs[Keys.USER_EMAIL]
        cachedEmail = email
        email
    }

    val hasPasswordFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        val hasPassword = prefs[Keys.HAS_PASSWORD] ?: true
        cachedHasPassword = hasPassword
        hasPassword
    }

    suspend fun loadInitialToken(): String? {
        val prefs = context.dataStore.data.first()
        val token = prefs[Keys.ACCESS_TOKEN]
        cachedToken = token
        cachedRefreshToken = prefs[Keys.REFRESH_TOKEN]
        cachedEmail = prefs[Keys.USER_EMAIL]
        cachedHasPassword = prefs[Keys.HAS_PASSWORD] ?: true
        return token
    }

    fun getTokenBlocking(): String? = cachedToken

    fun getRefreshTokenBlocking(): String? = cachedRefreshToken

    fun getEmailBlocking(): String? = cachedEmail

    fun getHasPasswordBlocking(): Boolean = cachedHasPassword

    suspend fun updateHasPassword(hasPassword: Boolean) {
        cachedHasPassword = hasPassword
        context.dataStore.edit { prefs ->
            prefs[Keys.HAS_PASSWORD] = hasPassword
        }
    }

    suspend fun saveSession(
        accessToken: String,
        refreshToken: String?,
        email: String,
        hasPassword: Boolean = cachedHasPassword
    ) {
        cachedToken = accessToken
        cachedRefreshToken = refreshToken
        cachedEmail = email
        cachedHasPassword = hasPassword
        context.dataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = accessToken
            if (!refreshToken.isNullOrBlank()) {
                prefs[Keys.REFRESH_TOKEN] = refreshToken
            } else {
                prefs.remove(Keys.REFRESH_TOKEN)
            }
            prefs[Keys.USER_EMAIL] = email
            prefs[Keys.HAS_PASSWORD] = hasPassword
        }
    }

    fun saveSessionBlocking(
        accessToken: String,
        refreshToken: String?,
        email: String,
        hasPassword: Boolean = cachedHasPassword
    ) {
        runBlocking {
            saveSession(accessToken, refreshToken, email, hasPassword)
        }
    }

    suspend fun clearSession() {
        cachedToken = null
        cachedRefreshToken = null
        cachedEmail = null
        cachedHasPassword = true
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.REFRESH_TOKEN)
            prefs.remove(Keys.USER_EMAIL)
            prefs.remove(Keys.HAS_PASSWORD)
        }
    }

    fun clearSessionBlocking() {
        runBlocking {
            clearSession()
        }
    }
}
