package com.zeitlerit.ncassistant.data.api.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** Standard OCS envelope: `{"ocs": {"meta": {...}, "data": ...}}`. */
@Serializable
data class OcsEnvelope<T>(
    val ocs: OcsBody<T>,
)

@Serializable
data class OcsBody<T>(
    val meta: OcsMeta,
    val data: T,
)

@Serializable
data class OcsMeta(
    val status: String,
    val statuscode: Int,
    val message: String? = null,
)

@Serializable
data class CapabilitiesData(
    val capabilities: Capabilities,
    val version: ServerVersion? = null,
)

@Serializable
data class ServerVersion(
    val major: Int,
    val string: String? = null,
)

@Serializable
data class Capabilities(
    val theming: ThemingCapability? = null,
    // Present on NC >= 30 when a TaskProcessing provider is installed.
    val taskprocessing: JsonElement? = null,
    /** Assistant app: version (all users) and enabled state (logged-in user). */
    val assistant: AssistantCapability? = null,
)

@Serializable
data class AssistantCapability(
    val version: String? = null,
    val enabled: Boolean? = null,
)

@Serializable
data class ThemingCapability(
    val name: String? = null,
    val color: String? = null,
    @kotlinx.serialization.SerialName("color-text")
    val colorText: String? = null,
    @kotlinx.serialization.SerialName("color-element")
    val colorElement: String? = null,
    val logo: String? = null,
)

@Serializable
data class UserData(
    val id: String,
    @kotlinx.serialization.SerialName("displayname")
    val displayName: String? = null,
)
