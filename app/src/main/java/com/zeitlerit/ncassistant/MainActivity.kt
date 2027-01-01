package com.zeitlerit.ncassistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.auth.NextcloudSsoManager
import com.zeitlerit.ncassistant.data.auth.SessionMonitor
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.ui.launch.LaunchRequest
import com.zeitlerit.ncassistant.ui.navigation.AppNavHost
import com.zeitlerit.ncassistant.ui.share.SharedContent
import com.zeitlerit.ncassistant.ui.theme.AssistantTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var authRepository: AuthRepository

    @Inject
    lateinit var capabilitiesRepository: CapabilitiesRepository

    @Inject
    lateinit var ssoManager: NextcloudSsoManager

    @Inject
    lateinit var sessionMonitor: SessionMonitor

    /** Whether credentials are stored; null until read (off the main thread). */
    private val isLoggedIn = mutableStateOf<Boolean?>(null)

    /** Text or files shared into the app ("Share → Nextcloud Assistant"). */
    private val sharedContent = mutableStateOf<SharedContent?>(null)

    /** The task type to open, e.g. from a launcher shortcut. */
    private val launchRequest = mutableStateOf<LaunchRequest?>(null)

    /** The SSO library's account chooser still reports through these legacy callbacks. */
    @Deprecated("Required by com.github.nextcloud:Android-SingleSignOn's AccountImporter API")
    @Suppress("DEPRECATION")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        ssoManager.handleActivityResult(requestCode, resultCode, data, this)
    }

    @Deprecated("Required by com.github.nextcloud:Android-SingleSignOn's AccountImporter API")
    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        ssoManager.handlePermissionsResult(requestCode, permissions, grantResults, this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        savedInstanceState?.getBundle(KEY_SHARED)?.let { sharedContent.value = SharedContent.fromBundle(it) }
        savedInstanceState?.getBundle(KEY_LAUNCH)?.let { launchRequest.value = LaunchRequest.fromBundle(it) }
        handleIntent(intent)
        // Recreated or restored: the tap that asked for a recording was earlier.
        if (savedInstanceState != null) dropRecordingRequest()
        // The first read decrypts the stored credentials (Android Keystore): not on the main
        // thread. Until it is known whether someone is signed in, nothing is drawn (the window
        // background shows); it is usually already cached by AssistantApplication.
        lifecycleScope.launch {
            isLoggedIn.value = withContext(Dispatchers.IO) { authRepository.currentCredentials() != null }
        }
        setContent {
            val serverColors by capabilitiesRepository.colors.collectAsState()
            val sessionExpired by sessionMonitor.expired.collectAsState()
            val shared by sharedContent
            val launch by launchRequest
            val loggedIn = isLoggedIn.value ?: return@setContent
            AssistantTheme(serverColors = serverColors) {
                AppNavHost(
                    isLoggedIn = loggedIn,
                    hasAccount = { authRepository.currentCredentials() != null },
                    sessionExpired = sessionExpired,
                    onLoggedIn = {
                        sessionMonitor.acknowledge()
                        // Signing in took a while: open the task, but don't surprise with a live microphone.
                        dropRecordingRequest()
                    },
                    shared = shared,
                    onSharedConsumed = { sharedContent.value = null },
                    launch = launch,
                    onLaunchConsumed = { launchRequest.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        // Left while the task types were still loading: don't start recording on return.
        dropRecordingRequest()
    }

    private fun dropRecordingRequest() {
        launchRequest.value = launchRequest.value?.copy(startRecording = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        sharedContent.value?.let { outState.putBundle(KEY_SHARED, it.toBundle()) }
        launchRequest.value?.let { outState.putBundle(KEY_LAUNCH, it.toBundle()) }
    }

    /**
     * Takes the shared content or launch request out of the intent so that a recreated activity
     * (rotation) does not apply it again over the user's edits. Content not yet
     * applied survives recreation via the saved instance state.
     */
    private fun handleIntent(intent: Intent?) {
        SharedContent.fromIntent(intent)?.let { sharedContent.value = it }
        intent?.removeExtra(Intent.EXTRA_TEXT)
        intent?.removeExtra(Intent.EXTRA_STREAM)
        LaunchRequest.fromIntent(intent)?.let { launchRequest.value = it }
        intent?.removeExtra(LaunchRequest.EXTRA_TASK_TYPE)
    }

    private companion object {
        const val KEY_SHARED = "shared_content"
        const val KEY_LAUNCH = "launch_request"
    }
}
