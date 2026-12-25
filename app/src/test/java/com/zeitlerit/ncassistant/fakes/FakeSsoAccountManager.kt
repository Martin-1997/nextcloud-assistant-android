package com.zeitlerit.ncassistant.fakes

import com.zeitlerit.ncassistant.data.auth.SsoAccountManager

class FakeSsoAccountManager : SsoAccountManager {
    var cleared = false
        private set

    val removed = mutableListOf<String?>()

    override fun removeAccount(name: String?) {
        removed += name
    }

    var clearError: Throwable? = null

    override fun clearAccount() {
        clearError?.let { throw it }
        cleared = true
    }
}
