package com.zeitlerit.ncassistant.ui.main

import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeitlerit.ncassistant.R
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.TestServer.Companion.ocs
import com.zeitlerit.ncassistant.UnconfinedMainRule
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import com.zeitlerit.ncassistant.fakes.FakeSsoAccountManager
import com.zeitlerit.ncassistant.ui.common.UiText
import com.zeitlerit.ncassistant.ui.share.SharedContent
import com.zeitlerit.ncassistant.waitUntil
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Runs on Robolectric because shared files are [Uri]s. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MainViewModelTest {
    @get:Rule
    val main = UnconfinedMainRule()

    private val server = TestServer()
    private val credentialStore = FakeCredentialStore()
    private val ssoAccountManager = FakeSsoAccountManager()
    private val capabilities = CapabilitiesRepository(server.api)
    private val viewModels = mutableListOf<MainViewModel>()

    private val file = Uri.parse("content://files/shared")

    @Before
    fun setUp() {
        credentialStore.save(Credentials("https://cloud.example.com", "alice", "app-password"))
        server.always("GET $USER", ocs("""{"id":"alice","displayname":"Alice"}"""))
        server.always("GET $CAPABILITIES", TestServer.fixture("capabilities.json"))
    }

    @After
    fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        server.close()
    }

    private fun viewModel() =
        MainViewModel(TaskRepository(server.api), AuthRepository(credentialStore, ssoAccountManager), capabilities, server.api)
            .also { viewModels += it }

    /** A view model that has loaded the task types of the fixture (chat is selected). */
    private suspend fun loadedViewModel(): MainViewModel {
        server.always("GET $TASK_TYPES", TestServer.fixture("task_types.json"))
        return viewModel().also { vm -> waitUntil { !vm.state.value.loading } }
    }

    @Test
    fun `starts with chat and shows the account`() =
        runBlocking {
            val vm = loadedViewModel()
            waitUntil { vm.state.value.userDisplayName != null }

            assertTrue(
                vm.state.value.selectedType!!
                    .isChat,
            )
            assertEquals("Alice", vm.state.value.userDisplayName)
            assertEquals("https://cloud.example.com", vm.state.value.serverUrl)
            assertNull(vm.state.value.error)
        }

    @Test
    fun `without chat the first type is selected`() =
        runBlocking {
            server.always("GET $TASK_TYPES", ocs("""{"types":[${type("b", 20)},${type("a", 10)}]}"""))
            val vm = viewModel()
            waitUntil { !vm.state.value.loading }

            assertEquals("a", vm.state.value.selectedTypeId)
        }

    @Test
    fun `a refresh keeps the selection while the type still exists`() =
        runBlocking {
            server.enqueue("GET $TASK_TYPES", ocs("""{"types":[${type("a", 10)},${type("b", 20)}]}"""))
            server.enqueue("GET $TASK_TYPES", ocs("""{"types":[${type("a", 10)},${type("b", 20)}]}"""))
            server.enqueue("GET $TASK_TYPES", ocs("""{"types":[${type("a", 10)}]}"""))
            val vm = viewModel()
            waitUntil { !vm.state.value.loading }
            vm.select("b")

            vm.refresh()
            waitUntil { !vm.state.value.loading }
            assertEquals("b", vm.state.value.selectedTypeId)

            vm.refresh()
            waitUntil { !vm.state.value.loading }
            assertEquals("a", vm.state.value.selectedTypeId)
        }

    @Test
    fun `a failed load shows an error and a retry recovers`() =
        runBlocking {
            server.enqueue("GET $TASK_TYPES", """{"error":"maintenance"}""", code = 503)
            val vm = viewModel()
            waitUntil { !vm.state.value.loading }
            assertEquals("maintenance", vm.state.value.error)

            server.always("GET $TASK_TYPES", TestServer.fixture("task_types.json"))
            vm.refresh()
            waitUntil {
                vm.state.value.taskTypes
                    .isNotEmpty()
            }
            assertNull(vm.state.value.error)
        }

    @Test
    fun `shared text leaves chat for a text task and is consumed once`() =
        runBlocking {
            val vm = loadedViewModel()

            vm.onShared(SharedContent(text = "Hello"))

            assertEquals("core:text2text:summary", vm.state.value.selectedTypeId)
            assertEquals(
                "Hello",
                vm.state.value.shared
                    ?.text,
            )
            vm.consumeShared()
            assertNull(vm.state.value.shared)
        }

    @Test
    fun `shared text stays in the selected text task`() =
        runBlocking {
            val vm = loadedViewModel()
            vm.select("core:text2text:translate")

            vm.onShared(SharedContent(text = "Hello"))

            assertEquals("core:text2text:translate", vm.state.value.selectedTypeId)
        }

    @Test
    fun `a shared recording opens speech-to-text`() =
        runBlocking {
            val vm = loadedViewModel()

            vm.onShared(SharedContent(files = listOf(file), mimeType = "audio/mp4"))

            assertEquals("core:audio2text", vm.state.value.selectedTypeId)
            assertEquals(
                listOf(file),
                vm.state.value.shared
                    ?.files,
            )
        }

    @Test
    fun `a file no task can use is reported and leaves the selection alone`() =
        runBlocking {
            val vm = loadedViewModel()
            val before = vm.state.value.selectedTypeId

            vm.onShared(SharedContent(files = listOf(file), mimeType = "application/zip"))

            assertEquals(UiText.Res(R.string.share_unsupported_file), vm.state.value.shareError)
            assertNull(vm.state.value.shared)
            assertEquals(before, vm.state.value.selectedTypeId)
            vm.consumeShareError()
            assertNull(vm.state.value.shareError)
        }

    @Test
    fun `text shared together with an unusable file is still processed`() =
        runBlocking {
            val vm = loadedViewModel()

            vm.onShared(SharedContent(text = "Hello", files = listOf(file), mimeType = "application/zip"))

            assertEquals(SharedContent(text = "Hello", mimeType = "application/zip"), vm.state.value.shared)
            assertEquals(UiText.Res(R.string.share_unsupported_file), vm.state.value.shareError)
        }

    @Test
    fun `signing out clears the account and the server's theming`() =
        runBlocking {
            val vm = loadedViewModel()
            waitUntil { capabilities.colors.value != null }
            assertNotNull(vm.serverInfo.value)
            var done = false

            vm.signOut { done = true }

            assertTrue(done)
            assertNull(credentialStore.load())
            assertTrue(ssoAccountManager.cleared)
            assertNull(capabilities.colors.value)
            assertNull(vm.serverInfo.value)
            assertFalse(vm.state.value.loading)
        }

    private fun type(
        id: String,
        priority: Int,
    ) = """{"id":"$id","name":"$id","priority":$priority}"""

    private companion object {
        const val OCS = "/ocs/v2.php"
        const val TASK_TYPES = "$OCS/apps/assistant/api/v1/task-types"
        const val USER = "$OCS/cloud/user"
        const val CAPABILITIES = "$OCS/cloud/capabilities"
    }
}
