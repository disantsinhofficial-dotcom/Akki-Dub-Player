package com.akki.dubplayer

import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.appcheck.FirebaseAppCheck
import java.io.IOException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Supplies short-lived Firebase credentials for the authenticated translation
 * backend. No Gemini API key is stored in or requested by this class.
 */
class FirebaseTranslationTokenProvider(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val appCheck: FirebaseAppCheck = FirebaseAppCheck.getInstance()
) {
    suspend fun firebaseIdToken(): String {
        val user = auth.currentUser
            ?: auth.signInAnonymously().awaitResult().user
            ?: throw IOException("Firebase anonymous sign-in returned no user")

        return user.getIdToken(false).awaitResult().token
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("Firebase Authentication returned an empty ID token")
    }

    suspend fun appCheckToken(): String {
        return appCheck.getAppCheckToken(false).awaitResult().token
            .takeIf { it.isNotBlank() }
            ?: throw IOException("Firebase App Check returned an empty token")
    }
}

private suspend fun <T> Task<T>.awaitResult(): T =
    suspendCancellableCoroutine { continuation ->
        addOnCompleteListener(Executor { command -> command.run() }) { task ->
            if (!continuation.isActive) return@addOnCompleteListener
            if (task.isSuccessful) {
                continuation.resume(task.result)
            } else {
                continuation.resumeWithException(
                    task.exception ?: IOException("Firebase request failed without an exception")
                )
            }
        }
    }
