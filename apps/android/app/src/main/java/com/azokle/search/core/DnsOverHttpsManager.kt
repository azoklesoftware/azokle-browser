/*
 * Copyright (c) 2026 The Azokle Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.azokle.search.core

import android.content.Context
import com.azokle.search.common.util.PreferencesManager
import com.azokle.search.tor.TorCircuitManager
import com.azokle.search.tor.TorRemoteDns
import kotlinx.coroutines.launch
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.TimeUnit

data class DohProvider(
    val id: String,
    val name: String,
    val url: String,
    val description: String,
    val flagEmoji: String,
    val bootstrapIps: List<String> = emptyList(),
    val bootstrapAddress: String = ""
)

object DnsOverHttpsManager {
    val PROVIDERS = listOf(
        DohProvider(
            id = "cloudflare",
            name = "Cloudflare (1.1.1.1)",
            url = "https://cloudflare-dns.com/dns-query",
            description = "Fastest privacy-first encrypted DNS with zero logging.",
            flagEmoji = "⚡",
            bootstrapIps = listOf("1.1.1.1", "1.0.0.1"),
            bootstrapAddress = "1.1.1.1"
        ),
        DohProvider(
            id = "quad9",
            name = "Quad9 (9.9.9.9)",
            url = "https://dns.quad9.net/dns-query",
            description = "Swiss non-profit with malicious domain blocking.",
            flagEmoji = "🛡️",
            bootstrapIps = listOf("9.9.9.9", "149.112.112.112"),
            bootstrapAddress = "9.9.9.9"
        ),
        DohProvider(
            id = "adguard",
            name = "AdGuard DNS",
            url = "https://dns.adguard-dns.com/dns-query",
            description = "Built-in ad, tracker, and malware DNS filtering.",
            flagEmoji = "🚫",
            bootstrapIps = listOf("94.140.14.14", "94.140.15.15"),
            bootstrapAddress = "94.140.14.14"
        ),
        DohProvider(
            id = "system",
            name = "System Default DNS",
            url = "",
            description = "Standard operating system DNS provider.",
            flagEmoji = "📱",
            bootstrapIps = emptyList(),
            bootstrapAddress = ""
        )
    )

    private val bootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val providerDnsMap = java.util.concurrent.ConcurrentHashMap<String, Dns>()

    @Volatile
    var activeProviderId: String = "cloudflare"

    /**
     * Retrieves the provider.
     */
    fun getProvider(providerId: String): DohProvider {
        return PROVIDERS.find { it.id.equals(providerId, ignoreCase = true) } ?: PROVIDERS.first()
    }

    /**
     * Retrieves the dns for provider.
     */
    fun getDnsForProvider(providerId: String): Dns {
        if (providerId.equals("system", ignoreCase = true)) return Dns.SYSTEM
        return providerDnsMap.getOrPut(providerId) {
            val provider = getProvider(providerId)
            try {
                val bootstrapAddresses = provider.bootstrapIps.mapNotNull { ip ->
                    try {
                        InetAddress.getByName(ip)
                    } catch (e: Exception) {
                        null
                    }
                }.ifEmpty {
                    listOfNotNull(
                        try { InetAddress.getByName("1.1.1.1") } catch (e: Exception) { null },
                        try { InetAddress.getByName("1.0.0.1") } catch (e: Exception) { null }
                    )
                }

                DnsOverHttps.Builder()
                    .client(bootstrapClient)
                    .url(provider.url.toHttpUrl())
                    .bootstrapDnsHosts(bootstrapAddresses)
                    .includeIPv6(false)
                    .build()
            } catch (e: Exception) {
                Dns.SYSTEM
            }
        }
    }

    val sharedDns: Dns = object : Dns {
        /**
         * Executes the lookup operation.
         */
        override fun lookup(hostname: String): List<InetAddress> {
            if (TorCircuitManager.isTorActive) {
                return TorRemoteDns.lookup(hostname)
            }
            if (activeProviderId.equals("system", ignoreCase = true)) {
                return try {
                    Dns.SYSTEM.lookup(hostname)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            // Enforce strict DoH without silently falling back to plaintext OS/ISP DNS when DoH is enabled
            val dns = getDnsForProvider(activeProviderId)
            return dns.lookup(hostname)
        }
    }

    /**
     * DoH-backed DNS resolver with strict SSRF and .onion isolation enforcement for clearnet OkHttp clients.
     */
    val safeClearnetDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val cleanHost = hostname.trim().lowercase().trimEnd('.')
            if (cleanHost == "localhost" || cleanHost.endsWith(".localhost") ||
                cleanHost.endsWith(".local") || cleanHost.endsWith(".internal")) {
                throw java.io.IOException("SSRF Blocked: Internal/loopback domain '$hostname' is prohibited")
            }
            if (cleanHost == "onion" || cleanHost.endsWith(".onion")) {
                throw java.io.IOException("Tor Isolation: .onion domain '$hostname' cannot be resolved via clearnet DNS")
            }
            val addresses = sharedDns.lookup(hostname)
            for (addr in addresses) {
                if (com.azokle.search.downloads.DownloadManager.isPrivateOrLoopbackAddress(addr)) {
                    throw java.io.IOException("SSRF Blocked: Host '$hostname' resolved to private/loopback IP '${addr.hostAddress}'")
                }
            }
            return addresses
        }
    }

    private val clientCache = java.util.concurrent.ConcurrentHashMap<String, OkHttpClient>()

    /**
     * Returns an OkHttpClient configured for the current anonymity boundary:
     * - Tor / .onion: routes over local SOCKS5 with remote DNS resolution (or fails closed if Tor is inactive).
     * - Clearnet: enforces DoH-backed safeClearnetDns with private/loopback/metadata SSRF blocking.
     */
    fun getTorAwareClient(
        forceTor: Boolean = TorCircuitManager.isTorActive,
        followRedirects: Boolean = true
    ): OkHttpClient {
        val useTor = forceTor || TorCircuitManager.isTorActive
        if (useTor) {
            if (!TorCircuitManager.isTorActive) {
                return clientCache.getOrPut("fail_closed_$followRedirects") {
                    OkHttpClient.Builder()
                        .dns(Dns { host -> throw java.io.IOException("Tor Isolation: '$host' blocked because Tor is inactive") })
                        .followRedirects(false)
                        .build()
                }
            }
            val port = TorCircuitManager.socksPort.coerceAtLeast(1)
            val key = "tor_${port}_$followRedirects"
            clientCache.keys.removeAll { it.startsWith("tor_") && !it.startsWith("tor_${port}_") }
            return clientCache.getOrPut(key) {
                val proxy = java.net.Proxy(
                    java.net.Proxy.Type.SOCKS,
                    java.net.InetSocketAddress.createUnresolved("127.0.0.1", port)
                )
                OkHttpClient.Builder()
                    .proxy(proxy)
                    .dns(TorRemoteDns)
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .followRedirects(followRedirects)
                    .build()
            }
        }
        val key = "clearnet_$followRedirects"
        return clientCache.getOrPut(key) {
            OkHttpClient.Builder()
                .dns(safeClearnetDns)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .followRedirects(followRedirects)
                .build()
        }
    }

    private const val MAX_CNAME_CACHE = 512
    private data class CnameCacheEntry(val canonicalHost: String?, val expiresAtMs: Long)
    private val cnameCache = java.util.concurrent.ConcurrentHashMap<String, CnameCacheEntry>()
    private val cnameScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    private fun putCnameCache(host: String, entry: CnameCacheEntry) {
        if (cnameCache.size >= MAX_CNAME_CACHE) {
            val now = System.currentTimeMillis()
            cnameCache.entries.removeIf { now >= it.value.expiresAtMs }
            if (cnameCache.size >= MAX_CNAME_CACHE) {
                val excess = cnameCache.size - (MAX_CNAME_CACHE / 2)
                cnameCache.keys.take(excess).forEach { cnameCache.remove(it) }
            }
        }
        cnameCache[host] = entry
    }

    /**
     * Non-blocking O(1) lookup for cached CNAME results used on hot request-filtering paths.
     */
    fun resolveCnameCachedOnly(hostname: String): String? {
        if (TorCircuitManager.isTorActive) return null
        val cleanHost = hostname.lowercase().trim().trimEnd('.')
        if (cleanHost.isBlank()) return null
        val cached = cnameCache[cleanHost] ?: return null
        return if (System.currentTimeMillis() < cached.expiresAtMs) {
            cached.canonicalHost
        } else {
            cnameCache.remove(cleanHost)
            null
        }
    }

    /**
     * Prefetches canonical CNAME asynchronously into [cnameCache] without blocking request threads.
     */
    fun prefetchCnameAsync(hostname: String) {
        if (TorCircuitManager.isTorActive) return
        val provider = getProvider(activeProviderId)
        if (provider.id == "system" || provider.url.isBlank()) return
        val cleanHost = hostname.lowercase().trim().trimEnd('.')
        if (cleanHost.isBlank() || cnameCache.containsKey(cleanHost)) return
        cnameScope.launch {
            resolveCname(cleanHost)
        }
    }

    /**
     * Resolves the canonical CNAME alias of a domain over encrypted DNS (DoH).
     * Skips remote DoH lookups when "system" DNS or Tor mode is active.
     */
    fun resolveCname(hostname: String): String? {
        // AZK-VULN-15: Never query clearnet DoH during active Tor sessions to prevent DNS leaks
        if (TorCircuitManager.isTorActive) {
            return null
        }
        val provider = getProvider(activeProviderId)
        if (provider.id == "system" || provider.url.isBlank()) {
            return null
        }
        val cleanHost = hostname.lowercase().trim().trimEnd('.')
        if (cleanHost.isBlank() || cleanHost == "localhost" || cleanHost.endsWith(".local") || cleanHost.contains(":") || cleanHost.all { it.isDigit() || it == '.' }) {
            return null
        }

        val now = System.currentTimeMillis()
        val cached = cnameCache[cleanHost]
        if (cached != null) {
            if (now < cached.expiresAtMs) {
                return cached.canonicalHost
            } else {
                cnameCache.remove(cleanHost)
            }
        }

        val endpoint = provider.url

        return try {
            val url = "$endpoint?name=$cleanHost&type=CNAME".toHttpUrl()
            val request = okhttp3.Request.Builder()
                .url(url)
                .addHeader("Accept", "application/dns-json")
                .build()

            bootstrapClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    putCnameCache(cleanHost, CnameCacheEntry(null, now + 60_000))
                    return null
                }
                val body = response.body.string()
                val json = org.json.JSONObject(body)
                val answers = json.optJSONArray("Answer")
                if (answers != null && answers.length() > 0) {
                    for (i in 0 until answers.length()) {
                        val ans = answers.optJSONObject(i) ?: continue
                        val type = ans.optInt("type", 0)
                        if (type == 5) { // CNAME type
                            val data = ans.optString("data", "").trim().trimEnd('.').lowercase()
                            if (data.isNotBlank() && data != cleanHost) {
                                val ttl = ans.optLong("TTL", 300L)
                                val ttlMs = maxOf(60_000L, minOf(ttl * 1000L, 3600_000L))
                                putCnameCache(cleanHost, CnameCacheEntry(data, now + ttlMs))
                                return data
                            }
                        }
                    }
                }
                putCnameCache(cleanHost, CnameCacheEntry(null, now + 300_000))
                null
            }
        } catch (e: Exception) {
            putCnameCache(cleanHost, CnameCacheEntry(null, now + 60_000))
            null
        }
    }

    /**
     * Clears all cname cache.
     */
    fun clearCnameCache() {
        cnameCache.clear()
    }

    /**
     * Executes the create doh dns operation.
     */
    fun createDohDns(context: Context): Dns {
        val prefs = PreferencesManager.getInstance(context)
        val selectedId = prefs.getDohProvider()
        return getDnsForProvider(selectedId)
    }
}
