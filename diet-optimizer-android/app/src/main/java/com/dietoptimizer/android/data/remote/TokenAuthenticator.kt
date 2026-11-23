package com.dietoptimizer.android.data.remote

import com.dietoptimizer.android.data.local.TokenStore
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

class TokenAuthenticator(
    private val tokenStore: TokenStore,
    private val refreshApi: DietApiService,
    private val onSessionExpired: () -> Unit
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        val path = response.request.url.encodedPath
        if (path.startsWith("/api/auth/")) {
            return null
        }

        if (responseCount(response) >= 2) {
            return null
        }

        val failedToken = response.request.header("Authorization")
            ?.removePrefix("Bearer ")
            ?.trim()

        synchronized(this) {
            val currentToken = tokenStore.getTokenBlocking()
            if (!currentToken.isNullOrBlank() && currentToken != failedToken) {
                return response.request.newBuilder()
                    .header("Authorization", "Bearer $currentToken")
                    .build()
            }

            val refreshToken = tokenStore.getRefreshTokenBlocking()
            if (refreshToken.isNullOrBlank()) {
                tokenStore.clearSessionBlocking()
                onSessionExpired()
                return null
            }

            return try {
                val refreshCall = refreshApi.refreshTokenSync(RefreshTokenRequest(refreshToken)).execute()
                val body = refreshCall.body()
                val newAccessToken = body?.resolvedAccessToken()
                if (refreshCall.isSuccessful && body != null && !newAccessToken.isNullOrBlank()) {
                    tokenStore.saveSessionBlocking(
                        accessToken = newAccessToken,
                        refreshToken = body.refreshToken,
                        email = body.email.ifBlank { tokenStore.getEmailBlocking().orEmpty() },
                        hasPassword = body.hasPassword
                    )
                    response.request.newBuilder()
                        .header("Authorization", "Bearer $newAccessToken")
                        .build()
                } else {
                    tokenStore.clearSessionBlocking()
                    onSessionExpired()
                    null
                }
            } catch (_: Exception) {
                // Network issue during refresh — do not wipe session prematurely
                null
            }
        }
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
