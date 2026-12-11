package com.zeitlerit.ncassistant.data.repository

import com.zeitlerit.ncassistant.data.api.AssistantApi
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
class ThemeRepository
    @Inject
    constructor(
        private val api: AssistantApi,
    ) {
        private val _colors = MutableStateFlow<ServerThemeColors?>(null)
        val colors: StateFlow<ServerThemeColors?> = _colors.asStateFlow()

        /** Best-effort: on failure the static Nextcloud-blue fallback stays. */
        suspend fun refresh() {
            val theming =
                runCatching {
                    api
                        .capabilities()
                        .ocs.data.capabilities.theming
                }.getOrNull()
            val primaryHex = theming?.color ?: return
            _colors.value = ServerThemeColors(primaryHex, theming.colorText ?: "#FFFFFF", theming.name)
        }

        fun clear() {
            _colors.value = null
        }
    }
