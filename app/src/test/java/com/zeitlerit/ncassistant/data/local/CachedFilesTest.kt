package com.zeitlerit.ncassistant.data.local

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
// Not AssistantApplication: its cleanup at startup would delete the same files at the same time.
@Config(sdk = [35], application = Application::class)
class CachedFilesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val localFiles = LocalFiles(context)

    private val hourAgo = System.currentTimeMillis() - 60 * 60 * 1_000L
    private val twoDaysAgo = System.currentTimeMillis() - 2 * 24 * 60 * 60 * 1_000L

    private fun recording(
        name: String,
        modified: Long,
    ) = File(localFiles.tempDir(), name).apply {
        writeText("audio")
        setLastModified(modified)
    }

    /** Same place [LocalFiles.cache] writes to (its FileProvider URI isn't resolvable under Robolectric). */
    private fun sharedOutput(
        name: String,
        modified: Long,
    ) = File(File(context.cacheDir, "shared").apply { mkdirs() }, name).apply {
        writeBytes(byteArrayOf(1, 2, 3))
        setLastModified(modified)
    }

    @Test
    fun `stale recordings and shared outputs are deleted, recent ones kept`() {
        val oldRecording = recording("old.m4a", twoDaysAgo)
        val newRecording = recording("new.m4a", hourAgo)
        val oldOutput = sharedOutput("old.png", twoDaysAgo)
        val newOutput = sharedOutput("new.png", hourAgo)

        localFiles.deleteStale()

        assertFalse(oldRecording.exists())
        assertFalse(oldOutput.exists())
        assertTrue(newRecording.exists())
        assertTrue(newOutput.exists())
    }

    @Test
    fun `deleteAll removes every cached file, but nothing else in the cache`() {
        val other = File(context.cacheDir, "other.txt").apply { writeText("keep") }
        recording("new.m4a", hourAgo)
        sharedOutput("new.png", hourAgo)

        localFiles.deleteAll()

        assertFalse(File(context.cacheDir, "tmp").exists())
        assertFalse(File(context.cacheDir, "shared").exists())
        assertTrue(other.exists())
        // Recording still works afterwards: the directory is recreated on use.
        assertTrue(localFiles.tempDir().isDirectory)
    }
}
