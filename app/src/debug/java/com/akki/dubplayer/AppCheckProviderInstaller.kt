package com.akki.dubplayer

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/** Debug-only provider. Register its generated token in Firebase Console; never commit it. */
internal fun createBuildVariantAppCheckProviderFactory(): AppCheckProviderFactory =
    DebugAppCheckProviderFactory.getInstance()
