package com.zeitlerit.ncassistant.fakes

import com.zeitlerit.ncassistant.data.auth.CredentialStorage
import com.zeitlerit.ncassistant.data.auth.Credentials
import com.zeitlerit.ncassistant.data.auth.StoredAccounts

class FakeCredentialStore : CredentialStorage {
    private var stored = StoredAccounts()

    override fun save(credentials: Credentials) {
        stored = stored.with(credentials)
    }

    override fun load(): Credentials? = stored.active

    override fun clear() {
        stored = stored.withoutActive()
    }

    override fun accounts(): List<Credentials> = stored.accounts

    override fun select(accountId: String) {
        if (stored.accounts.any { it.accountId == accountId }) stored = stored.copy(activeId = accountId)
    }
}
