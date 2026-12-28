package com.akki.dubplayer

/**
 * Builds the existing HTTP translation adapter with Firebase ID and App Check
 * credentials refreshed for each request. The service URL is a Gradle build
 * property, not a secret and not hard-coded into the Android app.
 */
object SecureTranslationEngineFactory {
    fun createConfigured(): HttpDialogueTranslationEngine {
        val endpoint = BuildConfig.TRANSLATION_ENDPOINT.trim()
        require(endpoint.isNotEmpty()) {
            "Set AKKI_TRANSLATION_ENDPOINT in your local Gradle properties before enabling cloud translation."
        }

        val tokens = FirebaseTranslationTokenProvider()
        return HttpDialogueTranslationEngine(
            endpoint = endpoint,
            bearerTokenProvider = { tokens.firebaseIdToken() },
            appCheckTokenProvider = { tokens.appCheckToken() }
        )
    }
}
