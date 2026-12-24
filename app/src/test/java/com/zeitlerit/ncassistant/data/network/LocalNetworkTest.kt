package com.zeitlerit.ncassistant.data.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkTest {
    @Test
    fun `private, loopback, link-local and CGNAT IPv4 addresses are local`() {
        listOf("10.0.2.2", "127.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.1.10", "169.254.3.4", "100.64.0.1", "100.127.1.1")
            .forEach { assertTrue(it, isLocalNetworkHost(it)) }
    }

    @Test
    fun `public IPv4 addresses are not local`() {
        listOf("8.8.8.8", "172.32.0.1", "172.15.0.1", "192.169.0.1", "100.128.0.1", "11.0.0.1", "300.1.1.1")
            .forEach { assertFalse(it, isLocalNetworkHost(it)) }
    }

    @Test
    fun `local IPv6 literals are local, global ones are not`() {
        listOf("::1", "[::1]", "fe80::1", "fd12:3456::1", "fc00::1").forEach { assertTrue(it, isLocalNetworkHost(it)) }
        listOf("2001:db8::1", "2a00:1450::200e").forEach { assertFalse(it, isLocalNetworkHost(it)) }
    }

    @Test
    fun `single-label names and local-only domains are local`() {
        listOf("localhost", "nextcloud", "cloud.local", "nas.lan", "box.home.arpa", "nc.internal", "CLOUD.LOCAL.")
            .forEach { assertTrue(it, isLocalNetworkHost(it)) }
        listOf("cloud.example.com", "nextcloud.com", "local.example.com", "lan.io").forEach { assertFalse(it, isLocalNetworkHost(it)) }
    }

    @Test
    fun `only http to a possibly public host counts as unencrypted public`() {
        assertTrue(isUnencryptedPublicUrl("http://cloud.example.com"))
        assertTrue(isUnencryptedPublicUrl("http://203.0.113.5:8080/nextcloud"))
        assertFalse(isUnencryptedPublicUrl("https://cloud.example.com"))
        assertFalse(isUnencryptedPublicUrl("http://192.168.1.10"))
        assertFalse(isUnencryptedPublicUrl("http://10.0.2.2:18081"))
        assertFalse(isUnencryptedPublicUrl("http://nextcloud.local"))
        assertFalse(isUnencryptedPublicUrl("not a url"))
    }
}
