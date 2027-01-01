package com.zeitlerit.ncassistant.baselineprofile

import android.util.Base64
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

const val APP_ID = "com.zeitlerit.ncassistant"
private const val TIMEOUT_MILLIS = 30_000L
private const val MAX_TEXT_LENGTH = 80

/**
 * An account on the test server (docker/), from the same instrumentation
 * arguments as the app's EndToEndTest: ncUrl, ncUser, ncPassword.
 */
class TestAccount private constructor(
    private val server: String,
    private val user: String,
    private val appPassword: String,
) {
    fun signIn(scope: MacrobenchmarkScope) = scope.login("--es server $server --es user $user --es password $appPassword")

    companion object {
        fun create(): TestAccount {
            val args = InstrumentationRegistry.getArguments()

            fun required(name: String) = requireNotNull(args.getString(name)) { "Instrumentation argument $name is missing" }
            val server = required("ncUrl")
            val user = required("ncUser")
            return TestAccount(server, user, appPassword(server, user, required("ncPassword")))
        }

        private fun appPassword(
            server: String,
            user: String,
            password: String,
        ): String {
            val connection = URL("$server/ocs/v2.php/core/getapppassword").openConnection() as HttpURLConnection
            val basic = Base64.encodeToString("$user:$password".toByteArray(), Base64.NO_WRAP)
            connection.setRequestProperty("Authorization", "Basic $basic")
            connection.setRequestProperty("OCS-APIRequest", "true")
            connection.setRequestProperty("Accept", "application/json")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(body).getJSONObject("ocs").getJSONObject("data").getString("apppassword")
        }
    }
}

fun MacrobenchmarkScope.signOut() = login("")

/** Sends BenchmarkLoginReceiver (app/src/benchmark) its instructions; takes effect at the next start. */
private fun MacrobenchmarkScope.login(extras: String) {
    val result = device.executeShellCommand("am broadcast --include-stopped-packages -n $APP_ID/.BenchmarkLoginReceiver $extras")
    check("Broadcast completed" in result) { result }
    killProcess()
}

fun MacrobenchmarkScope.waitFor(selector: BySelector): UiObject2 =
    checkNotNull(device.wait(Until.findObject(selector), TIMEOUT_MILLIS)) {
        "Not found: $selector. ${visibleTexts()}"
    }

/** What is on the screen, to understand a failure in CI. */
fun MacrobenchmarkScope.visibleTexts(): String {
    val hierarchy = ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
    val texts = Regex("""(?:text|content-desc)="([^"]+)"""").findAll(hierarchy).map { it.groupValues[1].take(MAX_TEXT_LENGTH) }
    return "On screen: ${texts.toList()}"
}

val openMenu: BySelector = By.desc("Open menu")
val textInput: BySelector = By.clazz("android.widget.EditText")
