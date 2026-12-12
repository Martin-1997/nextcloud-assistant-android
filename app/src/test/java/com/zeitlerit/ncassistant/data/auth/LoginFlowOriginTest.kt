package com.zeitlerit.ncassistant.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginFlowOriginTest {
    @Test
    fun `same host and scheme is accepted, including sub-paths`() {
        assertTrue(isSameOriginNoDowngrade("https://cloud.example.com", "https://cloud.example.com/nc/login/v2/poll"))
        assertTrue(isSameOriginNoDowngrade("https://cloud.example.com/nc", "https://CLOUD.example.com/nc"))
    }

    @Test
    fun `https to http downgrade is rejected`() {
        assertFalse(isSameOriginNoDowngrade("https://cloud.example.com", "http://cloud.example.com/login/v2/poll"))
    }

    @Test
    fun `http to https upgrade is accepted`() {
        assertTrue(isSameOriginNoDowngrade("http://192.168.1.5", "https://192.168.1.5/login"))
    }

    @Test
    fun `other host, other port or non-http URL is rejected`() {
        assertFalse(isSameOriginNoDowngrade("https://cloud.example.com", "https://evil.example.org/poll"))
        assertFalse(isSameOriginNoDowngrade("https://cloud.example.com", "https://cloud.example.com:8443/poll"))
        assertFalse(isSameOriginNoDowngrade("https://cloud.example.com", "javascript:alert(1)"))
    }

    @Test
    fun `untrusted server URL from the poll result falls back to what the user entered`() {
        assertEquals("https://cloud.example.com", trustedServerUrl("https://cloud.example.com", "http://cloud.example.com"))
        assertEquals("https://cloud.example.com/nc", trustedServerUrl("https://cloud.example.com", "https://cloud.example.com/nc/"))
    }
}
