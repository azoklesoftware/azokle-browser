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

package com.azokle.search.navigation

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Interface contract for HTTPS Upgrade Engine.
 */
interface IHttpsUpgrader {
    /**
     * Executes the should upgrade operation.
     */
    fun shouldUpgrade(rawUrl: String): Boolean
    /**
     * Executes the upgrade operation.
     */
    fun upgrade(rawUrl: String): String
    /**
     * Executes the record upgrade failure operation.
     */
    fun recordUpgradeFailure(host: String)
    /**
     * Executes the add exception operation.
     */
    fun addException(host: String)
    /**
     * Removes the specified exception.
     */
    fun removeException(host: String)
    /**
     * Checks whether exception.
     */
    fun isException(host: String): Boolean
}

/**
 * Sovereign HTTPS Pre-Flight Upgrader.
 * Inspired by DuckDuckGo's `httpsupgrade` architecture:
 * Upgrades unencrypted `http://` navigations to encrypted `https://` prior to issuing
 * network packets over the wire, protecting user search queries, credentials, and browsing
 * traffic from cleartext interception and ISP manipulation.
 *
 * Includes automatic local network detection and failure fallback to prevent breakage.
 */
object HttpsUpgrader : IHttpsUpgrader {

    private const val MAX_FAILED_HOSTS = 500
    private val userExceptions = ConcurrentHashMap.newKeySet<String>()
    private val failedUpgradeHosts = ConcurrentHashMap.newKeySet<String>()

    /**
     * Determines whether an incoming URL is eligible for pre-flight HTTPS upgrade.
     */
    override fun shouldUpgrade(rawUrl: String): Boolean {
        if (rawUrl.isBlank()) return false
        val trimmed = rawUrl.trim()

        if (!trimmed.startsWith("http://", ignoreCase = true)) {
            return false
        }

        val host = extractHost(trimmed) ?: return false

        // 1. Never upgrade Tor onion domains or local intranet hosts
        if (isLocalOrOnionHost(host)) {
            return false
        }

        // 2. Check if user explicitly exempted this host
        if (isException(host)) {
            return false
        }

        // 3. Check if previous HTTPS connection failed for this host in current session
        if (failedUpgradeHosts.contains(host)) {
            return false
        }

        return true
    }

    /**
     * Converts an unencrypted HTTP URL to an encrypted HTTPS URL.
     */
    override fun upgrade(rawUrl: String): String {
        if (!shouldUpgrade(rawUrl)) return rawUrl
        val trimmed = rawUrl.trim()
        return "https://" + trimmed.substring(7)
    }

    /**
     * Executes the record upgrade failure operation.
     */
    override fun recordUpgradeFailure(host: String) {
        val cleanHost = host.lowercase().trim()
        if (cleanHost.isNotBlank()) {
            if (failedUpgradeHosts.size >= MAX_FAILED_HOSTS) {
                failedUpgradeHosts.clear()
            }
            failedUpgradeHosts.add(cleanHost)
        }
    }

    /**
     * Executes the add exception operation.
     */
    override fun addException(host: String) {
        val cleanHost = host.lowercase().trim()
        if (cleanHost.isNotBlank()) {
            userExceptions.add(cleanHost)
        }
    }

    /**
     * Removes the specified exception.
     */
    override fun removeException(host: String) {
        userExceptions.remove(host.lowercase().trim())
    }

    /**
     * Checks whether exception.
     */
    override fun isException(host: String): Boolean {
        val cleanHost = host.lowercase().trim()
        return userExceptions.contains(cleanHost) ||
                userExceptions.any { cleanHost.endsWith(".$it") }
    }

    /**
     * Clears all session failures.
     */
    fun clearSessionFailures() {
        failedUpgradeHosts.clear()
    }

    /**
     * Checks whether local or onion host.
     */
    private fun isLocalOrOnionHost(host: String): Boolean {
        val lower = host.lowercase().trim().trimEnd('.')
        val cleanHost = if (lower.startsWith("[") && lower.endsWith("]")) {
            lower.substring(1, lower.length - 1)
        } else lower
        if (cleanHost == "localhost" || cleanHost.endsWith(".localhost") ||
            cleanHost.endsWith(".local") || cleanHost.endsWith(".internal") ||
            cleanHost == "onion" || cleanHost.endsWith(".onion")) {
            return true
        }
        val isIpLiteral = (cleanHost.all { it.isDigit() || it == '.' } && cleanHost.count { it == '.' } == 3) || cleanHost.contains(':')
        if (isIpLiteral) {
            return try {
                val addr = java.net.InetAddress.getByName(cleanHost)
                com.azokle.search.downloads.DownloadManager.isPrivateOrLoopbackAddress(addr)
            } catch (_: Exception) {
                true
            }
        }
        return false
    }

    /**
     * Executes the extract host operation.
     */
    private fun extractHost(rawUrl: String): String? {
        return try {
            val uri = URI(rawUrl)
            uri.host?.lowercase() ?: rawUrl.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase().takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            rawUrl.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase().takeIf { it.isNotBlank() }
        }
    }
}
