package com.zeitlerit.ncassistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zeitlerit.ncassistant.data.auth.CredentialStore
import com.zeitlerit.ncassistant.data.auth.Credentials

/**
 * Lets the baseline profile generator sign in, because Login Flow v2 needs a
 * browser. Stores what a completed login stores, or signs out without a server.
 * Not part of release builds.
 */
class BenchmarkLoginReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val store = CredentialStore(context)
        val server = intent.getStringExtra("server")
        if (server == null) {
            store.clear()
        } else {
            store.save(Credentials(server, intent.getStringExtra("user").orEmpty(), intent.getStringExtra("password").orEmpty()))
        }
    }
}
