package com.zeitlerit.ncassistant

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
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
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        // Polling of running tasks pauses while no activity is visible.
        ProcessLifecycleOwner.get().lifecycle.addObserver(appVisibility)
        // Opened/shared outputs and recordings left over from earlier sessions or crashes.
        applicationScope.launch { cachedFiles.deleteStale() }
    }
}
