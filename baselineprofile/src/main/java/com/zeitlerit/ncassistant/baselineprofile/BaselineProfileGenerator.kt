package com.zeitlerit.ncassistant.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records which code the app runs in its main journeys, so that it is compiled
 * at install time. Run by .github/workflows/baseline-profile.yml, or against the
 * local test server (see README).
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    private lateinit var account: TestAccount

    @Before
    fun createAccount() {
        account = TestAccount.create()
    }

    /** Also becomes the startup profile, which decides the order of the code in the dex files. */
    @Test
    fun startup() =
        rule.collect(APP_ID, includeInStartupProfile = true) {
            account.signIn(this)
            startActivityAndWait()
            waitFor(textInput)
        }

    @Test
    fun journeys() =
        rule.collect(APP_ID) {
            signOut()
            startActivityAndWait()
            waitFor(By.text("Log in"))

            account.signIn(this)
            startActivityAndWait()
            chat()
            runTask()
        }

    private fun MacrobenchmarkScope.chat() {
        // The fake chat provider echoes the message as Markdown: long enough to scroll.
        waitFor(textInput).text = (1..LINES).joinToString("\n") { "Line $it of a message" }
        waitFor(By.desc("Send").enabled(true)).click()
        // "Send" is back, but disabled because the input is empty again, once the answer is complete.
        waitFor(By.desc("Send").enabled(false))
        device.wait(Until.gone(By.desc("Stop generating")), ANSWER_TIMEOUT_MILLIS)
        repeat(2) {
            scroll(Direction.UP)
            scroll(Direction.DOWN)
        }
    }

    private fun MacrobenchmarkScope.runTask() {
        waitFor(openMenu).click()
        waitFor(By.text("Generate text")).click()
        waitFor(By.text("Run"))
        scroll(Direction.DOWN)
        scroll(Direction.UP)
    }

    private fun MacrobenchmarkScope.scroll(direction: Direction) {
        val list = device.findObject(By.scrollable(true)) ?: return
        // Stay clear of the edges, where swipes are system gestures.
        list.setGestureMargin(device.displayWidth / GESTURE_MARGIN_FRACTION)
        list.fling(direction)
        device.waitForIdle()
    }

    private companion object {
        const val LINES = 40
        const val ANSWER_TIMEOUT_MILLIS = 60_000L
        const val GESTURE_MARGIN_FRACTION = 5
    }
}
