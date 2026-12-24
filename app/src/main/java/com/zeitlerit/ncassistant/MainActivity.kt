package com.zeitlerit.ncassistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.auth.NextcloudSsoManager
import com.zeitlerit.ncassistant.data.auth.SessionMonitor
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.ui.navigation.AppNavHost
import com.zeitlerit.ncassistant.ui.theme.AssistantTheme
import dagger.hilt.android.AndroidEntryPoint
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

    /** Text shared into the app ("Share → Nextcloud Assistant"). */
    private val sharedText = mutableStateOf<String?>(null)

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
        savedInstanceState?.getString(KEY_SHARED_TEXT)?.let { sharedText.value = it }
        handleIntent(intent)
        val isLoggedIn = authRepository.currentCredentials() != null
        setContent {
            val serverColors by capabilitiesRepository.colors.collectAsState()
            val sessionExpired by sessionMonitor.expired.collectAsState()
            val shared by sharedText
            AssistantTheme(serverColors = serverColors) {
                AppNavHost(
                    isLoggedIn = isLoggedIn,
                    sessionExpired = sessionExpired,
                    onLoggedIn = sessionMonitor::acknowledge,
                    sharedText = shared,
                    onSharedTextConsumed = { sharedText.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        sharedText.value?.let { outState.putString(KEY_SHARED_TEXT, it) }
    }

    /**
     * Takes the shared text out of the intent so that a recreated activity
     * (rotation) does not apply it again over the user's edits. Text not yet
     * applied survives recreation via the saved instance state.
     */
    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { sharedText.value = it }
            intent.removeExtra(Intent.EXTRA_TEXT)
        }
    }

    private companion object {
        const val KEY_SHARED_TEXT = "shared_text"
    }
}
