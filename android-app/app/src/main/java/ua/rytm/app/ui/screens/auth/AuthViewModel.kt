package ua.rytm.app.ui.screens.auth

import kotlinx.coroutines.CancellationException
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.FirebaseNetworkException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import ua.rytm.app.RytmApplication
import ua.rytm.app.R
import ua.rytm.app.data.local.clearAllProfileScopedTables

// Google Sign-In is the primary path here too (matches the PWA's
// `.auth-google.btn-primary` convention — see CLAUDE.md's Auth section),
// but the native flow is fundamentally different from js/auth.js's
// signInWithPopup()/signInWithRedirect() dance: no popup-vs-redirect
// fallback, no WebAPK redirect-loses-state gotcha (all real bugs specific
// to the browser round-trip) — Credential Manager hands back a Google ID
// token directly, in-process, which is exchanged for a Firebase credential.
// Email+password fallback (the PWA's #auth-email-section) is NOT ported in
// this step — chesno not done, see ANDROID_MIGRATION.md's step-13 section.
//
// serverClientId is the project's auto-generated "Default Web Client ID"
// (client_type:3 entry in google-services.json) — required so Firebase can
// verify the ID token's audience; it is NOT the Android OAuth client.
private const val WEB_CLIENT_ID = "311094677098-bqfj1f4nkd5ntnbd4267kb26t9rnvi28.apps.googleusercontent.com"

class AuthViewModel : ViewModel() {
    private val auth = FirebaseAuth.getInstance()

    var currentUser by mutableStateOf<FirebaseUser?>(auth.currentUser)
        private set

    @get:StringRes
    var errorMessageRes by mutableStateOf<Int?>(null)
        private set
    fun consumeError() { errorMessageRes = null }

    var isSigningIn by mutableStateOf(false)
        private set

    var authMode by mutableStateOf(AuthMode.LOGIN)
        private set
    var formMessageRes by mutableStateOf<Int?>(null)
        private set

    private val authStateListener = FirebaseAuth.AuthStateListener { currentUser = it.currentUser }

    init {
        auth.addAuthStateListener(authStateListener)
    }

    override fun onCleared() {
        auth.removeAuthStateListener(authStateListener)
    }

    // Shared by signInWithGoogle() and reauthenticateWithGoogle() (needed
    // before deleteAccount() on a session Firebase considers stale — see
    // that function's own doc comment) — both just want a fresh Google
    // AuthCredential via Credential Manager, they differ only in what they
    // do with it afterward.
    private suspend fun fetchGoogleCredential(context: Context): AuthCredential? {
        val credentialManager = CredentialManager.create(context)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(WEB_CLIENT_ID)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()
        val result = credentialManager.getCredential(context, request)
        val credential = result.credential
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) return null
        val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
        return GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
    }

    fun signInWithGoogle(context: Context) {
        if (isSigningIn) return
        isSigningIn = true
        viewModelScope.launch {
            try {
                val credential = fetchGoogleCredential(context)
                if (credential != null) {
                    auth.signInWithCredential(credential).await()
                } else {
                    publishFormMessage(R.string.auth_error_generic)
                }
            } catch (e: NoCredentialException) {
                publishFormMessage(R.string.auth_error_google_unavailable)
            } catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) {
                // The user closed the account picker: not an error.
            } catch (e: GetCredentialException) {
                publishFormMessage(R.string.auth_error_google_unavailable)
            } catch (e: GoogleIdTokenParsingException) {
                publishFormMessage(R.string.auth_error_google_token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                publishFormMessage(R.string.auth_error_generic)
            } finally {
                isSigningIn = false
            }
        }
    }

    fun onAuthModeChanged(mode: AuthMode) {
        authMode = mode
        formMessageRes = null
    }

    fun submitEmail(emailInput: String, password: String) {
        if (isSigningIn) return
        val email = emailInput.trim()
        if (email.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            publishFormMessage(R.string.auth_error_invalid_email)
            return
        }
        // New passwords need 8+ characters; sign-in still accepts an older,
        // shorter one, or those accounts would be locked out.
        val tooShort = if (authMode == AuthMode.LOGIN) password.isEmpty() else password.length < NEW_PASSWORD_MIN
        if (tooShort) {
            publishFormMessage(if (authMode == AuthMode.LOGIN) R.string.auth_error_password_empty else R.string.auth_error_weak_password)
            return
        }
        isSigningIn = true
        formMessageRes = null
        viewModelScope.launch {
            try {
                if (authMode == AuthMode.LOGIN) auth.signInWithEmailAndPassword(email, password).await()
                else auth.createUserWithEmailAndPassword(email, password).await()
            } catch (_: FirebaseNetworkException) {
                publishFormMessage(R.string.auth_error_network)
            } catch (e: FirebaseAuthException) {
                publishFormMessage(authErrorMessage(e.errorCode))
            } catch (_: Exception) {
                publishFormMessage(R.string.auth_error_generic)
            } finally {
                isSigningIn = false
            }
        }
    }

    fun resetPassword(emailInput: String) {
        if (isSigningIn) return
        val email = emailInput.trim()
        if (email.isBlank()) {
            publishFormMessage(R.string.auth_error_reset_email_required)
            return
        }
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            publishFormMessage(R.string.auth_error_invalid_email)
            return
        }
        isSigningIn = true
        formMessageRes = null
        viewModelScope.launch {
            try {
                auth.sendPasswordResetEmail(email).await()
                publishFormMessage(R.string.auth_reset_sent)
            } catch (_: FirebaseNetworkException) {
                publishFormMessage(R.string.auth_error_network)
            } catch (e: FirebaseAuthException) {
                publishFormMessage(authErrorMessage(e.errorCode))
            } catch (_: Exception) {
                publishFormMessage(R.string.auth_error_generic)
            } finally {
                isSigningIn = false
            }
        }
    }

    private fun publishFormMessage(@StringRes message: Int) {
        formMessageRes = message
    }

    @StringRes private fun authErrorMessage(code: String): Int = when (code) {
        "ERROR_INVALID_EMAIL" -> R.string.auth_error_invalid_email
        "ERROR_USER_NOT_FOUND" -> R.string.auth_error_user_not_found
        "ERROR_WRONG_PASSWORD" -> R.string.auth_error_wrong_password
        "ERROR_INVALID_CREDENTIAL" -> R.string.auth_error_invalid_credentials
        "ERROR_EMAIL_ALREADY_IN_USE" -> R.string.auth_error_email_in_use
        "ERROR_WEAK_PASSWORD" -> R.string.auth_error_weak_password
        "ERROR_TOO_MANY_REQUESTS" -> R.string.auth_error_too_many
        "ERROR_NETWORK_REQUEST_FAILED" -> R.string.auth_error_network
        else -> R.string.auth_error_generic
    }

    fun signOut(context: android.content.Context) {
        authMode = AuthMode.LOGIN
        formMessageRes = null
        val app = context.applicationContext as RytmApplication
        viewModelScope.launch {
            // Listeners belong to this account. The cache itself stays when
            // "offline cache" is on; ProfileSyncCoordinator wipes it if a
            // different account signs in next.
            app.profileSyncCoordinator.stopRealtimeSync()
            auth.currentUser?.uid?.let { app.pushRepository.releaseOnSignOut(it) }
            auth.signOut()
            // Credential Manager's guide: forget the chosen account so the
            // next sign-in shows the picker instead of reusing it silently.
            runCatching {
                androidx.credentials.CredentialManager.create(app)
                    .clearCredentialState(androidx.credentials.ClearCredentialStateRequest())
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    var isDeletingAccount by mutableStateOf(false)
        private set

    // Server-side (functions/lib/account.js): every profile, transactions,
    // backups, push token, invites and shared-profile memberships, then the
    // Auth user itself. Done client-side this missed most of that, failed for
    // any history over 500 transactions (one batch) and, for email accounts,
    // could never pass Firebase's requires-recent-login check.
    /** Email/password accounts confirm deletion with their password; Google ones with the account picker. */
    val needsPasswordToDelete: Boolean
        get() = auth.currentUser?.providerData?.any { it.providerId == GoogleAuthProvider.PROVIDER_ID } != true &&
            auth.currentUser?.providerData?.any { it.providerId == com.google.firebase.auth.EmailAuthProvider.PROVIDER_ID } == true

    fun deleteAccount(context: Context, password: String? = null) {
        val user = auth.currentUser ?: return
        if (isDeletingAccount) return
        isDeletingAccount = true
        val uid = user.uid
        val app = context.applicationContext as RytmApplication
        viewModelScope.launch {
            // The server only deletes for a sign-in made in the last 5 minutes
            // (functions/index.js `account`): re-authenticate, then refresh the
            // ID token so it carries the new auth_time.
            try {
                val credential = if (!needsPasswordToDelete) fetchGoogleCredential(context)
                else password?.takeIf { it.isNotEmpty() }?.let { com.google.firebase.auth.EmailAuthProvider.getCredential(user.email.orEmpty(), it) }
                if (credential == null) { isDeletingAccount = false; return@launch }
                user.reauthenticate(credential).await()
                user.getIdToken(true).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) {
                isDeletingAccount = false
                return@launch
            } catch (e: Exception) {
                errorMessageRes = if (e is com.google.firebase.auth.FirebaseAuthInvalidCredentialsException) R.string.auth_reauth_wrong_password else R.string.auth_reauth_failed
                isDeletingAccount = false
                return@launch
            }
            try {
                app.profileSyncCoordinator.stopRealtimeSync()
                com.google.firebase.functions.FirebaseFunctions.getInstance()
                    .getHttpsCallable("account").apply { setTimeout(300, java.util.concurrent.TimeUnit.SECONDS) }
                    .call(mapOf("action" to "delete")).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessageRes = R.string.auth_delete_account_failed
                isDeletingAccount = false
                return@launch
            }
            app.pinStore.removePin(uid)
            app.financeDoc.forgetAccount(uid)
            app.database.clearAllProfileScopedTables()
            auth.signOut()
            isDeletingAccount = false
        }
    }

    // Only ever wired up behind BuildConfig.USE_FIREBASE_EMULATOR (see
    // build.gradle.kts/RytmApplication) — lets a session verify Firestore sync
    // code end to end against the local emulator without a live Google account or
    // typing any real credentials into anything.
    fun signInAnonymouslyForTesting() {
        if (isSigningIn) return
        isSigningIn = true
        viewModelScope.launch {
            try {
                auth.signInAnonymously().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessageRes = R.string.auth_emulator_sign_in_failed
            } finally {
                isSigningIn = false
            }
        }
    }
}

enum class AuthMode { LOGIN, REGISTER }

/** Minimum length for a new account password (NIST SP 800-63B); Firebase itself only asks for 6. */
internal const val NEW_PASSWORD_MIN = 8
