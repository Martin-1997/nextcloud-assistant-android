package com.zeitlerit.ncassistant.fakes

import com.zeitlerit.ncassistant.data.auth.CredentialStorage
import com.zeitlerit.ncassistant.data.auth.Credentials

class FakeCredentialStore : CredentialStorage {
    private var stored: Credentials? = null

    override fun save(credentials: Credentials) {
        stored = credentials
    }

    override fun load(): Credentials? = stored

    override fun clear() {
        stored = null
    }
}
