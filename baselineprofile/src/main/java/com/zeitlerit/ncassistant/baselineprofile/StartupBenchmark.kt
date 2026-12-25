package com.zeitlerit.ncassistant.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Cold start of the signed-in app, without and with the baseline profile. */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun withoutProfile() = coldStart(CompilationMode.None())

    @Test
    fun withBaselineProfile() = coldStart(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun coldStart(compilationMode: CompilationMode) {
        val account = TestAccount.create()
        var signedIn = false
        rule.measureRepeated(
            packageName = APP_ID,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.COLD,
            iterations = ITERATIONS,
            setupBlock = {
                if (!signedIn) account.signIn(this)
                signedIn = true
            },
        ) {
            startActivityAndWait()
            waitFor(textInput)
        }
    }

    private companion object {
        const val ITERATIONS = 10
    }
}
