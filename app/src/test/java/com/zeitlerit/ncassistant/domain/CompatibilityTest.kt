package com.zeitlerit.ncassistant.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CompatibilityTest {
    @Test
    fun `app versions are parsed and compared numerically`() {
        assertEquals(AppVersion(4, 2, 0), AppVersion.parse("4.2.0"))
        assertEquals(AppVersion(3, 5), AppVersion.parse("3.5"))
        assertEquals(AppVersion(4, 0, 0), AppVersion.parse("4.0.0-beta.1"))
        assertNull(AppVersion.parse("abc"))
        assertNull(AppVersion.parse(null))
        assertTrue(AppVersion(3, 10) > AppVersion(3, 5, 2))
    }

    @Test
    fun `stable pairs of the window get the documented features`() {
        val nc33 = ServerInfo(33, AppVersion(3, 5, 2))
        val nc34 = ServerInfo(34, AppVersion(3, 5, 2))
        val nc35 = ServerInfo(35, AppVersion(4, 2, 0))
        val threeX = setOf(Feature.ChatMemories, Feature.ChatMarkdown)
        assertEquals(threeX, nc33.enabledFeatures)
        assertEquals(threeX, nc34.enabledFeatures)
        assertEquals(Feature.entries.toSet(), nc35.enabledFeatures)
    }

    @Test
    fun `an older Assistant on a new server decides`() {
        val info = ServerInfo(35, AppVersion(4, 0, 3))
        assertTrue(info.supports(Feature.ChatStreaming))
        assertFalse(info.supports(Feature.ChatCancelGeneration))
        assertFalse(info.supports(Feature.TaskQueuePosition))
    }

    @Test
    fun `unknown versions keep every feature off`() {
        assertEquals(emptySet<Feature>(), ServerInfo(35, null).enabledFeatures)
        assertEquals(emptySet<Feature>(), ServerInfo(null, AppVersion(4, 2)).enabledFeatures)
    }

    @Test
    fun `servers below the window and a disabled Assistant are flagged`() {
        assertFalse(ServerInfo(32, AppVersion(2, 14)).isServerSupported)
        assertTrue(ServerInfo(33, AppVersion(3, 5)).isServerSupported)
        assertFalse(ServerInfo(35, null).isAssistantUsable)
        assertFalse(ServerInfo(35, AppVersion(4, 2), assistantEnabled = false).isAssistantUsable)
    }

    /** docs/compatibility.md must name every feature and the same window as the code. */
    @Test
    fun `every maintained major has a stable Assistant`() {
        assertEquals(SupportWindow.MAINTAINED_MAJORS.toSet(), SupportWindow.STABLE_ASSISTANT.keys)
    }

    @Test
    fun `the compatibility matrix matches the code`() {
        val doc =
            generateSequence(File("").absoluteFile) { it.parentFile }
                .map { File(it, "docs/compatibility.md") }
                .first { it.exists() }
                .readText()
        Feature.entries.forEach { feature ->
            val row = doc.lines().singleOrNull { "(`${feature.name}`)" in it }
            requireNotNull(row) { "docs/compatibility.md has no row for ${feature.name}" }
            val cells = row.split('|').map { it.trim() }.filter { it.isNotEmpty() }
            val expected =
                SupportWindow.MAINTAINED_MAJORS
                    .map { ServerInfo(it, SupportWindow.STABLE_ASSISTANT.getValue(it)) }
                    .map { if (it.supports(feature)) "on" else "off" }
            assertEquals("matrix row for ${feature.name}", expected, cells.takeLast(expected.size))
        }
        assertTrue(doc.contains("Nextcloud ${SupportWindow.OLDEST_MAJOR} to ${SupportWindow.NEWEST_MAJOR}"))
        SupportWindow.MAINTAINED_MAJORS.forEach { major ->
            val assistant = SupportWindow.STABLE_ASSISTANT.getValue(major)
            assertTrue("header for $major", doc.contains("NC $major + Assistant ${assistant.major}.${assistant.minor}"))
        }
    }
}
