package com.zeitlerit.ncassistant

import android.app.Application
import android.os.StrictMode
import androidx.lifecycle.ProcessLifecycleOwner
import com.zeitlerit.ncassistant.data.auth.CredentialStorage
import com.zeitlerit.ncassistant.data.cache.OfflineCache
import com.zeitlerit.ncassistant.data.local.CachedFiles
import com.zeitlerit.ncassistant.data.repository.AppVisibility
import com.zeitlerit.ncassistant.di.ApplicationScope
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class AssistantApplication : Application() {
    @Inject
    lateinit var appVisibility: AppVisibility

    @Inject
    lateinit var cachedFiles: CachedFiles

    @Inject
    lateinit var offlineCache: OfflineCache

    @Inject
    lateinit var credentialStorage: CredentialStorage

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            // Surfaces disk and Keystore work on the main thread during development (log only).
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy
                    .Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .penaltyLog()
                    .build(),
            )
        }
        // Decrypt the stored credentials once, in the background, before the first screen needs them.
        applicationScope.launch { runCatching { credentialStorage.load() } }
        // Polling of running tasks pauses while no activity is visible.
        ProcessLifecycleOwner.get().lifecycle.addObserver(appVisibility)
        // Opened/shared outputs and recordings left over from earlier sessions or crashes.
        applicationScope.launch { cachedFiles.deleteStale() }
        // Offline data of an account whose sign-out was interrupted.
        applicationScope.launch { runCatching { offlineCache.retainOnly(credentialStorage.accounts()) } }
    }
}
