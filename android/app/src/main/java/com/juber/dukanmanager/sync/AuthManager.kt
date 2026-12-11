package com.juber.dukanmanager.sync

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

/** Login ki sthiti — UI isi se decide karta hai ke login screen dikhe ya app. */
sealed interface AuthState {
    /** Firebase hi configure nahi hua — app Local mode me chalega, login nahi chahiye. */
    data object NotConfigured : AuthState

    /** Firebase hai, par koi login nahi. */
    data object SignedOut : AuthState

    /** Login ho gaya — uid hi dukaan ki pehchan hai (shops/{uid}). */
    data class SignedIn(val uid: String, val email: String) : AuthState

    data class Error(val message: String) : AuthState
}

/**
 * Ek email = ek dukaan. Firebase Email/Password Auth ka patla sa wrapper.
 * Wahi email desktop app me login hoga to wahi `shops/{uid}` data milega — sync yahi se banta hai.
 */
class AuthManager(private val context: Context) {

    private val configured: Boolean = FirebaseConfig.isConfigured(context)
    private val auth: FirebaseAuth? = if (configured) FirebaseAuth.getInstance() else null

    private val _state = MutableStateFlow<AuthState>(currentState())
    val state: StateFlow<AuthState> = _state

    private fun currentState(): AuthState {
        if (!configured) return AuthState.NotConfigured
        val user = auth?.currentUser ?: return AuthState.SignedOut
        return AuthState.SignedIn(uid = user.uid, email = user.email ?: "")
    }

    fun refresh() {
        _state.value = currentState()
    }

    /** Naya account (pehli baar dukaan setup). */
    suspend fun signUp(email: String, password: String): AuthState {
        val a = auth ?: return AuthState.NotConfigured
        return try {
            a.createUserWithEmailAndPassword(email.trim(), password).await()
            currentState().also { _state.value = it }
        } catch (e: Exception) {
            AuthState.Error(e.message ?: "Account nahi ban paya")
        }
    }

    /** Pehle se bane account se login (dusra phone / desktop ke baad phone par). */
    suspend fun signIn(email: String, password: String): AuthState {
        val a = auth ?: return AuthState.NotConfigured
        return try {
            a.signInWithEmailAndPassword(email.trim(), password).await()
            currentState().also { _state.value = it }
        } catch (e: Exception) {
            AuthState.Error(e.message ?: "Login nahi ho paya")
        }
    }

    fun signOut() {
        auth?.signOut()
        refresh()
    }

    /** Sync ke liye current uid; login/config na ho to null (sync skip hoga). */
    fun currentUid(): String? = (state.value as? AuthState.SignedIn)?.uid
}
