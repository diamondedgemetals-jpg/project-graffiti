package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.util.Patterns
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.MainActivity
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

object AuthManager {

    private const val TAG = "Auth"
    const val MIN_PASSWORD_LENGTH = 6
    const val MAX_DISPLAY_NAME_LENGTH = 40

    val auth: FirebaseAuth get() = Firebase.auth

    val currentUser: FirebaseUser? get() = runCatching { auth.currentUser }.getOrNull()

    fun resolveAuthProvider(user: FirebaseUser?): String {
        if (user == null) return "unknown"
        val providers = user.providerData.map { it.providerId }
        return when {
            providers.any { it.contains("google", ignoreCase = true) } -> "google"
            providers.any { it.equals("password", ignoreCase = true) } -> "password"
            else -> "unknown"
        }
    }

    fun normalizeDisplayName(raw: String, fallbackEmail: String? = null): String {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ").take(MAX_DISPLAY_NAME_LENGTH)
        if (cleaned.isNotEmpty()) return cleaned
        val emailPrefix = fallbackEmail?.substringBefore('@')?.trim()?.take(MAX_DISPLAY_NAME_LENGTH)
        return emailPrefix?.takeIf { it.isNotEmpty() } ?: "Street Artist"
    }

    fun validateEmail(email: String): String? {
        val trimmed = email.trim()
        if (trimmed.isEmpty()) return "Please enter your email address."
        if (!Patterns.EMAIL_ADDRESS.matcher(trimmed).matches()) {
            return "Please enter a valid email address."
        }
        return null
    }

    fun validatePassword(password: String): String? {
        if (password.length < MIN_PASSWORD_LENGTH) {
            return "Password must be at least $MIN_PASSWORD_LENGTH characters."
        }
        return null
    }

    private fun getWebClientId(context: Context): String? {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId == 0) return null
        return try {
            context.getString(resId).takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> {
            val base = baseContext
            if (base == null || base === this) null else base.findActivity()
        }
        else -> null
    }

    private fun resolveActivity(context: Context): Activity? {
        return context.findActivity() ?: MainActivity.getInstance()
    }

    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: (FirebaseUser) -> Unit,
        onUnauthenticated: () -> Unit,
        scope: CoroutineScope
    ) {
        val user = currentUser
        if (user != null) {
            onAuthSuccess(user)
            return
        }

        val activity = resolveActivity(context)
        val clientId = getWebClientId(context)
        if (activity == null || clientId == null) {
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
                (activity.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                val result = credentialManager.getCredential(activity, request)
                val credential = result.credential
                if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                    val authResult = auth.signInWithCredential(authCredential).await()
                    authResult.user?.let(onAuthSuccess) ?: onUnauthenticated()
                } else {
                    onUnauthenticated()
                }
            } catch (_: Exception) {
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
            Log.w(TAG, "default_web_client_id missing: enable Google Sign-In in Firebase Console and re-download google-services.json")
            onError("Google Sign-In isn't configured for this build yet. Use Email & Password below to sign in or create your profile.")
            return
        }

        val activity = resolveActivity(context)
        if (activity == null) {
            Log.e(TAG, "Unable to resolve Activity from context (${context.javaClass.name}) for Google Sign-In")
            onError("Unable to open Google Sign-In from this screen. Please try again or sign in with Email & Password below.")
            return
        }

        scope.launch {
            try {
                (activity.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
                val googleIdToken = requestGoogleIdTokenWithFallback(activity, credentialManager, clientId)
                val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                val authResult = auth.signInWithCredential(authCredential).await()
                val user = authResult.user
                if (user != null) {
                    onSuccess(user)
                } else {
                    onError("Google Sign-In completed but no Firebase account was returned. Please try again.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GetCredentialCancellationException) {
                Log.w(TAG, "Google Sign-In flow cancelled: ${e.message}", e)
                onCancelled()
            } catch (e: NoCredentialException) {
                Log.w(TAG, "Google Sign-In NoCredentialException: ${e.message}", e)
                onError("No Google account is available on this device (or Google Sign-In isn't authorized for this build). Sign in with Email & Password below instead.")
            } catch (e: GetCredentialUnsupportedException) {
                Log.w(TAG, "Google Sign-In unsupported on device: ${e.message}", e)
                onError("Google Sign-In isn't supported on this device. Use Email & Password below to save your profile, tokens, and subscription.")
            } catch (e: GetCredentialException) {
                Log.e(TAG, "Google Sign-In credential error (${e.type}): ${e.message}", e)
                val raw = e.errorMessage?.toString().orEmpty()
                val friendly = when {
                    raw.contains("10:", ignoreCase = true) ||
                        raw.contains("DEVELOPER_ERROR", ignoreCase = true) ||
                        raw.contains("28444", ignoreCase = true) ->
                        "Google Sign-In needs this release SHA-1 fingerprint added in Firebase Console. You can sign in with Email & Password below right now."
                    raw.contains("network", ignoreCase = true) ->
                        "Network error during Google Sign-In. Check your internet connection and try again."
                    else ->
                        "Google Sign-In failed (${raw.ifBlank { e.localizedMessage ?: "error" }}). You can also sign in with Email & Password below."
                }
                onError(friendly)
            } catch (e: Exception) {
                Log.e(TAG, "Google Sign-In failed", e)
                onError(friendlyAuthErrorMessage(e, fallback = "Google Sign-In failed. You can also use Email & Password below."))
            }
        }
    }

    private suspend fun requestGoogleIdTokenWithFallback(
        activity: Activity,
        credentialManager: CredentialManager,
        clientId: String
    ): String {
        val primaryOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val primaryRequest = GetCredentialRequest.Builder()
            .addCredentialOption(primaryOption)
            .build()

        val primaryResult = try {
            credentialManager.getCredential(activity, primaryRequest)
        } catch (primaryErr: GetCredentialException) {
            if (primaryErr is GetCredentialCancellationException) throw primaryErr
            Log.w(TAG, "GetSignInWithGoogleOption failed (${primaryErr.type}: ${primaryErr.message}); retrying with GetGoogleIdOption")
            val fallbackOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(false)
                .build()
            val fallbackRequest = GetCredentialRequest.Builder()
                .addCredentialOption(fallbackOption)
                .build()
            credentialManager.getCredential(activity, fallbackRequest)
        }

        val credential = primaryResult.credential
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return GoogleIdTokenCredential.createFrom(credential.data).idToken
        }
        throw IllegalStateException("Unexpected Google credential type: ${credential.type}")
    }

    fun signUpWithEmail(
        displayName: String,
        email: String,
        password: String,
        onSuccess: (FirebaseUser) -> Unit,
        onError: (String) -> Unit,
        scope: CoroutineScope
    ) {
        val cleanEmail = email.trim()
        validateEmail(cleanEmail)?.let { onError(it); return }
        validatePassword(password)?.let { onError(it); return }
        val cleanName = normalizeDisplayName(displayName, cleanEmail)

        scope.launch {
            try {
                val result = auth.createUserWithEmailAndPassword(cleanEmail, password).await()
                val user = result.user
                if (user != null) {
                    runCatching {
                        user.updateProfile(
                            userProfileChangeRequest {
                                this.displayName = cleanName
                            }
                        ).await()
                        user.reload().await()
                    }
                    onSuccess(auth.currentUser ?: user)
                } else {
                    onError("Account created but user session wasn't returned. Please sign in.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Email sign-up failed", e)
                onError(friendlyAuthErrorMessage(e, fallback = "Couldn't create account. Please try again."))
            }
        }
    }

    fun signInWithEmail(
        email: String,
        password: String,
        onSuccess: (FirebaseUser) -> Unit,
        onError: (String) -> Unit,
        scope: CoroutineScope
    ) {
        val cleanEmail = email.trim()
        validateEmail(cleanEmail)?.let { onError(it); return }
        if (password.isEmpty()) {
            onError("Please enter your password.")
            return
        }

        scope.launch {
            try {
                val result = auth.signInWithEmailAndPassword(cleanEmail, password).await()
                val user = result.user
                if (user != null) {
                    onSuccess(user)
                } else {
                    onError("Sign-in succeeded but no user profile was returned.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Email sign-in failed", e)
                onError(friendlyAuthErrorMessage(e, fallback = "Email sign-in failed. Check your email and password."))
            }
        }
    }

    fun sendPasswordResetEmail(
        email: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
        scope: CoroutineScope
    ) {
        val cleanEmail = email.trim()
        validateEmail(cleanEmail)?.let { onError(it); return }
        scope.launch {
            try {
                auth.sendPasswordResetEmail(cleanEmail).await()
                onSuccess("Password reset link sent to $cleanEmail. Check your inbox or spam folder.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Password reset failed", e)
                onError(friendlyAuthErrorMessage(e, fallback = "Couldn't send password reset email."))
            }
        }
    }

    fun updateDisplayName(
        displayName: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit,
        scope: CoroutineScope
    ) {
        val user = currentUser ?: run {
            onError("Sign in first to update your artist name.")
            return
        }
        val cleanName = displayName.trim().replace(Regex("\\s+"), " ").take(MAX_DISPLAY_NAME_LENGTH)
        if (cleanName.isEmpty()) {
            onError("Please enter an artist name.")
            return
        }
        scope.launch {
            try {
                user.updateProfile(
                    userProfileChangeRequest {
                        this.displayName = cleanName
                    }
                ).await()
                runCatching { user.reload().await() }
                onSuccess(cleanName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Display name update failed", e)
                onError(e.localizedMessage ?: "Couldn't update artist name.")
            }
        }
    }

    fun friendlyAuthErrorMessage(error: Throwable, fallback: String): String {
        return when (error) {
            is FirebaseAuthWeakPasswordException ->
                "Password is too weak. Use at least $MIN_PASSWORD_LENGTH characters."
            is FirebaseAuthInvalidCredentialsException ->
                "Invalid email or password. Double-check your credentials and try again."
            is FirebaseAuthUserCollisionException ->
                "An account with that email already exists. Switch to Sign In (or use Google Sign-In)."
            is FirebaseAuthInvalidUserException ->
                "No account found for that email. Tap Create Account to register."
            else -> {
                val msg = error.localizedMessage.orEmpty()
                when {
                    msg.contains("CONFIGURATION_NOT_FOUND", ignoreCase = true) ||
                        msg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ->
                        "Email/Password sign-in needs to be enabled in Firebase Console (Authentication -> Sign-in method)."
                    msg.contains("NETWORK", ignoreCase = true) ->
                        "Network error. Check your internet connection and try again."
                    msg.isNotBlank() -> msg
                    else -> fallback
                }
            }
        }
    }

    fun signOut(
        context: Context,
        credentialManager: CredentialManager,
        onComplete: () -> Unit,
        scope: CoroutineScope
    ) {
        runCatching { auth.signOut() }
        scope.launch {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.e(TAG, "Failed to clear credential state", e)
            } finally {
                onComplete()
            }
        }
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
        val user = currentUser ?: run {
            onError("No account is currently signed in.")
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
                    if (resolveAuthProvider(user) == "google") {
                        val reauthed = tryReauthenticateWithGoogle(context, credentialManager, user)
                        if (reauthed.isSuccess) {
                            user.delete().await()
                        } else {
                            onRequiresRecentLogin(
                                reauthed.exceptionOrNull()?.localizedMessage
                                    ?: "For your security, tap Sign Out, sign back in, and tap Delete Cloud Data & Account again."
                            )
                            return@launch
                        }
                    } else {
                        onRequiresRecentLogin("For your security, tap Sign Out, sign back in with your email and password, and tap Delete Cloud Data & Account again.")
                        return@launch
                    }
                } catch (_: FirebaseAuthInvalidUserException) {
                    // User already invalidated/deleted on server; continue local cleanup
                }
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to clear credential state after deletion", e)
                }
                runCatching { auth.signOut() }
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (_: FirebaseAuthRecentLoginRequiredException) {
                onRequiresRecentLogin("For your security, tap Sign Out, sign back in, and tap Delete Cloud Data & Account again.")
            } catch (e: Exception) {
                Log.e(TAG, "Account deletion failed", e)
                onError(e.localizedMessage ?: "Failed to delete account. Please try again.")
            }
        }
    }

    private suspend fun tryReauthenticateWithGoogle(
        context: Context,
        credentialManager: CredentialManager,
        user: FirebaseUser
    ): Result<Unit> {
        val activity = resolveActivity(context)
            ?: return Result.failure(IllegalStateException("Please sign out, sign back in with Google, and retry deletion."))
        val clientId = getWebClientId(context)
            ?: return Result.failure(IllegalStateException("Google Sign-In configuration missing. Please sign out and retry."))
        return try {
            (activity.applicationContext as? com.example.GraffitiApp)?.appOpenAdManager?.skipNextResume()
            val idToken = requestGoogleIdTokenWithFallback(activity, credentialManager, clientId)
            val authCredential = GoogleAuthProvider.getCredential(idToken, null)
            user.reauthenticate(authCredential).await()
            Result.success(Unit)
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Re-authentication cancelled. Your cloud data was cleared; sign out and sign back in to finish deleting your account."))
        } catch (e: Exception) {
            Log.w(TAG, "Re-authentication failed", e)
            Result.failure(IllegalStateException("Please sign out, sign back in with ${user.email ?: "your Google account"}, and retry account deletion."))
        }
    }
}
