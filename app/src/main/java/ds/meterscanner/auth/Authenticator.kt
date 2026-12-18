package ds.meterscanner.auth

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.tasks.await

class Authenticator(private val auth: FirebaseAuth) {

    /** current user, re-emitted on every sign in / sign out */
    val user: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChangedBy { it?.uid }

    suspend fun signIn(login: String, pass: String) {
        auth.signInWithEmailAndPassword(login, pass).await()
    }

    suspend fun signUp(login: String, pass: String) {
        auth.createUserWithEmailAndPassword(login, pass).await()
    }

    fun signOut() = auth.signOut()

    val currentUser: FirebaseUser? get() = auth.currentUser
}
