@file:Suppress("MagicNumber") // the version numbers are the data of this file

package com.zeitlerit.ncassistant.domain

/**
 * Which Nextcloud / Assistant combinations the app targets, and which client
 * features each combination has. See docs/compatibility.md for the matrix;
 * update both when the maintenance window moves.
 */
object SupportWindow {
    /** Nextcloud majors in maintenance (Maintenance and Release Schedule, December 2026). */
    val MAINTAINED_MAJORS = 33..35

    /** Stable Assistant release per maintained major (the pairs the matrix and the live tests cover). */
    val STABLE_ASSISTANT: Map<Int, AppVersion> =
        mapOf(
            33 to AppVersion(3, 5, 2),
            34 to AppVersion(3, 5, 2),
            35 to AppVersion(4, 2, 0),
        )

    val OLDEST_MAJOR: Int get() = MAINTAINED_MAJORS.first
    val NEWEST_MAJOR: Int get() = MAINTAINED_MAJORS.last
}

/** A dotted app version like "4.2.0" (missing parts count as 0, suffixes are ignored). */
data class AppVersion(
    val major: Int,
    val minor: Int = 0,
    val patch: Int = 0,
) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString() = "$major.$minor.$patch"

    companion object {
        fun parse(raw: String?): AppVersion? {
            val parts =
                raw
                    ?.trim()
                    ?.split('.', '-', '+')
                    ?.take(VERSION_PARTS)
                    ?.map { it.toIntOrNull() }
                    ?: return null
            val major = parts.firstOrNull() ?: return null
            return AppVersion(major, parts.getOrNull(1) ?: 0, parts.getOrNull(2) ?: 0)
        }

        private const val VERSION_PARTS = 3
    }
}

/**
 * Client features that depend on the server. [minAssistant] is the first
 * Assistant release whose web UI offers the feature; [minServer] is the first
 * Nextcloud major whose API provides it (if the server is the limit).
 */
enum class Feature(
    val minAssistant: AppVersion,
    val minServer: Int = SupportWindow.OLDEST_MAJOR,
) {
    /** "Remember this" for chat sessions (memories). */
    ChatMemories(AppVersion(3, 1)),

    /** Chat answers are Markdown. */
    ChatMarkdown(AppVersion(3, 2)),

    /** Partial answer shown while it is generated. */
    ChatStreaming(AppVersion(4, 0)),

    /** The model's reasoning, shown on demand. */
    ChatReasoning(AppVersion(4, 0)),

    /** Stop a running chat generation. */
    ChatCancelGeneration(AppVersion(4, 1)),

    /** Select and delete several conversations at once. */
    ChatBulkDelete(AppVersion(4, 1)),

    /** Titles are generated automatically after the first answer. */
    ChatAutoTitles(AppVersion(4, 2)),

    /** Position of a scheduled task in the processing queue (core API since NC 35). */
    TaskQueuePosition(AppVersion(4, 1), minServer = 35),
}

/** What the connected server runs, read from the capabilities after login. */
data class ServerInfo(
    val serverMajor: Int?,
    /** Installed Assistant app version, null if the app is missing. */
    val assistantVersion: AppVersion?,
    /** False when an admin or the user turned the Assistant off. */
    val assistantEnabled: Boolean = assistantVersion != null,
) {
    val isServerSupported: Boolean get() = serverMajor == null || serverMajor >= SupportWindow.OLDEST_MAJOR

    val isAssistantUsable: Boolean get() = assistantVersion != null && assistantEnabled

    /** Unknown versions get the conservative answer: features are off. */
    fun supports(feature: Feature): Boolean {
        val assistant = assistantVersion ?: return false
        val server = serverMajor ?: return false
        return assistant >= feature.minAssistant && server >= feature.minServer
    }

    val enabledFeatures: Set<Feature> get() = Feature.entries.filter(::supports).toSet()
}
