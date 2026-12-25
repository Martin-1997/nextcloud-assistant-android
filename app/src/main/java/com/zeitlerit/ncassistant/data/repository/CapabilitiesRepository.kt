package com.zeitlerit.ncassistant.data.repository

import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.data.api.dto.CapabilitiesData
import com.zeitlerit.ncassistant.data.cache.OfflineCache
import com.zeitlerit.ncassistant.domain.AppVersion
import com.zeitlerit.ncassistant.domain.ServerInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Raw hex strings from the theming capability; parsed in the UI layer. */
data class ServerThemeColors(
    val primaryHex: String,
    val onPrimaryHex: String,
    val serverName: String? = null,
)

@Singleton
class CapabilitiesRepository
    @Inject
    constructor(
        private val api: AssistantApi,
        private val cache: OfflineCache = OfflineCache.None,
    ) {
        private val _colors = MutableStateFlow<ServerThemeColors?>(null)
        val colors: StateFlow<ServerThemeColors?> = _colors.asStateFlow()

        /** Server major and Assistant version, once known: decides which features are shown. */
        private val _serverInfo = MutableStateFlow<ServerInfo?>(null)
        val serverInfo: StateFlow<ServerInfo?> = _serverInfo.asStateFlow()

        // Guarded by [lock]: values of the accounts that were active earlier in this process, by account ID.
        private val known = mutableMapOf<String, Pair<ServerInfo?, ServerThemeColors?>>()
        private var shownAccountId: String? = null
        private val lock = Any()

        /**
         * Shows the values of another account: the last known ones, if any, until the next
         * [refresh]. Never leaves another server's colors or features in place.
         */
        fun showAccount(accountId: String) {
            synchronized(lock) {
                val previous = shownAccountId
                if (previous == accountId) return
                shownAccountId = accountId
                if (previous != null) known[previous] = _serverInfo.value to _colors.value
                // The first account after the start or a sign-out: there is nothing of another one to replace.
                val values = known[accountId] ?: if (previous == null) return else null to null
                _serverInfo.value = values.first
                _colors.value = values.second
            }
        }

        /**
         * Reads theming and the server / Assistant versions. Best-effort: on
         * failure the values of the last time are used, if there are any. Otherwise the
         * static Nextcloud-blue fallback stays and features stay off.
         */
        suspend fun refresh() {
            val accountId = synchronized(lock) { shownAccountId }
            val account = cache.current()
            if (_serverInfo.value == null) account.capabilities()?.let { apply(it, accountId) }
            val data = runCatching { api.capabilities().ocs.data }.getOrNull() ?: return
            apply(data, accountId)
            account.saveCapabilities(data)
        }

        /** [accountId]: the account shown when the values were requested. */
        private fun apply(
            data: CapabilitiesData,
            accountId: String?,
        ) {
            val assistant = data.capabilities.assistant
            val assistantVersion = AppVersion.parse(assistant?.version)
            val info =
                ServerInfo(
                    serverMajor = data.version?.major,
                    assistantVersion = assistantVersion,
                    assistantEnabled = assistantVersion != null && assistant?.enabled != false,
                )
            val theming = data.capabilities.theming
            synchronized(lock) {
                // The user switched accounts meanwhile: this may be the other server's answer.
                if (shownAccountId != accountId) return
                _serverInfo.value = info
                theming?.color?.let { _colors.value = ServerThemeColors(it, theming.colorText ?: "#FFFFFF", theming.name) }
            }
        }

        internal fun update(info: ServerInfo?) {
            _serverInfo.value = info
        }

        /** Forgets the shown account (sign-out). */
        fun clear() {
            synchronized(lock) {
                shownAccountId?.let(known::remove)
                shownAccountId = null
                _colors.value = null
                _serverInfo.value = null
            }
        }
    }
