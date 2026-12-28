package com.akki.dubplayer

import com.google.android.gms.tasks.Tasks
import com.google.firebase.appcheck.AppCheckToken
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GetTokenResult
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.mockito.Mockito

class FirebaseTranslationTokenProviderTest {

    @Test
    fun returnsIdTokenForExistingFirebaseUser(): Unit = runBlocking {
        val auth = Mockito.mock(FirebaseAuth::class.java)
        val appCheck = Mockito.mock(FirebaseAppCheck::class.java)
        val user = Mockito.mock(FirebaseUser::class.java)
        val tokenResult = Mockito.mock(GetTokenResult::class.java)
        Mockito.`when`(auth.currentUser).thenReturn(user)
        Mockito.`when`(user.getIdToken(false)).thenReturn(Tasks.forResult(tokenResult))
        Mockito.`when`(tokenResult.token).thenReturn("firebase-id-token")

        val provider = FirebaseTranslationTokenProvider(auth, appCheck)

        assertEquals("firebase-id-token", provider.firebaseIdToken())
        Mockito.verify(auth, Mockito.never()).signInAnonymously()
    }

    @Test
    fun signsInAnonymouslyWhenNoFirebaseUserExists(): Unit = runBlocking {
        val auth = Mockito.mock(FirebaseAuth::class.java)
        val appCheck = Mockito.mock(FirebaseAppCheck::class.java)
        val user = Mockito.mock(FirebaseUser::class.java)
        val authResult = Mockito.mock(AuthResult::class.java)
        val tokenResult = Mockito.mock(GetTokenResult::class.java)
        Mockito.`when`(auth.currentUser).thenReturn(null)
        Mockito.`when`(auth.signInAnonymously()).thenReturn(Tasks.forResult(authResult))
        Mockito.`when`(authResult.user).thenReturn(user)
        Mockito.`when`(user.getIdToken(false)).thenReturn(Tasks.forResult(tokenResult))
        Mockito.`when`(tokenResult.token).thenReturn("anonymous-id-token")

        val provider = FirebaseTranslationTokenProvider(auth, appCheck)

        assertEquals("anonymous-id-token", provider.firebaseIdToken())
        Mockito.verify(auth).signInAnonymously()
    }

    @Test
    fun returnsAppCheckToken(): Unit = runBlocking {
        val auth = Mockito.mock(FirebaseAuth::class.java)
        val appCheck = Mockito.mock(FirebaseAppCheck::class.java)
        val tokenResult = Mockito.mock(AppCheckToken::class.java)
        Mockito.`when`(appCheck.getAppCheckToken(false)).thenReturn(Tasks.forResult(tokenResult))
        Mockito.`when`(tokenResult.token).thenReturn("app-check-token")

        val provider = FirebaseTranslationTokenProvider(auth, appCheck)

        assertEquals("app-check-token", provider.appCheckToken())
    }

    @Test
    fun rejectsEmptyFirebaseAndAppCheckTokens(): Unit = runBlocking {
        val auth = Mockito.mock(FirebaseAuth::class.java)
        val appCheck = Mockito.mock(FirebaseAppCheck::class.java)
        val user = Mockito.mock(FirebaseUser::class.java)
        val idToken = Mockito.mock(GetTokenResult::class.java)
        val appCheckToken = Mockito.mock(AppCheckToken::class.java)
        Mockito.`when`(auth.currentUser).thenReturn(user)
        Mockito.`when`(user.getIdToken(false)).thenReturn(Tasks.forResult(idToken))
        Mockito.`when`(idToken.token).thenReturn(" ")
        Mockito.`when`(appCheck.getAppCheckToken(false)).thenReturn(Tasks.forResult(appCheckToken))
        Mockito.`when`(appCheckToken.token).thenReturn("")

        val provider = FirebaseTranslationTokenProvider(auth, appCheck)

        assertThrows(IOException::class.java) { runBlocking { provider.firebaseIdToken() } }
        assertThrows(IOException::class.java) { runBlocking { provider.appCheckToken() } }
    }
}
