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

package com.azokle.search.common.util

import android.content.Context
import android.net.Uri

object UrlHelper {
    private val TLD_REGEX = Regex("""^([a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}(:[0-9]{1,5})?(/.*)?$""")
    private val IP_REGEX = Regex("""^(?:[0-9]{1,3}\.){3}[0-9]{1,3}(?::[0-9]{1,5})?(/.*)?$""")
    private val IPV6_REGEX = Regex("""^\[(?:[0-9a-fA-F]{0,4}:){1,7}[0-9a-fA-F]{0,4}\](?::[0-9]{1,5})?(/.*)?$""")

    private val ALLOWED_SCHEMES = setOf("https", "http", "about", "azokle")

    // Surveillance & Ad-Tech Query Tokens (Brave / Firefox ETP / PrivacyBadger Standard)
    private val TRACKING_PARAMS = hashSetOf(
        "fbclid", "igshid", "gclid", "gbraid", "wbraid", "_ga", "_gl", "_gl_s",
        "twclid", "mc_eid", "mc_cid", "msclkid", "yclid", "zanpid", "sc_cookie",
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "utm_id", "utm_source_platform", "utm_creative_format", "utm_marketing_tactic",
        "utm_name", "utm_cid", "utm_reader", "utm_userid", "utm_brand",
        "hsCtsTracking", "_hsenc", "_hsmi", "_openstat", "wickedid",
        "ttclid", "irclid", "sc_customer", "s_cid", "mkt_tok", "dclid",
        "adposition", "kwid", "adid", "ref_src", "partner_id", "affiliate_id",
        "tag_id", "campid", "customid", "trk_contact", "trk_msg", "trk_module"
    )

    /**
     * RFC 3986 compliant scheme extractor. Differentiates URI schemes from host:port and IPv6.
     */
    fun extractScheme(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.startsWith("[")) return null

        val colonIndex = trimmed.indexOf(':')
        if (colonIndex <= 0) return null

        val candidate = trimmed.substring(0, colonIndex)
        if (candidate.contains('.') || candidate.contains('/')) return null

        val afterColon = trimmed.substring(colonIndex + 1)
        val digits = afterColon.takeWhile { it.isDigit() }
        if (digits.isNotEmpty() && (digits.length == afterColon.length || afterColon[digits.length] == '/' || afterColon[digits.length] == '?')) {
            return null
        }

        if (candidate.first().isLetter() && candidate.all { it.isLetterOrDigit() || it == '+' || it == '-' }) {
            return candidate.lowercase()
        }
        return null
    }

    fun extractCleanHost(rawUrl: String, stripWww: Boolean = true): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        val host = try {
            java.net.URI(trimmed).host?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } ?: try {
            Uri.parse(trimmed).host?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } ?: run {
            trimmed.substringAfter("://", trimmed)
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
                .substringBefore(':')
        }
        val cleaned = host.replace(Regex("""[\u200E\u200F\u202A-\u202E\u2066-\u2069]"""), "").trim()
        return if (stripWww) cleaned.removePrefix("www.") else cleaned
    }

    /**
     * Checks whether allowed scheme.
     */
    fun isAllowedScheme(url: String): Boolean {
        val scheme = extractScheme(url)
        return scheme == null || scheme in ALLOWED_SCHEMES
    }

    /**
     * Executes the strip tracking parameters operation.
     */
    fun stripTrackingParameters(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank() || trimmed.startsWith("about:", ignoreCase = true)) return trimmed

        return try {
            val questionIdx = trimmed.indexOf('?')
            if (questionIdx == -1) return trimmed

            val base = trimmed.substring(0, questionIdx)
            val queryWithFragment = trimmed.substring(questionIdx + 1)
            val hashIdx = queryWithFragment.indexOf('#')
            val query = if (hashIdx != -1) queryWithFragment.substring(0, hashIdx) else queryWithFragment
            val fragment = if (hashIdx != -1) queryWithFragment.substring(hashIdx) else ""

            if (query.isBlank()) return trimmed

            val params = query.split('&').filter { it.isNotBlank() }
            var hasTracking = false
            val retained = mutableListOf<String>()

            for (p in params) {
                val key = p.substringBefore('=').lowercase()
                if (key in TRACKING_PARAMS) {
                    hasTracking = true
                } else {
                    retained.add(p)
                }
            }

            if (!hasTracking) return trimmed

            if (retained.isEmpty()) {
                "$base$fragment"
            } else {
                "$base?${retained.joinToString("&")}$fragment"
            }
        } catch (e: Exception) {
            trimmed
        }
    }

    /**
     * Checks whether direct url.
     */
    fun isDirectUrl(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.contains(" ") || trimmed.isEmpty()) return false

        // Block dangerous schemes
        val scheme = extractScheme(trimmed)
        if (scheme != null && scheme !in ALLOWED_SCHEMES) {
            return false
        }

        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("about:blank", ignoreCase = true) ||
            trimmed.startsWith("azokle://", ignoreCase = true) ||
            trimmed.startsWith("www.", ignoreCase = true) ||
            trimmed.startsWith("localhost:", ignoreCase = true) ||
            trimmed.startsWith("localhost/", ignoreCase = true) ||
            trimmed.equals("localhost", ignoreCase = true)
        ) {
            return true
        }

        return TLD_REGEX.matches(trimmed) || IP_REGEX.matches(trimmed) || IPV6_REGEX.matches(trimmed)
    }

    /**
     * Retrieves the search engine query url.
     */
    fun getSearchEngineQueryUrl(context: Context?): String {
        if (context != null) {
            try {
                val engineId = com.azokle.search.common.util.PreferencesManager(context).getSearchEngine()
                val provider = com.azokle.search.common.util.SEARCH_ENGINE_PROVIDERS.find { it.id == engineId }
                if (provider != null) return provider.queryUrl
            } catch (e: Exception) {
                // Safe fallback
            }
        }
        return com.azokle.search.common.util.SEARCH_ENGINE_PROVIDERS[0].queryUrl
    }

    /**
     * Executes the resolve search or url operation.
     */
    fun resolveSearchOrUrl(
        context: Context?,
        input: String,
        basePath: String = "/search"
    ): String {
        val prefs = context?.let { com.azokle.search.common.util.PreferencesManager(it) }
        val engineId = prefs?.getSearchEngine() ?: "azokle"
        val queryUrl = com.azokle.search.common.util.SEARCH_ENGINE_PROVIDERS.find { it.id == engineId }?.queryUrl
            ?: com.azokle.search.common.util.SEARCH_ENGINE_PROVIDERS[0].queryUrl
        val safeSearch = prefs?.getSafeSearch() ?: "1"

        return resolveSearchOrUrl(
            input = input,
            searchEngineQueryUrl = queryUrl,
            safeSearch = safeSearch,
            basePath = basePath
        )
    }

    /**
     * Executes the resolve search or url operation.
     */
    fun resolveSearchOrUrl(
        input: String,
        searchEngineQueryUrl: String = "https://search.azokle.com/search?q=",
        safeSearch: String = "1",
        basePath: String = "/search"
    ): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""

        // Pass external application schemes (tel, mailto, sms, geo, market, intent) directly
        if (com.azokle.search.navigation.ExternalSchemeHandler.isExternalScheme(trimmed)) {
            return trimmed
        }

        // Block dangerous protocol injections
        val scheme = extractScheme(trimmed)
        if (scheme != null && scheme !in ALLOWED_SCHEMES) {
            return buildSearchUrl(trimmed, searchEngineQueryUrl, safeSearch, basePath)
        }

        if (isDirectUrl(trimmed)) {
            val resolvedUrl = when {
                trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("about:blank", ignoreCase = true) ||
                trimmed.startsWith("azokle://", ignoreCase = true) -> trimmed
                else -> "https://$trimmed"
            }
            return stripTrackingParameters(resolvedUrl)
        }

        return buildSearchUrl(trimmed, searchEngineQueryUrl, safeSearch, basePath)
    }

    /**
     * Executes the build search url operation.
     */
    private fun buildSearchUrl(
        query: String,
        searchEngineQueryUrl: String,
        safeSearch: String,
        basePath: String
    ): String {
        val encodedQuery = try { java.net.URLEncoder.encode(query, "UTF-8") } catch (e: Exception) { query }
        val engineHost = try { java.net.URI(searchEngineQueryUrl).host?.lowercase()?.trimEnd('.') } catch (_: Exception) { null }
        val isAzokleEngine = engineHost == "azokle.com" || (engineHost != null && engineHost.endsWith(".azokle.com"))
        return if (isAzokleEngine) {
            val encodedSafe = try { java.net.URLEncoder.encode(safeSearch, "UTF-8") } catch (e: Exception) { safeSearch }
            "https://search.azokle.com$basePath?q=$encodedQuery&safesearch=$encodedSafe"
        } else {
            "${searchEngineQueryUrl}${encodedQuery}"
        }
    }

    /**
     * Unwraps tracking and redirect shims (Instagram, Facebook, Google) to recover the destination URL.
     * Recursively un-nests chained shims up to a maximum depth of 3.
     * Uses exact host and path matching to avoid false positives from spoofed query/path segments.
     */
    fun unwrapLinkShim(rawUrl: String, depth: Int = 0): String {
        if (depth > 3) return rawUrl
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank() || trimmed.startsWith("about:", ignoreCase = true)) return trimmed

        return try {
            val parsed = try { java.net.URI(trimmed) } catch (_: Exception) { return trimmed }
            val scheme = parsed.scheme?.lowercase() ?: return trimmed
            if (scheme != "http" && scheme != "https") return trimmed

            val host = parsed.host?.lowercase()?.trimEnd('.') ?: return trimmed
            val path = parsed.path?.lowercase() ?: ""
            val questionIdx = trimmed.indexOf('?')
            if (questionIdx == -1) return trimmed
            val queryString = trimmed.substring(questionIdx + 1)

            val isInstagramShim = host == "l.instagram.com" ||
                ((host == "instagram.com" || host == "www.instagram.com") && path.startsWith("/linkshim"))
            val isFacebookShim = host == "l.facebook.com" || host == "lm.facebook.com" ||
                ((host == "facebook.com" || host == "www.facebook.com" || host == "m.facebook.com") &&
                    (path == "/l.php" || path.startsWith("/l.php/")))
            val isGoogleShim = (host == "google.com" || host == "www.google.com") &&
                (path == "/url" || path.startsWith("/url/"))

            val target = when {
                (isInstagramShim || isFacebookShim) -> extractQueryParam(queryString, "u")
                isGoogleShim -> extractQueryParam(queryString, "q") ?: extractQueryParam(queryString, "url")
                else -> null
            }

            if (!target.isNullOrBlank()) {
                val decoded = try {
                    java.net.URLDecoder.decode(target, "UTF-8")
                } catch (e: Exception) {
                    target
                }
                unwrapLinkShim(decoded, depth + 1)
            } else {
                trimmed
            }
        } catch (e: Exception) {
            trimmed
        }
    }

    /**
     * Executes the extract query param operation.
     */
    private fun extractQueryParam(queryString: String, paramName: String): String? {
        val hashIdx = queryString.indexOf('#')
        val cleanQuery = if (hashIdx != -1) queryString.substring(0, hashIdx) else queryString
        for (part in cleanQuery.split('&')) {
            val eqIdx = part.indexOf('=')
            if (eqIdx > 0) {
                val key = part.substring(0, eqIdx).trim()
                if (key.equals(paramName, ignoreCase = true)) {
                    return part.substring(eqIdx + 1).trim()
                }
            }
        }
        return null
    }

    /**
     * Extracts the first valid web URL from arbitrary text (such as shared text or snippets from external apps).
     * If the text itself is already a direct URL or domain, returns it directly.
     */
    fun extractUrl(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        if (isDirectUrl(trimmed)) {
            return trimmed
        }
        val urlRegex = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
        val match = urlRegex.find(trimmed) ?: return null
        return match.value.trimEnd('.', ',', ';', '!', '?', ')')
    }
}
