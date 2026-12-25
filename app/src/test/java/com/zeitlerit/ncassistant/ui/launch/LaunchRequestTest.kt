package com.zeitlerit.ncassistant.ui.launch

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeitlerit.ncassistant.MainActivity
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.UnconfinedMainRule
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.domain.TaskType
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import com.zeitlerit.ncassistant.fakes.FakeSsoAccountManager
import com.zeitlerit.ncassistant.ui.common.UiText
import com.zeitlerit.ncassistant.ui.main.MainViewModel
import com.zeitlerit.ncassistant.waitUntil
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LaunchRequestTest {
    @get:Rule
    val main = UnconfinedMainRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = TestServer()
    private var viewModel: MainViewModel? = null

    @After
    fun tearDown() {
        viewModel?.viewModelScope?.cancel()
        server.close()
    }

    private fun loadedViewModel(): MainViewModel =
        runBlocking {
            server.always("GET /ocs/v2.php/apps/assistant/api/v1/task-types", TestServer.fixture("task_types.json"))
            MainViewModel(
                TaskRepository(server.api),
                AuthRepository(FakeCredentialStore(), FakeSsoAccountManager()),
                CapabilitiesRepository(server.api),
                server.api,
            ).also { vm ->
                viewModel = vm
                waitUntil { !vm.state.value.loading }
            }
        }

    @Test
    fun `a request survives the intent and the saved state`() {
        listOf(LaunchRequest("core:audio2text"), LaunchRequest(TaskType.CHAT_TASK_TYPE_ID, newConversation = true)).forEach {
            assertEquals(it, LaunchRequest.fromIntent(it.toIntent(context)))
            assertEquals(it, LaunchRequest.fromBundle(it.toBundle()))
        }
    }

    @Test
    fun `only the internal entry point can start a recording`() {
        val intent = LaunchRequest.RecordSpeech.toIntent(context)
        assertEquals(LaunchRequest.RecordSpeech, LaunchRequest.fromIntent(intent))
        val alias = context.packageManager.getActivityInfo(intent.component!!, 0)
        assertFalse(alias.exported)
        assertEquals(MainActivity::class.java.name, alias.targetActivity)

        // The same request sent to the exported activity, as another app could do.
        intent.setClass(context, MainActivity::class.java)
        assertEquals(LaunchRequest("core:audio2text"), LaunchRequest.fromIntent(intent))
        // Nor does it survive in the saved state.
        assertEquals(LaunchRequest("core:audio2text"), LaunchRequest.fromBundle(LaunchRequest.RecordSpeech.toBundle()))
    }

    @Test
    fun `other intents and a relaunch from the recent apps are ignored`() {
        val request = LaunchRequest("core:audio2text")
        assertNull(LaunchRequest.fromIntent(null))
        assertNull(LaunchRequest.fromIntent(Intent(Intent.ACTION_MAIN)))
        assertNull(LaunchRequest.fromIntent(Intent(LaunchRequest.ACTION_OPEN_TASK_TYPE)))
        assertNull(LaunchRequest.fromIntent(request.toIntent(context).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }

    @Test
    fun `the fixed shortcut opens a new conversation in this build`() {
        val parser = context.resources.getXml(R.xml.shortcuts)
        while (parser.next() != XmlPullParser.START_TAG || parser.name != "intent") Unit
        // Unlike Intent(context, …), the XML needs the package name of each build type.
        assertEquals(context.packageName, parser.getAttributeValue(ANDROID, "targetPackage"))
        assertEquals(MainActivity::class.java.name, parser.getAttributeValue(ANDROID, "targetClass"))

        val intent = Intent.parseIntent(context.resources, parser, parser)

        assertEquals(LaunchRequest(TaskType.CHAT_TASK_TYPE_ID, newConversation = true), LaunchRequest.fromIntent(intent))
    }

    @Test
    fun `the requested task type is selected`() {
        val vm = loadedViewModel()

        vm.onLaunch(LaunchRequest("core:audio2text"))
        assertEquals("core:audio2text", vm.state.value.selectedTypeId)
        assertFalse(vm.state.value.newConversation)

        vm.onLaunch(LaunchRequest(TaskType.CHAT_TASK_TYPE_ID, newConversation = true))
        assertTrue(
            vm.state.value.selectedType!!
                .isChat,
        )
        assertTrue(vm.state.value.newConversation)
        vm.consumeNewConversation()
        assertFalse(vm.state.value.newConversation)
    }

    @Test
    fun `a task type the server no longer has is reported`() {
        val vm = loadedViewModel()
        val before = vm.state.value.selectedTypeId

        vm.onLaunch(LaunchRequest("gone"))

        assertEquals(before, vm.state.value.selectedTypeId)
        assertEquals(UiText.Res(R.string.task_type_unavailable), vm.state.value.shareError)
    }

    @Test
    fun `the most used task types become shortcuts until sign-out`() =
        runBlocking {
            val manager = context.getSystemService(ShortcutManager::class.java)
            val shortcuts = LauncherTaskShortcuts(context)

            fun shown() = manager.dynamicShortcuts.sortedBy { it.rank }.map { it.shortLabel.toString() }

            listOf("a", "b", "b", "c", "c", "c", "d", "d", "d", "d").forEach { shortcuts.onTaskRun(type(it)) }
            shortcuts.onTaskRun(type(TaskType.CHAT_TASK_TYPE_ID))
            assertEquals(listOf("Task d", "Task c", "Task b"), shown())
            val intent = manager.dynamicShortcuts.minBy { it.rank }.intent
            assertEquals(LaunchRequest("d"), LaunchRequest.fromIntent(intent))

            AuthRepository(FakeCredentialStore(), FakeSsoAccountManager(), taskShortcuts = shortcuts).signOut()
            assertEquals(emptyList<String>(), shown())
            shortcuts.onTaskRun(type("a"))
            assertEquals(listOf("Task a"), shown())
        }

    private fun type(id: String) =
        TaskType(
            id = id,
            name = "Task $id",
            description = "",
            priority = 1,
            inputs = emptyList(),
            optionalInputs = emptyList(),
            outputs = emptyList(),
            optionalOutputs = emptyList(),
        )

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
