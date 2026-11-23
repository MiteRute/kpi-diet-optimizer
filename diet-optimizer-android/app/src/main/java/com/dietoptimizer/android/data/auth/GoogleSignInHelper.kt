package com.dietoptimizer.android.data.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.dietoptimizer.android.BuildConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

sealed class GoogleSignInResult {
    data class Success(val idToken: String) : GoogleSignInResult()
    data object Cancelled : GoogleSignInResult()
    data class Error(val message: String) : GoogleSignInResult()
}

object GoogleSignInHelper {

    suspend fun signIn(context: Context): GoogleSignInResult {
        val serverClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        if (serverClientId.isBlank()) {
            return GoogleSignInResult.Error(
                "Вхід через Google не налаштовано (додайте GOOGLE_WEB_CLIENT_ID у local.properties)"
            )
        }

        val activityContext = context.findActivity() ?: context
        val credentialManager = CredentialManager.create(activityContext)
        val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(serverClientId)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInWithGoogleOption)
            .build()

        return try {
            val response = credentialManager.getCredential(
                context = activityContext,
                request = request
            )
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                if (googleCredential.idToken.isBlank()) {
                    GoogleSignInResult.Error("Не вдалося отримати Google ID-токен. Спробуйте ще раз")
                } else {
                    GoogleSignInResult.Success(googleCredential.idToken)
                }
            } else {
                GoogleSignInResult.Error("Отримано неочікуваний тип облікових даних Google")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInResult.Error(
                "На пристрої не знайдено доступного Google-акаунта. Додайте акаунт у налаштуваннях Android або увійдіть через email"
            )
        } catch (_: GoogleIdTokenParsingException) {
            GoogleSignInResult.Error("Не вдалося обробити токен Google. Спробуйте ще раз")
        } catch (e: GetCredentialException) {
            val details = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
            GoogleSignInResult.Error(details ?: "Не вдалося виконати вхід через Google. Спробуйте ще раз")
        } catch (_: Exception) {
            GoogleSignInResult.Error("Помилка входу через Google. Спробуйте ще раз")
        }
    }

    suspend fun clearCredentialState(context: Context) {
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: Exception) {
            // Best-effort clear of Google Credential Manager state
        }
    }

    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}
