package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

object AuthManager {

    val auth: FirebaseAuth get() = Firebase.auth

    val currentUser: FirebaseUser? get() = auth.currentUser

    private fun getWebClientId(context: Context): String? {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId == 0) return null
        return try {
            context.getString(resId).takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: (FirebaseUser) -> Unit,
        onUnauthenticated: () -> Unit,
        scope: CoroutineScope
    ) {
        val user = auth.currentUser
        if (user != null) {
            onAuthSuccess(user)
            return
        }

        val clientId = getWebClientId(context)
        if (clientId == null) {
            onUnauthenticated()
            return
        }

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        scope.launch {
            try {
                (context.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                val result = credentialManager.getCredential(context, request)
                val credential = result.credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                    val authResult = auth.signInWithCredential(authCredential).await()
                    authResult.user?.let(onAuthSuccess) ?: onUnauthenticated()
                } else {
                    onUnauthenticated()
                }
            } catch (e: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun signInWithGoogle(
        context: Context,
        credentialManager: CredentialManager,
        onSuccess: (FirebaseUser) -> Unit,
        onError: (String) -> Unit,
        onCancelled: () -> Unit,
        scope: CoroutineScope
    ) {
        val clientId = getWebClientId(context)
        if (clientId == null) {
            Log.w("Auth", "default_web_client_id missing: enable Google Sign-In in Firebase Console and re-download google-services.json")
            onError("Cloud sign-in isn't available yet. Your artwork is still saved on this device.")
            return
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
                val activity = context as? Activity
                if (activity == null) {
                    onError("Context is not an Activity")
                    return@launch
                }
                (activity.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                val result = credentialManager.getCredential(activity, request)
                val credential = result.credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                    val authResult = auth.signInWithCredential(authCredential).await()
                    val user = authResult.user
                    if (user != null) {
                        onSuccess(user)
                    } else {
                        onError("Firebase user is null")
                    }
                } else {
                    onError("Unexpected credential type")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w("Auth", "Google Sign-In flow cancelled: ${e.message}", e)
                onCancelled()
            } catch (e: Exception) {
                Log.e("Auth", "Google Sign-In failed", e)
                onError(e.localizedMessage ?: "Sign-in failed")
            }
        }
    }

    fun signOut(
        context: Context,
        credentialManager: CredentialManager,
        onComplete: () -> Unit,
        scope: CoroutineScope
    ) {
        auth.signOut()
        scope.launch {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.e("Auth", "Failed to clear credential state", e)
            } finally {
                onComplete()
            }
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    fun deleteAccount(
        context: Context,
        credentialManager: CredentialManager,
        beforeUserDelete: suspend () -> Result<Unit> = { Result.success(Unit) },
        onSuccess: () -> Unit,
        onRequiresRecentLogin: (String) -> Unit,
        onError: (String) -> Unit,
        scope: CoroutineScope
    ) {
        val user = auth.currentUser ?: run {
            onError("No Google account is currently signed in.")
            return
        }
        scope.launch {
            try {
                val cloudCleanup = beforeUserDelete()
                if (cloudCleanup.isFailure) {
                    onError(cloudCleanup.exceptionOrNull()?.localizedMessage ?: "Could not delete cloud data.")
                    return@launch
                }
                try {
                    user.delete().await()
                } catch (_: FirebaseAuthRecentLoginRequiredException) {
                    val reauthed = tryReauthenticateWithGoogle(context, credentialManager, user)
                    if (reauthed.isSuccess) {
                        user.delete().await()
                    } else {
                        onRequiresRecentLogin(
                            reauthed.exceptionOrNull()?.localizedMessage
                                ?: "For your security, tap Sign Out, sign back in with Google, and tap Delete Cloud Data & Account again."
                        )
                        return@launch
                    }
                } catch (_: FirebaseAuthInvalidUserException) {
                    // User already invalidated/deleted on server; continue local cleanup
                }
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w("Auth", "Failed to clear credential state after deletion", e)
                }
                auth.signOut()
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (_: FirebaseAuthRecentLoginRequiredException) {
                onRequiresRecentLogin("For your security, tap Sign Out, sign back in with Google, and tap Delete Cloud Data & Account again.")
            } catch (e: Exception) {
                Log.e("Auth", "Account deletion failed", e)
                onError(e.localizedMessage ?: "Failed to delete account. Please try again.")
            }
        }
    }

    private suspend fun tryReauthenticateWithGoogle(
        context: Context,
        credentialManager: CredentialManager,
        user: FirebaseUser
    ): Result<Unit> {
        val activity = context.findActivity()
            ?: return Result.failure(IllegalStateException("Please sign out, sign back in with Google, and retry deletion."))
        val clientId = getWebClientId(context)
            ?: return Result.failure(IllegalStateException("Google Sign-In configuration missing. Please sign out and retry."))
        return try {
            val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
            val request = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()
            (activity.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
            val result = credentialManager.getCredential(activity, request)
            val credential = result.credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val authCredential = GoogleAuthProvider.getCredential(idToken, null)
                user.reauthenticate(authCredential).await()
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Unexpected credential type during re-authentication."))
            }
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Re-authentication cancelled. Your cloud data was cleared; sign out and sign back in to finish deleting your account."))
        } catch (e: Exception) {
            Log.w("Auth", "Re-authentication failed", e)
            Result.failure(IllegalStateException("Please sign out, sign back in with ${user.email ?: "your Google account"}, and retry account deletion."))
        }
    }
}
