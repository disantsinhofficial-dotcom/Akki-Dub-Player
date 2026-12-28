package com.akki.dubplayer

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck

/**
 * Installs the build-variant App Check provider before app features request
 * Firebase tokens. Firebase auto-initializes from google-services.json when
 * that per-project file is present; local builds without it remain usable.
 */
class AkkiDubApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (FirebaseApp.getApps(this).isEmpty()) return

        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            createBuildVariantAppCheckProviderFactory(),
            true
        )
    }
}
