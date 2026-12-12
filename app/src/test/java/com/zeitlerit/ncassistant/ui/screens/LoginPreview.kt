package com.zeitlerit.ncassistant.ui.screens

import com.zeitlerit.ncassistant.TestServer
import com.zeitlerit.ncassistant.data.auth.AuthRepository
import com.zeitlerit.ncassistant.data.repository.CapabilitiesRepository
import com.zeitlerit.ncassistant.fakes.FakeCredentialStore
import com.zeitlerit.ncassistant.fakes.FakeSsoAccountManager
import com.zeitlerit.ncassistant.fakes.FakeSsoLoginManager
import com.zeitlerit.ncassistant.ui.login.LoginViewModel

object LoginPreview {
    fun viewModel(): LoginViewModel =
        LoginViewModel(
            AuthRepository(FakeCredentialStore(), FakeSsoAccountManager()),
            CapabilitiesRepository(TestServer().api),
            FakeSsoLoginManager().apply { filesAppInstalled = true },
            androidx.lifecycle.SavedStateHandle(),
        )
}
