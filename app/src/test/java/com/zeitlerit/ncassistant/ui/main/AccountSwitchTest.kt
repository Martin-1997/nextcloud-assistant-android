package com.zeitlerit.ncassistant.ui.main

import androidx.lifecycle.viewModelScope
import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.UnconfinedMainRule
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.data.repository.TaskRepository
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import com.zeitlerit.ncassistant.fakes.FakeSsoAccountManager
import com.zeitlerit.ncassistant.waitUntil
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class AccountSwitchTest {
    @get:Rule
    val main = UnconfinedMainRule()

    private val alice = Credentials("https://a.example.com", "alice", "pw")
    private val bob = Credentials("https://b.example.com", "bob", "pw")

    private val server = TestServer()
    private val store =
        FakeCredentialStore().apply {
            save(alice)
            save(bob)
        }
    private val auth = AuthRepository(store, FakeSsoAccountManager())
    private val viewModels = mutableListOf<MainViewModel>()

    private fun viewModel() =
        MainViewModel(TaskRepository(server.api), auth, CapabilitiesRepository(server.api), server.api).also { viewModels += it }

    @After
    fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        server.close()
    }

    @Test
    fun `the other accounts are offered and can be switched to`() =
        runBlocking {
            val vm = viewModel()
            assertEquals("https://b.example.com", vm.state.value.serverUrl)
            assertEquals(listOf(AccountItem("alice@https://a.example.com", "alice", "https://a.example.com")), vm.state.value.otherAccounts)

            var changed = false
            vm.switchAccount("alice@https://a.example.com") { changed = true }
            waitUntil { changed }

            assertEquals(alice, auth.currentCredentials())
            assertEquals(
                listOf("bob"),
                viewModel()
                    .state.value.otherAccounts
                    .map { it.username },
            )
        }

    @Test
    fun `signing out continues with the remaining account`() =
        runBlocking {
            var done = false
            viewModel().signOut { done = true }
            waitUntil { done }
            assertEquals(alice, auth.currentCredentials())

            done = false
            viewModel().signOut { done = true }
            waitUntil { done }
            assertNull(auth.currentCredentials())
        }
}
