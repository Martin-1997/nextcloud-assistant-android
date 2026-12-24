package com.zeitlerit.ncassistant.data.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Whether [host] can only be on the user's own network: loopback, private and
 * link-local IP ranges (including CGNAT, used by Tailscale), single-label names
 * and local-only domains. Plain-http traffic to such a host does not cross the
 * internet. Never does a DNS lookup.
 */
fun isLocalNetworkHost(host: String): Boolean {
    val name = host.lowercase().trim('[', ']').trimEnd('.')
    return when {
        name.isEmpty() -> false
        ':' in name -> isLocalIpv6(name)
        IPV4.matches(name) -> isLocalIpv4(name.split('.').map(String::toInt))
        else -> '.' !in name || LOCAL_SUFFIXES.any { name == it || name.endsWith(".$it") }
    }
}

/** An http:// URL to a host that may be on the internet: the app password would travel unencrypted. */
fun isUnencryptedPublicUrl(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return !parsed.isHttps && !isLocalNetworkHost(parsed.host)
}

private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

private val LOCAL_SUFFIXES = listOf("localhost", "local", "lan", "home.arpa", "internal")

@Suppress("MagicNumber") // IP ranges
private fun isLocalIpv4(octets: List<Int>): Boolean {
    if (octets.any { it > 255 }) return false
    val (a, b) = octets
    return a == 10 ||
        a == 127 ||
        (a == 172 && b in 16..31) ||
        (a == 192 && b == 168) ||
        (a == 169 && b == 254) ||
        (a == 100 && b in 64..127)
}

@Suppress("MagicNumber") // IP ranges
private fun isLocalIpv6(literal: String): Boolean {
    // A literal (contains ':') is parsed without any lookup.
    val address = runCatching { InetAddress.getByName(literal) }.getOrNull() as? Inet6Address ?: return false
    val first = address.address[0].toInt() and 0xFF
    return address.isLoopbackAddress ||
        address.isLinkLocalAddress ||
        // Unique local addresses, fc00::/7
        (first and 0xFE) == 0xFC
}
