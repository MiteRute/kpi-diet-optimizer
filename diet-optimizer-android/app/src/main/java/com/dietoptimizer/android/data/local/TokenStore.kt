package com.dietoptimizer.android.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "diet_optimizer_prefs")

class TokenStore(private val context: Context) {

    private object Keys {
        val JWT_TOKEN = stringPreferencesKey("jwt_token")
        val USER_EMAIL = stringPreferencesKey("user_email")
    }

    @Volatile
    private var cachedToken: String? = null

    val tokenFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        val token = prefs[Keys.JWT_TOKEN]
        cachedToken = token
        token
    }

    val emailFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.USER_EMAIL]
    }

    suspend fun loadInitialToken(): String? {
        val token = context.dataStore.data.first()[Keys.JWT_TOKEN]
        cachedToken = token
        return token
    }

    fun getTokenBlocking(): String? = cachedToken

    suspend fun saveSession(token: String, email: String) {
        cachedToken = token
        context.dataStore.edit { prefs ->
            prefs[Keys.JWT_TOKEN] = token
            prefs[Keys.USER_EMAIL] = email
        }
    }

    suspend fun clearSession() {
        cachedToken = null
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.JWT_TOKEN)
            prefs.remove(Keys.USER_EMAIL)
        }
    }
}
