package com.example.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

sealed class GoogleSignInOutcome {
    data class Success(val idToken: String, val email: String, val displayName: String) : GoogleSignInOutcome()
    data object Cancelled : GoogleSignInOutcome()
    data class Error(val message: String) : GoogleSignInOutcome()
}

object GoogleCredentialHelper {

    fun resolveWebClientId(context: Context): String {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId == 0) return ""
        val value = context.getString(resId).trim()
        return if (value.isBlank() || value.contains("placeholder", ignoreCase = true)) "" else value
    }

    suspend fun requestGoogleIdToken(
        activityContext: Context,
        isEnglish: Boolean = false
    ): GoogleSignInOutcome {
        val serverClientId = resolveWebClientId(activityContext)
        if (serverClientId.isBlank()) {
            return GoogleSignInOutcome.Error(
                if (isEnglish) "Google Sign-In is not configured in this build."
                else "El acceso con Google no está configurado en esta compilación."
            )
        }
        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(serverClientId)
                .setAutoSelectEnabled(false)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val credentialManager = CredentialManager.create(activityContext)
            val result = credentialManager.getCredential(
                request = request,
                context = activityContext
            )
            val cred = result.credential
            if (cred is CustomCredential &&
                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                GoogleSignInOutcome.Success(
                    idToken = googleCred.idToken,
                    email = googleCred.id,
                    displayName = googleCred.displayName.orEmpty()
                )
            } else {
                GoogleSignInOutcome.Error(
                    if (isEnglish) "Unsupported Google credential response."
                    else "Respuesta de credencial de Google no compatible."
                )
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInOutcome.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInOutcome.Error(
                if (isEnglish) "No Google account found on this device. Add one in Android Settings or sign in with email."
                else "No encontramos una cuenta de Google activa en el teléfono. Agrega una en Ajustes de Android o usa tu correo."
            )
        } catch (e: GetCredentialException) {
            GoogleSignInOutcome.Error(
                e.localizedMessage ?: if (isEnglish) "Google sign-in failed." else "Error al iniciar con Google."
            )
        } catch (e: Exception) {
            GoogleSignInOutcome.Error(
                e.localizedMessage ?: if (isEnglish) "Google sign-in failed." else "Error al iniciar con Google."
            )
        }
    }
}
