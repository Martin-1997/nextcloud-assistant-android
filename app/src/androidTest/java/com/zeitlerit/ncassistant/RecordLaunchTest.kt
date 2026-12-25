package com.zeitlerit.ncassistant

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zeitlerit.ncassistant.ui.launch.LaunchRequest
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [LaunchRequest] tells its own recording intents from those of other apps by the
 * activity-alias they were sent to. Checks that Android really passes that on, both
 * when the app starts and when it is already open.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class RecordLaunchTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun ActivityScenario<MainActivity>.receivedComponent(): String? {
        var name: String? = null
        onActivity { name = it.intent.component?.className }
        return name
    }

    @Test
    fun theAliasIsVisibleWhenTheAppStarts() {
        ActivityScenario.launch<MainActivity>(LaunchRequest.RecordSpeech.toIntent(context)).use {
            assertEquals(LaunchRequest.RECORD_ACTIVITY, it.receivedComponent())
        }
    }

    @Test
    fun theAliasIsVisibleWhenTheAppIsAlreadyOpen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertEquals(MainActivity::class.java.name, scenario.receivedComponent())
            lateinit var original: Intent
            scenario.onActivity { original = it.intent }

            context.startActivity(LaunchRequest.RecordSpeech.toIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

            val end = System.currentTimeMillis() + TIMEOUT
            while (scenario.receivedComponent() != LaunchRequest.RECORD_ACTIVITY && System.currentTimeMillis() < end) Thread.sleep(100)
            val received = scenario.receivedComponent()
            // ActivityScenario recognizes "its" activity by the intent, and could not close it otherwise.
            scenario.onActivity { it.intent = original }
            assertEquals(LaunchRequest.RECORD_ACTIVITY, received)
        }
    }

    private companion object {
        const val TIMEOUT = 10_000L
    }
}
