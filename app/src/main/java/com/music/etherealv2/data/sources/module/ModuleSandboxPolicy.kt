package com.music.etherealv2.data.sources.module

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException

internal object ModuleSandboxPolicy {

    const val MAX_RESPONSE_BYTES = 8L * 1024 * 1024
    const val MAX_MODULE_BYTES = 2L * 1024 * 1024
    const val MAX_REDIRECTS = 3
    const val MEMORY_LIMIT_BYTES = 64L * 1024 * 1024
    const val EVALUATION_TIMEOUT_MS = 60_000L

    fun ipLiteral(host: String): InetAddress? {
        val h = host.removePrefix("[").removeSuffix("]")
        val looksLiteral = ':' in h || IPV4_LITERAL.matches(h)
        if (!looksLiteral) return null
        return runCatching { InetAddress.getByName(h) }.getOrNull()
    }

    fun isPrivateAddress(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress) return true
        if (address.isSiteLocalAddress) return true
        val bytes = address.address
        return when (address) {
            is Inet4Address -> {
                val first = bytes[0].toInt() and 0xff
                val second = bytes[1].toInt() and 0xff

                (first == 100 && second in 64..127) || first == 0
            }

            is Inet6Address -> (bytes[0].toInt() and 0xfe) == 0xfc
            else -> false
        }
    }

    fun isLinkLocalAddress(address: InetAddress): Boolean = address.isLinkLocalAddress

    fun isLocalOrPrivateHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("[").removeSuffix("]")
        if (h == "localhost" || h.endsWith(".localhost")) return true
        return ipLiteral(h)?.let(::isPrivateAddress) ?: false
    }

    fun isLinkLocal(host: String): Boolean = ipLiteral(host)?.let(::isLinkLocalAddress) ?: false

    fun allowsDestination(targetUrl: String, fetchBase: String): Boolean {
        val target = targetUrl.toHttpUrlOrNull() ?: return false
        if (target.scheme != "http" && target.scheme != "https") return false
        if (target.host.isBlank()) return false
        if (isLinkLocal(target.host)) return false
        if (target.scheme == "http" && !isLocalOrPrivateHost(target.host)) return false
        if (!isLocalOrPrivateHost(target.host)) return true
        val base = fetchBase.toHttpUrlOrNull() ?: return false
        return target.host == base.host || isLocalOrPrivateHost(base.host)
    }

    fun headersForRedirect(
        fromUrl: String,
        toUrl: String,
        headers: Map<String, String>,
    ): Map<String, String> {
        val fromHost = fromUrl.toHttpUrlOrNull()?.host
        val toHost = toUrl.toHttpUrlOrNull()?.host
        if (fromHost != null && toHost != null && fromHost.equals(toHost, ignoreCase = true)) {
            return headers
        }
        return headers.filterKeys { it.equals("User-Agent", ignoreCase = true) }
    }

    fun baseAllowsPrivate(fetchBase: String): Boolean =
        fetchBase.toHttpUrlOrNull()?.host?.let(::isLocalOrPrivateHost) == true

    fun allowsModuleDownload(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.scheme == "https" || isLocalOrPrivateHost(parsed.host)
    }

    private val IPV4_LITERAL = Regex("""\d{1,3}(\.\d{1,3}){3}""")
}

internal class SandboxDns(
    private val allowPrivate: Boolean,
    private val system: Dns = Dns.SYSTEM,
) : Dns {

    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = system.lookup(hostname)
        if (addresses.any(ModuleSandboxPolicy::isLinkLocalAddress)) {
            throw UnknownHostException("Module network destination is not permitted")
        }
        if (allowPrivate || addresses.none(ModuleSandboxPolicy::isPrivateAddress)) return addresses
        throw UnknownHostException("Module network destination is not permitted")
    }
}
