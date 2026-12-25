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

        /**
         * Reads theming and the server / Assistant versions. Best-effort: on
         * failure the values of the last time are used, if there are any. Otherwise the
         * static Nextcloud-blue fallback stays and features stay off.
         */
        suspend fun refresh() {
            val account = cache.current()
            if (_serverInfo.value == null) account.capabilities()?.let(::apply)
            val data = runCatching { api.capabilities().ocs.data }.getOrNull() ?: return
            apply(data)
            account.saveCapabilities(data)
        }

        private fun apply(data: CapabilitiesData) {
            val assistant = data.capabilities.assistant
            val assistantVersion = AppVersion.parse(assistant?.version)
            update(
                ServerInfo(
                    serverMajor = data.version?.major,
                    assistantVersion = assistantVersion,
                    assistantEnabled = assistantVersion != null && assistant?.enabled != false,
                ),
            )
            val theming = data.capabilities.theming
            val primaryHex = theming?.color ?: return
            _colors.value = ServerThemeColors(primaryHex, theming.colorText ?: "#FFFFFF", theming.name)
        }

        internal fun update(info: ServerInfo?) {
            _serverInfo.value = info
        }

        fun clear() {
            _colors.value = null
            _serverInfo.value = null
        }
    }
