package com.zeitlerit.ncassistant.data.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.nextcloud.android.sso.AccountImporter
import com.nextcloud.android.sso.exceptions.AccountImportCancelledException
import com.nextcloud.android.sso.exceptions.AndroidGetAccountsPermissionNotGranted
import com.nextcloud.android.sso.exceptions.NextcloudFilesAppNotInstalledException
import com.nextcloud.android.sso.helper.SingleAccountHelper
import com.nextcloud.android.sso.model.SingleSignOnAccount
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The one piece of [NextcloudSsoManager] that AuthRepository needs on
 *  sign-out — split out so AuthRepository can be constructed in a plain JVM
 *  unit test with a fake, instead of needing a real Android [Context] just
 *  to satisfy NextcloudSsoManager's constructor. */
interface SsoAccountManager {
    /** Removes everything stored for any SSO account. */
    fun clearAccount()

    /** Removes one of several SSO accounts; null is the library's "current" one. */
    fun removeAccount(name: String?)
}

/** The subset of [NextcloudSsoManager] that LoginViewModel needs — split out
 *  for the same reason as [SsoAccountManager]: a plain JVM unit test can
 *  fake this without a real Android [Context]. MainActivity still injects
 *  the concrete NextcloudSsoManager directly for handleActivityResult/
 *  handlePermissionsResult, which need a real Activity/Intent and aren't
 *  reachable from a ViewModel anyway. */
interface SsoLoginManager {
    val events: SharedFlow<SsoEvent>

    fun consumeEvent()

    /** Queries the package manager, so implementations do the work off the main thread. */
    suspend fun isFilesAppInstalled(): Boolean

    fun pickAccount(activity: Activity)
}

sealed interface SsoEvent {
    data class AccountPicked(
        val credentials: Credentials,
    ) : SsoEvent

    data object Cancelled : SsoEvent

    data class Error(
        val message: String,
    ) : SsoEvent
}

/**
 * Wraps the Android-SingleSignOn library (PLAN.md §3/§9 — a v1.x
 * convenience layered onto the standalone Login Flow v2, not a v1.0
 * requirement): if the Nextcloud Files app is installed, its own account +
 * network stack can be reused instead of a fresh browser login. The
 * library's account-picker result only reaches the app via
 * Activity.onActivityResult, so MainActivity forwards into here and this
 * class republishes the outcome as a [SharedFlow] any ViewModel can collect
 * — that's the only reason this exists as a singleton rather than living
 * directly in LoginViewModel, which doesn't have an Activity reference of
 * its own.
 */
@Singleton
class NextcloudSsoManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val ssoNetworkClient: com.zeitlerit.ncassistant.data.network.SsoNetworkClient,
    ) : SsoAccountManager,
        SsoLoginManager {
        // replay = 1 so an event emitted before LoginViewModel's collector
        // attaches (e.g. the process was killed while the user was in the
        // separate Files app, and onActivityResult fires again before
        // init{} has subscribed) isn't lost. Consumers must call
        // consumeEvent() once they've acted on it, or the same event would
        // otherwise be replayed to every future subscriber forever.
        private val _events = MutableSharedFlow<SsoEvent>(replay = 1, extraBufferCapacity = 1)
        override val events: SharedFlow<SsoEvent> = _events.asSharedFlow()

        /** Drops the replayed event once a collector has acted on it. */
        @OptIn(ExperimentalCoroutinesApi::class)
        override fun consumeEvent() = _events.resetReplayCache()

        override suspend fun isFilesAppInstalled(): Boolean =
            withContext(Dispatchers.IO) {
                isFilesAppInstalled { pkg -> runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess }
            }

        /**
         * Removes everything the SSO library stored for this app: the cached auth
         * tokens and its own preferences (which hold the serialized account,
         * including the token, in plain text), and drops the open AIDL client.
         */
        override fun clearAccount() {
            ssoNetworkClient.reset()
            runCatching { AccountImporter.clearAllAuthTokens(context) }
            AccountImporter
                .getSharedPreferences(context)
                .edit()
                .clear()
                .commit()
        }

        override fun removeAccount(name: String?) {
            val accountName =
                name ?: runCatching { SingleAccountHelper.getCurrentSingleSignOnAccount(context).name }.getOrNull() ?: return
            ssoNetworkClient.reset(accountName)
            // The library has no call for this; the key is its AccountImporter.getPrefKeyForAccount.
            AccountImporter
                .getSharedPreferences(context)
                .edit()
                .remove("PREF_ACCOUNT_STRING$accountName")
                .commit()
        }

        /** Launches the library's account chooser. Its result arrives later,
         *  via [handleActivityResult] — see this class's kdoc. */
        override fun pickAccount(activity: Activity) {
            try {
                AccountImporter.pickNewAccount(activity)
            } catch (e: NextcloudFilesAppNotInstalledException) {
                _events.tryEmit(SsoEvent.Error(e.message ?: "Nextcloud app not installed"))
            } catch (e: AndroidGetAccountsPermissionNotGranted) {
                // The library itself triggers the runtime permission request
                // here; handlePermissionsResult() below receives the user's
                // answer, but pickAccount() must be called again afterward
                // to actually open the chooser — surface that as a
                // retry-driving message rather than a hard failure.
                _events.tryEmit(SsoEvent.Error(e.message ?: "Grant account access, then try again"))
            }
        }

        fun handleActivityResult(
            requestCode: Int,
            resultCode: Int,
            data: Intent?,
            activity: Activity,
        ) {
            try {
                AccountImporter.onActivityResult(
                    requestCode,
                    resultCode,
                    data,
                    activity,
                    object : AccountImporter.IAccountAccessGranted {
                        override fun accountAccessGranted(account: SingleSignOnAccount) {
                            // Not committed as the library's "current" account: requests name their
                            // account, and a login from before that still relies on the current one.
                            val credentials =
                                Credentials(
                                    serverUrl = account.url,
                                    username = account.userId,
                                    appPassword = account.token,
                                    isSso = true,
                                    ssoAccountName = account.name,
                                )
                            _events.tryEmit(SsoEvent.AccountPicked(credentials))
                        }
                    },
                )
            } catch (
                @Suppress("SwallowedException") e: AccountImportCancelledException,
            ) {
                // The user backing out of the account chooser is a normal,
                // expected outcome here, not a failure worth logging.
                _events.tryEmit(SsoEvent.Cancelled)
            }
        }

        fun handlePermissionsResult(
            requestCode: Int,
            permissions: Array<String>,
            grantResults: IntArray,
            activity: Activity,
        ) {
            AccountImporter.onRequestPermissionsResult(requestCode, permissions, grantResults, activity)
        }
    }

/** Same three packages the library's own AndroidManifest.xml <queries>
 *  block declares visibility for (prod/QA/beta). A plain top-level function
 *  taking the "is this package installed" check as a parameter, rather than
 *  a NextcloudSsoManager method, so the "is any known package installed"
 *  logic is unit-testable without a real PackageManager. */
internal fun isFilesAppInstalled(isPackageInstalled: (String) -> Boolean): Boolean =
    listOf("com.nextcloud.client", "com.nextcloud.android.qa", "com.nextcloud.android.beta").any(isPackageInstalled)
