package com.zeitlerit.ncassistant

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zeitlerit.ncassistant.data.auth.CredentialStore
import com.zeitlerit.ncassistant.data.auth.Credentials
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Drives the real app against a real Nextcloud (33, 34 or 35 in CI) with the Assistant app and
 * fake AI providers (docker/docker-compose.yml). Instrumentation arguments:
 * ncUrl (e.g. http://10.0.2.2:18081), ncUser, ncPassword. Skipped without them.
 *
 * Login Flow v2 needs a browser, so the test stores an app password directly
 * (exactly what a completed login flow stores) before the activity starts.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class EndToEndTest {
    private val args = InstrumentationRegistry.getArguments()
    private val serverUrl: String? = args.getString("ncUrl")

    private val hiltRule = HiltAndroidRule(this)
    private val composeRule = createAndroidComposeRule<MainActivity>()

    /** Credentials must exist before MainActivity is launched by [composeRule]. */
    private val loginRule =
        object : TestRule {
            override fun apply(
                base: Statement,
                description: Description,
            ): Statement =
                object : Statement() {
                    override fun evaluate() {
                        assumeTrue("ncUrl instrumentation argument not set", !serverUrl.isNullOrBlank())
                        val context = InstrumentationRegistry.getInstrumentation().targetContext
                        CredentialStore(context).save(Credentials(serverUrl!!, args.getString("ncUser")!!, appPassword()))
                        base.evaluate()
                    }
                }
        }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(hiltRule).around(loginRule).around(composeRule)

    private fun appPassword(): String {
        val connection = URL("$serverUrl/ocs/v2.php/core/getapppassword").openConnection() as HttpURLConnection
        val basic = Base64.getEncoder().encodeToString("${args.getString("ncUser")}:${args.getString("ncPassword")}".toByteArray())
        connection.setRequestProperty("Authorization", "Basic $basic")
        connection.setRequestProperty("OCS-APIRequest", "true")
        connection.setRequestProperty("Accept", "application/json")
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        return JSONObject(body).getJSONObject("ocs").getJSONObject("data").getString("apppassword")
    }

    private fun openTaskType(name: String) {
        composeRule.onNodeWithContentDescription("Open menu").performClick()
        composeRule.waitUntilExactlyOneExists(hasText(name), TIMEOUT)
        // The menu is grouped by category and scrolls: bring the item into view first.
        composeRule.onNodeWithText(name).performScrollTo().performClick()
    }

    @Test
    fun chatWithAi() {
        // Chat with AI is the start screen, like in the web UI.
        composeRule.waitUntilExactlyOneExists(hasTestTag("chat-input"), TIMEOUT)
        composeRule.onNodeWithTag("chat-input").performTextInput("Hello from Android")
        composeRule.onNodeWithTag("chat-send").performClick()
        // The fake chat provider (NC 33+) echoes the input in a Markdown list.
        // The bubble (long-press target) merges its text, so match on the bubble itself.
        composeRule.waitUntilAtLeastOneExists(
            hasTestTag("message-assistant") and hasText("Hello from Android", substring = true),
            TIMEOUT,
        )
    }

    @Test
    fun runTextTask() {
        composeRule.waitUntilExactlyOneExists(hasTestTag("chat-input"), TIMEOUT)
        openTaskType("Generate text")
        composeRule.waitUntilExactlyOneExists(hasTestTag("field-input"), TIMEOUT)
        composeRule.onNode(textFieldIn("field-input")).performTextInput("A poem about clouds")
        composeRule.onNodeWithTag("run-task").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("task-output"), TIMEOUT)
        composeRule.waitUntilAtLeastOneExists(hasText("A poem about clouds", substring = true), TIMEOUT)
    }

    @Test
    fun generateImage() {
        composeRule.waitUntilExactlyOneExists(hasTestTag("chat-input"), TIMEOUT)
        openTaskType("Generate image")
        composeRule.waitUntilExactlyOneExists(hasTestTag("field-input"), TIMEOUT)
        composeRule.onNode(textFieldIn("field-input")).performTextInput("A cat")
        composeRule.onNode(textFieldIn("field-numberOfImages")).performTextInput("1")
        composeRule.onNodeWithTag("run-task").performClick()
        composeRule.waitUntilAtLeastOneExists(
            androidx.compose.ui.test
                .hasContentDescription("Generated image"),
            TIMEOUT,
        )
    }

    private fun textFieldIn(tag: String) = hasSetTextAction() and hasAnyAncestor(hasTestTag(tag))

    private companion object {
        const val TIMEOUT = 30_000L
    }
}
