package com.zeitlerit.ncassistant

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

/**
 * Every translation has every string, and every string formats with the
 * arguments the code passes (a broken placeholder would crash at runtime).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LocalizationTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    private fun localized(tag: String): Context =
        app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) })

    private val stringIds = R.string::class.java.fields.associate { it.name to it.getInt(null) }
    private val pluralIds = R.plurals::class.java.fields.associate { it.name to it.getInt(null) }

    /** Sample arguments matching the English string's placeholders. */
    private fun argsFor(english: String): Array<Any> =
        Regex("""%(\d)\$([sd])""")
            .findAll(english)
            .distinctBy { it.groupValues[1] }
            .sortedBy { it.groupValues[1] }
            .map<MatchResult, Any> { if (it.groupValues[2] == "d") 42 else "x" }
            .toList()
            .toTypedArray()

    @Test
    fun `every language formats every string`() {
        val english = localized("en")
        LANGUAGES.forEach { tag ->
            val ctx = localized(tag)
            stringIds.forEach { (name, id) ->
                val args = argsFor(english.getString(id))
                val text = ctx.getString(id, *args)
                assertTrue("$tag/$name is empty", text.isNotBlank())
            }
            pluralIds.forEach { (name, id) ->
                listOf(0, 1, 2, 3, 5, 11, 21, 22, 25, 101).forEach { n ->
                    assertTrue("$tag/$name($n)", ctx.resources.getQuantityString(id, n, n).isNotBlank())
                }
            }
        }
    }

    @Test
    fun `the device language is picked`() {
        LANGUAGES.filter { it != "en" }.forEach { tag ->
            assertNotEquals(tag, localized("en").getString(R.string.history), localized(tag).getString(R.string.history))
        }
        // Region variants fall back to the language; unknown languages to English.
        assertEquals(localized("fr").getString(R.string.history), localized("fr-CA").getString(R.string.history))
        assertEquals(localized("en").getString(R.string.history), localized("sv").getString(R.string.history))
    }

    @Test
    fun `every translation file has the same keys as English`() {
        val res =
            generateSequence(File("").absoluteFile) { it.parentFile }
                .map { File(it, "app/src/main/res") }
                .first { it.isDirectory }

        fun keys(dir: String) =
            Regex("""<(string|plurals) name="([^"]+)"(?! translatable="false")""")
                .findAll(File(res, "$dir/strings.xml").readText())
                .map { it.groupValues[2] }
                .toSet()
        val english = keys("values")
        val dirs = res.listFiles()!!.filter { it.name.startsWith("values-") && File(it, "strings.xml").exists() }
        assertEquals(LANGUAGES.size - 1, dirs.size)
        dirs.forEach { assertEquals("keys of ${it.name}", english, keys(it.name)) }
    }

    private companion object {
        val LANGUAGES = listOf("en", "de", "fr", "es", "it", "pt-BR", "nl", "ru", "zh-CN", "pl")
    }
}
