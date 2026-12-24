package com.zeitlerit.ncassistant

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import com.zeitlerit.ncassistant.data.repository.AppVisibility
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class AssistantApplication : Application() {
    @Inject
    lateinit var appVisibility: AppVisibility

    override fun onCreate() {
        super.onCreate()
        // Polling of running tasks pauses while no activity is visible.
        ProcessLifecycleOwner.get().lifecycle.addObserver(appVisibility)
    }
}
