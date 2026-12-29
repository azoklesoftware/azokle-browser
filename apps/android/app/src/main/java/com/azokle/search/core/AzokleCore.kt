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
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

data class FilterDecision(
    val shouldBlock: Boolean = false,
    val category: Int = 0,
    val matchedRule: String? = null,
    val isException: Boolean = false,
    val redirectUrl: String? = null,
    val rewrittenUrl: String? = null,
    val isReady: Boolean = true
)

data class RustShieldStats(
    val totalLifetimeBlocked: Int = 0,
    val adsBlocked: Int = 0,
    val trackersBlocked: Int = 0,
    val telemetryBlocked: Int = 0,
    val annoyancesBlocked: Int = 0,
    val fingerprintingBlocked: Int = 0,
    val cryptominersBlocked: Int = 0
)

/**
 * Sovereign Azokle Native Rust Core Singleton.
 * High-performance AdBlocker, Tracker Hunter, Cosmetic Filter & Sovereign Shield Engine.
 */
object AzokleCore {
    private const val TAG = "AzokleCore"
    private var isNativeLoaded = false
    private var isInitialized = false

    fun isNativeAvailable(): Boolean = isNativeLoaded

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _shieldStats = MutableStateFlow(RustShieldStats())
    val shieldStats: StateFlow<RustShieldStats> = _shieldStats.asStateFlow()

    private val coreScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    private val lastStatsRefresh = java.util.concurrent.atomic.AtomicLong(0)
    private val statsRefreshPending = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        try {
            System.loadLibrary("azokle_core")
            isNativeLoaded = true
            initNative()
            Log.i(TAG, "libazokle_core.so loaded successfully via JNI")
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "Failed to load native library libazokle_core.so: ${e.message}")
        } catch (e: Throwable) {
            Log.e(TAG, "Error initializing AzokleCore: ${e.message}")
        }
    }

    // JNI Native Declarations
    private external fun initNative()
    private external fun loadFilterRules(content: String, categoryId: Int): Int
    private external fun loadTrackerList(content: String): Int
    private external fun loadCosmeticRules(content: String): Int
    private external fun loadResources(content: String): Int
    private external fun loadDebounceRules(content: String): Int
    private external fun unwrapBounceUrl(url: String): String
    private external fun serializeEngine(): ByteArray?
    private external fun loadSerializedEngine(data: ByteArray): Boolean
    private external fun checkUrl(url: String, sourceOrigin: String?, isThirdParty: Boolean): String
    private external fun checkNetworkRequest(url: String, sourceOrigin: String?, requestType: String?, isThirdParty: Boolean): String
    private external fun checkUrlFast(url: String, sourceOrigin: String?, isThirdParty: Boolean): Long
    private external fun cleanUrl(url: String): String
    private external fun getCosmeticCss(domain: String): String
    private external fun getScriptlets(domain: String): String
    private external fun isTracker(host: String): Boolean
    private external fun toggleHostShield(host: String, enabled: Boolean): Boolean
    private external fun isHostShieldEnabled(host: String): Boolean
    private external fun getShieldStats(): String
    private external fun recordBlock(host: String, categoryId: Int)

    // Tor & DNS JNI Native Declarations
    private external fun torProbeSocks5(port: Int, timeoutMs: Int): Boolean
    private external fun torRotateCircuit(controlPort: Int, auth: String): String
    private external fun torVerifyExitIp(socksPort: Int): String
    private external fun torResolveUrl(rawInput: String, searchQueryUrl: String): String
    private external fun torIsOnionUrl(url: String): Boolean
    private external fun dnsGetDoHEndpoint(providerName: String): String

    // Website Permissions JNI Declarations
    private external fun permSet(origin: String, permType: String, state: String, isPrivate: Boolean)
    private external fun permGet(origin: String, permType: String, isPrivate: Boolean): String
    private external fun permClearForOrigin(origin: String)
    private external fun permClearAll()
    private external fun permClearEphemeral()
    private external fun permGetSitePermissionsJson(origin: String, isPrivate: Boolean): String
    private external fun permGetAllCustomizedOrigins(): String
    private external fun permExportJson(): String
    private external fun permImportJson(jsonData: String): Int
    private external fun permRecordAudit(origin: String, permType: String, state: String, isPrivate: Boolean): String
    private external fun permGetAuditHistory(limit: Int, offset: Int): String
    private external fun permGetAuditHistoryForOrigin(origin: String): String
    private external fun permClearAuditHistory()

    // Browsing History JNI Declarations
    private external fun historyRecordVisit(title: String, url: String, isPrivate: Boolean): String
    private external fun historyRecordTypedVisit(title: String, url: String, isPrivate: Boolean): String
    private external fun historyUpdateTitle(url: String, title: String): Boolean
    private external fun historySearch(query: String, limit: Int): String
    private external fun historySearchFrecency(query: String, limit: Int): String
    private external fun historyGetTopFrecency(limit: Int): String
    private external fun historyGetTopDomains(limit: Int): String
    private external fun historyGetGroupedTimeline(): String
    private external fun historyGetRecent(limit: Int, offset: Int): String
    private external fun historyDeleteEntry(id: String): Boolean
    private external fun historyDeleteUrl(url: String): Boolean
    private external fun historyClearRange(fromMs: Long, toMs: Long): Int
    private external fun historyClearAll()
    private external fun historyExportJson(): String
    private external fun historyImportJson(jsonData: String): Int

    // Bookmarks JNI Declarations
    private external fun bookmarkAdd(title: String, url: String, parentFolder: String, faviconUrl: String): String
    private external fun bookmarkCreateFolder(title: String, parentFolder: String): String
    private external fun bookmarkRemove(id: String): Boolean
    private external fun bookmarkIsBookmarked(url: String): Boolean
    private external fun bookmarkGetAll(): String
    private external fun bookmarkSearch(query: String): String
    private external fun bookmarkExportJson(): String
    private external fun bookmarkImportJson(jsonData: String): Int

    // Downloads JNI Declarations
    private external fun downloadCreate(url: String, filename: String, destinationPath: String, totalBytes: Long, mimeType: String): String
    private external fun downloadUpdateProgress(id: String, downloadedBytes: Long, totalBytes: Long, state: String): Boolean
    private external fun downloadGetAll(): String
    private external fun downloadDeleteItem(id: String): Boolean
    private external fun downloadExtractFilename(url: String, contentDisposition: String, mimeType: String): String

    // Settings JNI Declarations
    private external fun settingsGetSearchEngine(): String
    private external fun settingsSetSearchEngine(engine: String)
    private external fun settingsGetRecentSearches(): String
    private external fun settingsAddRecentSearch(query: String)
    private external fun settingsClearRecentSearches()
    private external fun settingsExportJson(): String
    private external fun settingsImportJson(jsonData: String): Boolean

    // Tab Management JNI Declarations
    private external fun tabOpen(url: String, title: String, isPrivate: Boolean, isTor: Boolean, groupId: String, groupTitle: String): String
    private external fun tabClose(id: String): String
    private external fun tabRestoreRecentlyClosed(): String
    private external fun tabGetActive(): String
    private external fun tabSetActive(id: String): Boolean
    private external fun tabUpdate(id: String, url: String, title: String): Boolean
    private external fun tabGetAll(): String
    private external fun tabCloseAll(includePrivate: Boolean)
    private external fun tabClosePrivate()
    private external fun tabAutoGroupByDomain()
    private external fun tabExportJson(): String
    private external fun tabImportJson(jsonData: String): Int

    // Universal Protocol Dispatcher JNI Declaration
    private external fun protocolDispatch(envelopeJson: String): String

    // Passkey Sovereign Vault JNI Declaration
    private external fun passkeyClearVaultNative()

    /**
     * Initializes the Rust Engine by asynchronously streaming all packaged AdBlock,
     * Tracker, Telemetry, Fingerprinting, and Cosmetic rules from assets.
     */
    fun initialize(context: Context) {
        if (isInitialized || !isNativeLoaded) return
        isInitialized = true

        coreScope.launch(Dispatchers.IO) {
            try {
                val cacheFile = java.io.File(context.filesDir, "adblock_engine.dat")
                val versionFile = java.io.File(context.filesDir, "adblock_engine_version.txt")
                val versionCode = try {
                    val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                    androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pInfo)
                } catch (_: Throwable) {
                    1L
                }
                val currentVersion = "${versionCode}_v3_unified"
                var loadedFromCache = false

                if (cacheFile.exists() && cacheFile.length() > 0 && versionFile.exists() && versionFile.readText().trim() == currentVersion) {
                    try {
                        val bytes = cacheFile.readBytes()
                        if (loadSerializedEngine(bytes)) {
                            loadedFromCache = true
                            Log.i(TAG, "AzokleCore: restored adblock engine from binary Flatbuffer cache (${bytes.size} bytes)")
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "Failed to restore adblock engine from cache: ${e.message}")
                    }
                }

                if (loadedFromCache) {
                    loadSurrogatesAndDynamicRules(context)
                } else {
                    loadAssetsRules(context)
                    try {
                        val serialized = serializeEngine()
                        if (serialized != null && serialized.isNotEmpty()) {
                            cacheFile.writeBytes(serialized)
                            versionFile.writeText(currentVersion)
                            Log.i(TAG, "AzokleCore: serialized adblock engine cache written (${serialized.size} bytes)")
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "Could not write adblock engine cache: ${e.message}")
                    }
                }

                _isReady.value = true
                try {
                    com.azokle.search.engine.GeckoEngineManager.notifyEngineReady()
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed to notify GeckoEngineManager: ${e.message}")
                }
                refreshShieldStats()
                Log.i(TAG, "AzokleCore initialized and rules indexed in native memory.")
            } catch (e: Throwable) {
                Log.e(TAG, "Error initializing adblock engine: ${e.message}")
            }
        }
    }

    /**
     * Loads surrogates and dynamic rules.
     */
    private fun loadSurrogatesAndDynamicRules(context: Context) {
        val assetManager = context.assets
        val adblockFolder = "adblock"

        // 1. Load CNAME Cloaked Tracker Uncloaking Rules
        loadAssetFile(assetManager, "$adblockFolder/cname.txt")?.let {
            loadTrackerList(it)
        }

        // 2. Load WebExtension Base Cosmetic CSS
        loadAssetFile(assetManager, "extensions/azokle-shield/cosmetic.css")?.let {
            loadCosmeticRules(it)
        }

        // 3. Load Brave Surrogates, Scriptlets & Defusers from resources.json
        loadAssetFile(assetManager, "$adblockFolder/resources.json")?.let {
            try {
                val count = loadResources(it)
                Log.i(TAG, "Loaded $count Brave surrogates, defusers, and scriptlets into restored adblock engine.")
            } catch (e: Throwable) {
                Log.w(TAG, "loadResources not available: ${e.message}")
            }
        }

        // 4. Load Brave Bounce Tracking Defense Rules from debounce.json
        loadAssetFile(assetManager, "$adblockFolder/debounce.json")?.let {
            try {
                val count = loadDebounceRules(it)
                Log.i(TAG, "Loaded $count bounce tracking redirect rules into debounce engine.")
            } catch (e: Throwable) {
                Log.w(TAG, "loadDebounceRules not available: ${e.message}")
            }
        }
    }

    /**
     * Loads assets rules.
     */
    private fun loadAssetsRules(context: Context) {
        val assetManager = context.assets
        val adblockFolder = "adblock"

        // 1. Load Primary Unified Filters (EasyList + EasyPrivacy + Brave First-Party)
        loadAssetFile(assetManager, "$adblockFolder/filters.txt")?.let {
            loadFilterRules(it, 1)
        }

        // 2. Load CNAME Cloaked Tracker Uncloaking Rules
        loadAssetFile(assetManager, "$adblockFolder/cname.txt")?.let {
            loadTrackerList(it)
            loadFilterRules(it, 2)
        }

        // 3. Load Web Compatibility Unbreak Rules
        loadAssetFile(assetManager, "$adblockFolder/unbreak.txt")?.let {
            loadFilterRules(it, 1)
        }

        // 4. Load Cookie Consent & Annoyance Rules
        loadAssetFile(assetManager, "$adblockFolder/cookies.txt")?.let {
            loadFilterRules(it, 5)
        }

        // 5. Load WebExtension Base Cosmetic CSS
        loadAssetFile(assetManager, "extensions/azokle-shield/cosmetic.css")?.let {
            loadCosmeticRules(it)
        }

        // 6. Load Brave Surrogates, Scriptlets & Defusers from resources.json
        loadAssetFile(assetManager, "$adblockFolder/resources.json")?.let {
            try {
                val count = loadResources(it)
                Log.i(TAG, "Loaded $count Brave surrogates, defusers, and scriptlets into adblock engine.")
            } catch (e: Throwable) {
                Log.w(TAG, "loadResources not available: ${e.message}")
            }
        }

        // 7. Load Brave Bounce Tracking Defense Rules from debounce.json
        loadAssetFile(assetManager, "$adblockFolder/debounce.json")?.let {
            try {
                val count = loadDebounceRules(it)
                Log.i(TAG, "Loaded $count bounce tracking redirect rules into debounce engine.")
            } catch (e: Throwable) {
                Log.w(TAG, "loadDebounceRules not available: ${e.message}")
            }
        }
    }

    /**
     * Parses category from the input data.
     */
    private fun parseCategory(json: JSONObject): Int {
        val opt = json.opt("category") ?: return 0
        return when (opt) {
            is Number -> opt.toInt()
            is String -> when (opt.lowercase()) {
                "ad" -> 1
                "tracker" -> 2
                "telemetry" -> 3
                "annoyance" -> 4
                "fingerprinting" -> 5
                "cryptominer" -> 6
                else -> opt.toIntOrNull() ?: 0
            }
            else -> 0
        }
    }

    /**
     * Loads asset file.
     */
    private fun loadAssetFile(assetManager: android.content.res.AssetManager, path: String): String? {
        val candidatePaths = if (path.startsWith("adblock/")) {
            listOf("data/filters/" + path.removePrefix("adblock/"), path)
        } else if (path.startsWith("data/filters/")) {
            listOf(path, "adblock/" + path.removePrefix("data/filters/"))
        } else {
            listOf(path)
        }

        for (candidate in candidatePaths) {
            try {
                assetManager.open(candidate).use { inputStream ->
                    BufferedReader(InputStreamReader(inputStream)).use { reader ->
                        return reader.readText()
                    }
                }
            } catch (_: Exception) {
                // Try next candidate path
            }
        }
        return null
    }

    /**
     * High-speed Rust URL classification check with zero-allocation bitmask fast path.
     */
    fun shouldBlock(
        url: String,
        sourceOrigin: String? = null,
        requestType: String? = null,
        isThirdParty: Boolean = true
    ): FilterDecision {
        if (!isNativeLoaded || url.isBlank()) return FilterDecision(isReady = _isReady.value)
        return try {
            if (requestType != null && requestType.isNotBlank()) {
                val jsonStr = checkNetworkRequest(url, sourceOrigin, requestType, isThirdParty)
                val json = JSONObject(jsonStr)
                val should = json.optBoolean("should_block", false)
                if (should) {
                    scheduleShieldStatsRefresh()
                }
                return FilterDecision(
                    shouldBlock = should,
                    category = parseCategory(json),
                    matchedRule = json.optString("matched_rule", "").takeIf { it.isNotBlank() },
                    isException = json.optBoolean("is_exception", false),
                    redirectUrl = json.optString("redirect_url", "").takeIf { it.isNotBlank() },
                    rewrittenUrl = json.optString("rewritten_url", "").takeIf { it.isNotBlank() },
                    isReady = _isReady.value
                )
            }

            val packed = checkUrlFast(url, sourceOrigin, isThirdParty)
            val hasRedirect = (packed and (1L shl 9)) != 0L
            val hasRewritten = (packed and (1L shl 10)) != 0L

            if (hasRedirect || hasRewritten) {
                // Special case requiring URL redirection or rewrite: retrieve full JSON payload
                val jsonStr = checkUrl(url, sourceOrigin, isThirdParty)
                val json = JSONObject(jsonStr)
                val should = json.optBoolean("should_block", false)
                val cat = parseCategory(json)
                val rule = json.optString("matched_rule", "").takeIf { it.isNotBlank() }
                val isExc = json.optBoolean("is_exception", false)
                val redir = json.optString("redirect_url", "").takeIf { it.isNotBlank() }
                val rewrit = json.optString("rewritten_url", "").takeIf { it.isNotBlank() }

                if (should) {
                    scheduleShieldStatsRefresh()
                }

                return FilterDecision(
                    shouldBlock = should,
                    category = cat,
                    matchedRule = rule,
                    isException = isExc,
                    redirectUrl = redir,
                    rewrittenUrl = rewrit,
                    isReady = _isReady.value
                )
            }

            val should = (packed and 1L) != 0L
            val cat = ((packed shr 1) and 0x7FL).toInt()
            val isExc = (packed and (1L shl 8)) != 0L

            if (should) {
                scheduleShieldStatsRefresh()
                return FilterDecision(
                    shouldBlock = true,
                    category = cat,
                    matchedRule = null,
                    isException = false,
                    redirectUrl = null,
                    rewrittenUrl = null,
                    isReady = _isReady.value
                )
            }

            // If not blocked initially and request is first-party or matching suspicious tracker subdomain,
            // perform live Quantum DNS CNAME uncloaking to detect disguised trackers
            if (!isExc && url.contains("://")) {
                val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
                if (isSuspectedCloakedTracker(host)) {
                    val canonicalHost = DnsOverHttpsManager.resolveCnameCachedOnly(host)
                    if (canonicalHost == null) {
                        DnsOverHttpsManager.prefetchCnameAsync(host)
                    } else if (canonicalHost != host) {
                        val uncloakedUrl = url.replaceFirst("://$host", "://$canonicalHost", ignoreCase = true)
                        val uncloakedDecision = checkUrlFast(uncloakedUrl, sourceOrigin, true)
                        if ((uncloakedDecision and 1L) != 0L) {
                            val uncloakedCat = ((uncloakedDecision shr 1) and 0x7FL).toInt()
                            scheduleShieldStatsRefresh()
                            return FilterDecision(
                                shouldBlock = true,
                                category = if (uncloakedCat != 0) uncloakedCat else 2,
                                matchedRule = "CNAME:$canonicalHost",
                                isException = false,
                                redirectUrl = null,
                                rewrittenUrl = null,
                                isReady = _isReady.value
                            )
                        }
                    }
                }
            }

            FilterDecision(
                shouldBlock = false,
                category = cat,
                matchedRule = null,
                isException = isExc,
                redirectUrl = null,
                rewrittenUrl = null,
                isReady = _isReady.value
            )
        } catch (e: Throwable) {
            Log.e(TAG, "shouldBlock error: ${e.message}")
            FilterDecision(isReady = _isReady.value)
        }
    }

    private val CLOAKED_PREFIXES = listOf(
        "metrics.", "analytics.", "telemetry.", "track.", "tracker.", "data.", "log.", "stats.", "collector.", "events.",
        "tr.", "tag.", "tags.", "beacon.", "pixel.", "trk.", "smetrics."
    )

    /**
     * Checks whether suspected cloaked tracker.
     */
    private fun isSuspectedCloakedTracker(host: String): Boolean {
        if (host.isBlank()) return false
        return CLOAKED_PREFIXES.any { host.startsWith(it) }
    }

    /**
     * Unwraps bounce tracking redirect URLs (e.g. from affiliate and tracking networks).
     */
    fun unwrapBounce(url: String): String {
        if (!isNativeLoaded || url.isBlank()) return url
        return try {
            val unwrapped = unwrapBounceUrl(url)
            if (unwrapped.isNotBlank()) unwrapped else url
        } catch (e: Exception) {
            url
        }
    }

    /**
     * Strips tracking URL query parameters (utm_*, fbclid, gclid, etc.)
     */
    fun cleanTrackingParameters(url: String): String {
        if (!isNativeLoaded || url.isBlank()) return url
        return try {
            val unbounced = unwrapBounce(url)
            cleanUrl(unbounced)
        } catch (e: Exception) {
            url
        }
    }

    /**
     * Generates optimized, pruned cosmetic CSS for the target origin.
     */
    fun getCosmeticStyles(domain: String): String {
        if (!isNativeLoaded || domain.isBlank()) return ""
        return try {
            getCosmeticCss(domain)
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * Returns defuser scriptlets for specific platforms (e.g. YouTube ad defusers).
     */
    fun getDefuserScriptlet(domain: String): String {
        if (!isNativeLoaded || domain.isBlank()) return ""
        return try {
            getScriptlets(domain)
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * Checks whether tracker host.
     */
    fun isTrackerHost(host: String): Boolean {
        if (!isNativeLoaded || host.isBlank()) return false
        return try {
            isTracker(host)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Toggles the state of shield for host.
     */
    fun toggleShieldForHost(host: String, enabled: Boolean): Boolean {
        if (!isNativeLoaded || host.isBlank()) return enabled
        return try {
            toggleHostShield(host, enabled)
        } catch (e: Exception) {
            enabled
        }
    }

    /**
     * Checks whether shield active for host.
     */
    fun isShieldActiveForHost(host: String): Boolean {
        if (!isNativeLoaded || host.isBlank()) return true
        return try {
            isHostShieldEnabled(host)
        } catch (e: Exception) {
            true
        }
    }

    /**
     * Executes the record blocked host operation.
     */
    fun recordBlockedHost(host: String, categoryId: Int = 1) {
        if (!isNativeLoaded || host.isBlank()) return
        try {
            recordBlock(host, categoryId)
            scheduleShieldStatsRefresh()
        } catch (e: Exception) {
            // Ignore
        }
    }

    /**
     * Debounces Shield stats refresh to prevent UI recomposition storms during heavy page loads.
     */
    fun scheduleShieldStatsRefresh() {
        val now = android.os.SystemClock.elapsedRealtime()
        val last = lastStatsRefresh.get()
        if (now - last > 500) {
            lastStatsRefresh.set(now)
            refreshShieldStats()
        } else {
            if (statsRefreshPending.compareAndSet(false, true)) {
                coreScope.launch {
                    kotlinx.coroutines.delay(500)
                    statsRefreshPending.set(false)
                    lastStatsRefresh.set(android.os.SystemClock.elapsedRealtime())
                    refreshShieldStats()
                }
            }
        }
    }

    /**
     * Executes the refresh shield stats operation.
     */
    fun refreshShieldStats() {
        if (!isNativeLoaded) return
        try {
            val jsonStr = getShieldStats()
            val json = JSONObject(jsonStr)
            _shieldStats.update {
                RustShieldStats(
                    totalLifetimeBlocked = json.optInt("total_lifetime_blocked", 0),
                    adsBlocked = json.optInt("ads_blocked", 0),
                    trackersBlocked = json.optInt("trackers_blocked", 0),
                    telemetryBlocked = json.optInt("telemetry_blocked", 0),
                    annoyancesBlocked = json.optInt("annoyances_blocked", 0),
                    fingerprintingBlocked = json.optInt("fingerprinting_blocked", 0),
                    cryptominersBlocked = json.optInt("cryptominers_blocked", 0)
                )
            }
        } catch (e: Exception) {
            // Ignore
        }
    }

    // -------------------------------------------------------------------------
    // Tor & DNS Native Rust Subsystem API
    // -------------------------------------------------------------------------

    fun probeTorSocks5(port: Int = 9050, timeoutMs: Int = 1000): Boolean {
        if (!isNativeLoaded) return false
        return try {
            torProbeSocks5(port, timeoutMs)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Executes the rotate tor circuit operation.
     */
    fun rotateTorCircuit(controlPort: Int = 9051, auth: String = ""): Pair<Boolean, String> {
        if (!isNativeLoaded) return Pair(false, "Native core not loaded")
        return try {
            val jsonStr = torRotateCircuit(controlPort, auth)
            val json = JSONObject(jsonStr)
            val success = json.optBoolean("success", false)
            val circuitId = json.optString("circuit_id", "")
            val err = json.optString("error", "Rotation failed")
            if (success) Pair(true, circuitId) else Pair(false, err)
        } catch (e: Exception) {
            Pair(false, e.message ?: "Rotation exception")
        }
    }

    /**
     * Executes the verify tor exit operation.
     */
    fun verifyTorExit(socksPort: Int = 9050): JSONObject? {
        if (!isNativeLoaded) return null
        return try {
            val jsonStr = torVerifyExitIp(socksPort)
            val json = JSONObject(jsonStr)
            if (json.optBoolean("success", false)) json else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Executes the resolve tor url operation.
     */
    fun resolveTorUrl(rawInput: String, searchEngineQueryUrl: String = "https://duckduckgo.com/?q="): String {
        if (!isNativeLoaded || rawInput.isBlank()) return rawInput
        return try {
            torResolveUrl(rawInput, searchEngineQueryUrl)
        } catch (e: Exception) {
            rawInput
        }
    }

    /**
     * Checks whether onion url.
     */
    fun isOnionUrl(url: String): Boolean {
        if (!isNativeLoaded || url.isBlank()) return url.contains(".onion", ignoreCase = true)
        return try {
            torIsOnionUrl(url)
        } catch (e: Exception) {
            url.contains(".onion", ignoreCase = true)
        }
    }

    /**
     * Retrieves the do h endpoint.
     */
    fun getDoHEndpoint(providerName: String): String {
        if (!isNativeLoaded) return "https://cloudflare-dns.com/dns-query"
        return try {
            dnsGetDoHEndpoint(providerName)
        } catch (e: Exception) {
            "https://cloudflare-dns.com/dns-query"
        }
    }

    // -------------------------------------------------------------------------
    // Website Permissions Subsystem API
    // -------------------------------------------------------------------------

    fun setSitePermission(origin: String, permType: String, state: String, isPrivate: Boolean = false) {
        if (!isNativeLoaded || origin.isBlank()) return
        try {
            permSet(origin, permType, state, isPrivate)
        } catch (e: Exception) {}
    }

    /**
     * Retrieves the site permission.
     */
    fun getSitePermission(origin: String, permType: String, isPrivate: Boolean = false): String {
        if (!isNativeLoaded || origin.isBlank()) return "PROMPT"
        return try {
            permGet(origin, permType, isPrivate)
        } catch (e: Exception) {
            "PROMPT"
        }
    }

    /**
     * Clears all permissions for origin.
     */
    fun clearPermissionsForOrigin(origin: String) {
        if (!isNativeLoaded || origin.isBlank()) return
        try {
            permClearForOrigin(origin)
        } catch (e: Throwable) {}
    }

    /**
     * Clears all all permissions.
     */
    fun clearAllPermissions() {
        if (!isNativeLoaded) return
        try {
            permClearAll()
        } catch (e: Throwable) {}
    }

    /**
     * Clears all ephemeral permissions.
     */
    fun clearEphemeralPermissions() {
        if (!isNativeLoaded) return
        try {
            permClearEphemeral()
        } catch (e: Throwable) {}
    }

    /**
     * Retrieves the site permissions json.
     */
    fun getSitePermissionsJson(origin: String, isPrivate: Boolean = false): JSONObject {
        if (!isNativeLoaded || origin.isBlank()) return JSONObject()
        return try {
            JSONObject(permGetSitePermissionsJson(origin, isPrivate))
        } catch (e: Exception) {
            JSONObject()
        }
    }

    /**
     * Retrieves the all customized permission origins.
     */
    fun getAllCustomizedPermissionOrigins(): List<String> {
        if (!isNativeLoaded) return emptyList()
        return try {
            val arr = org.json.JSONArray(permGetAllCustomizedOrigins())
            List(arr.length()) { arr.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Executes the export permissions json operation.
     */
    fun exportPermissionsJson(): String {
        if (!isNativeLoaded) return "{}"
        return try {
            permExportJson()
        } catch (e: Exception) {
            "{}"
        }
    }

    /**
     * Executes the import permissions json operation.
     */
    fun importPermissionsJson(jsonData: String): Int {
        if (!isNativeLoaded || jsonData.isBlank()) return 0
        return try {
            permImportJson(jsonData)
        } catch (e: Exception) {
            0
        }
    }

    /**
     * Executes the record permission audit operation.
     */
    fun recordPermissionAudit(origin: String, permType: String, state: String, isPrivate: Boolean = false): JSONObject? {
        if (!isNativeLoaded || origin.isBlank()) return null
        return try {
            val res = permRecordAudit(origin, permType, state, isPrivate)
            if (res != "null") JSONObject(res) else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Retrieves the permission audit history.
     */
    fun getPermissionAuditHistory(limit: Int = 50, offset: Int = 0): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(permGetAuditHistory(limit, offset))
        } catch (e: Exception) {
            org.json.JSONArray()
        }
    }

    /**
     * Retrieves the permission audit history for origin.
     */
    fun getPermissionAuditHistoryForOrigin(origin: String): org.json.JSONArray {
        if (!isNativeLoaded || origin.isBlank()) return org.json.JSONArray()
        return try {
            org.json.JSONArray(permGetAuditHistoryForOrigin(origin))
        } catch (e: Exception) {
            org.json.JSONArray()
        }
    }

    /**
     * Clears all permission audit history.
     */
    fun clearPermissionAuditHistory() {
        if (!isNativeLoaded) return
        try {
            permClearAuditHistory()
        } catch (e: Exception) {}
    }

    // -------------------------------------------------------------------------
    // Browsing History Subsystem API
    // -------------------------------------------------------------------------

    fun recordHistoryVisit(title: String, url: String, isPrivate: Boolean = false): JSONObject? {
        if (!isNativeLoaded || url.isBlank() || isPrivate) return null
        return try {
            val res = historyRecordVisit(title, url, isPrivate)
            if (res != "null") JSONObject(res) else null
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * Executes the record history typed visit operation.
     */
    fun recordHistoryTypedVisit(title: String, url: String, isPrivate: Boolean = false): JSONObject? {
        if (!isNativeLoaded || url.isBlank() || isPrivate) return null
        return try {
            val res = historyRecordTypedVisit(title, url, isPrivate)
            if (res != "null") JSONObject(res) else null
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * Updates document title for a previously visited URL in native history memory without incrementing visit count.
     */
    fun updateHistoryTitle(url: String, title: String): Boolean {
        if (!isNativeLoaded || url.isBlank() || title.isBlank()) return false
        return try {
            historyUpdateTitle(url, title)
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Searches for history.
     */
    fun searchHistory(query: String, limit: Int = 20): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(historySearch(query, limit))
        } catch (e: Exception) {
            org.json.JSONArray()
        }
    }

    /**
     * Searches for history frecency.
     */
    fun searchHistoryFrecency(query: String, limit: Int = 20): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(historySearchFrecency(query, limit))
        } catch (e: Throwable) {
            org.json.JSONArray()
        }
    }

    /**
     * Retrieves the top frecency history.
     */
    fun getTopFrecencyHistory(limit: Int = 20): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(historyGetTopFrecency(limit))
        } catch (e: Throwable) {
            org.json.JSONArray()
        }
    }

    /**
     * Retrieves the top history domains.
     */
    fun getTopHistoryDomains(limit: Int = 10): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(historyGetTopDomains(limit))
        } catch (e: Throwable) {
            org.json.JSONArray()
        }
    }

    /**
     * Retrieves the grouped history timeline.
     */
    fun getGroupedHistoryTimeline(): JSONObject {
        if (!isNativeLoaded) return JSONObject()
        return try {
            JSONObject(historyGetGroupedTimeline())
        } catch (e: Throwable) {
            JSONObject()
        }
    }

    /**
     * Retrieves the recent history.
     */
    fun getRecentHistory(limit: Int = 50, offset: Int = 0): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(historyGetRecent(limit, offset))
        } catch (e: Exception) {
            org.json.JSONArray()
        }
    }

    /**
     * Removes the specified history entry.
     */
    fun deleteHistoryEntry(id: String): Boolean {
        if (!isNativeLoaded || id.isBlank()) return false
        return try {
            historyDeleteEntry(id)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Removes the specified history url.
     */
    fun deleteHistoryUrl(url: String): Boolean {
        if (!isNativeLoaded || url.isBlank()) return false
        return try {
            historyDeleteUrl(url)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Clears all history range.
     */
    fun clearHistoryRange(fromMs: Long, toMs: Long): Int {
        if (!isNativeLoaded) return 0
        return try {
            historyClearRange(fromMs, toMs)
        } catch (e: Exception) {
            0
        }
    }

    /**
     * Clears all all history.
     */
    fun clearAllHistory() {
        if (!isNativeLoaded) return
        try {
            historyClearAll()
        } catch (e: Exception) {}
    }

    /**
     * Executes the export history json operation.
     */
    fun exportHistoryJson(): String {
        if (!isNativeLoaded) return "[]"
        return try {
            historyExportJson()
        } catch (e: Exception) {
            "[]"
        }
    }

    /**
     * Executes the import history json operation.
     */
    fun importHistoryJson(jsonData: String): Int {
        if (!isNativeLoaded || jsonData.isBlank()) return 0
        return try {
            historyImportJson(jsonData)
        } catch (e: Exception) {
            0
        }
    }

    // -------------------------------------------------------------------------
    // Bookmarks Subsystem API
    // -------------------------------------------------------------------------

    fun addBookmark(title: String, url: String, parentFolder: String = "", faviconUrl: String = ""): JSONObject? {
        if (!isNativeLoaded || url.isBlank()) return null
        return try {
            val res = bookmarkAdd(title, url, parentFolder, faviconUrl)
            if (res != "null") JSONObject(res) else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Checks whether url bookmarked.
     */
    fun isUrlBookmarked(url: String): Boolean {
        if (!isNativeLoaded || url.isBlank()) return false
        return try {
            bookmarkIsBookmarked(url)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Retrieves the all bookmarks.
     */
    fun getAllBookmarks(): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(bookmarkGetAll())
        } catch (e: Exception) {
            org.json.JSONArray()
        }
    }

    /**
     * Searches for bookmarks.
     */
    fun searchBookmarks(query: String): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(bookmarkSearch(query))
        } catch (e: Exception) {
            org.json.JSONArray()
        }
    }

    /**
     * Removes the specified bookmark.
     */
    fun removeBookmark(id: String): Boolean {
        if (!isNativeLoaded || id.isBlank()) return false
        return try {
            bookmarkRemove(id)
        } catch (e: Exception) {
            false
        }
    }

    // -------------------------------------------------------------------------
    // Downloads Subsystem API
    // -------------------------------------------------------------------------

    fun createDownload(
        url: String,
        filename: String = "",
        destinationPath: String = "",
        totalBytes: Long = 0L,
        mimeType: String = ""
    ): JSONObject? {
        if (!isNativeLoaded || url.isBlank()) return null
        return try {
            val res = downloadCreate(url, filename, destinationPath, totalBytes, mimeType)
            if (res != "null") JSONObject(res) else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Updates download progress.
     */
    fun updateDownloadProgress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
        state: String
    ): Boolean {
        if (!isNativeLoaded || id.isBlank()) return false
        return try {
            downloadUpdateProgress(id, downloadedBytes, totalBytes, state)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Retrieves the all downloads.
     */
    fun getAllDownloads(): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(downloadGetAll())
        } catch (e: Exception) {
            org.json.JSONArray()
        }
    }

    /**
     * Removes the specified download.
     */
    fun deleteDownload(id: String): Boolean {
        if (!isNativeLoaded || id.isBlank()) return false
        return try {
            downloadDeleteItem(id)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Executes the extract download filename operation.
     */
    fun extractDownloadFilename(url: String, contentDisposition: String = "", mimeType: String = ""): String {
        if (!isNativeLoaded) return "download_${System.currentTimeMillis()}.bin"
        return try {
            downloadExtractFilename(url, contentDisposition, mimeType)
        } catch (e: Exception) {
            "download_${System.currentTimeMillis()}.bin"
        }
    }

    // -------------------------------------------------------------------------
    // Settings Subsystem API
    // -------------------------------------------------------------------------

    fun getSearchEngine(): String {
        if (!isNativeLoaded) return "duckduckgo"
        return try {
            settingsGetSearchEngine()
        } catch (e: Exception) {
            "duckduckgo"
        }
    }

    /**
     * Updates the search engine.
     */
    fun setSearchEngine(engine: String) {
        if (!isNativeLoaded || engine.isBlank()) return
        try {
            settingsSetSearchEngine(engine)
        } catch (e: Exception) {}
    }

    /**
     * Retrieves the recent search queries.
     */
    fun getRecentSearchQueries(): List<String> {
        if (!isNativeLoaded) return emptyList()
        return try {
            val arr = org.json.JSONArray(settingsGetRecentSearches())
            List(arr.length()) { arr.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Executes the add recent search query operation.
     */
    fun addRecentSearchQuery(query: String) {
        if (!isNativeLoaded || query.isBlank()) return
        try {
            settingsAddRecentSearch(query)
        } catch (e: Exception) {}
    }

    /**
     * Clears all recent search queries.
     */
    fun clearRecentSearchQueries() {
        if (!isNativeLoaded) return
        try {
            settingsClearRecentSearches()
        } catch (e: Exception) {}
    }

    // -------------------------------------------------------------------------
    // Tab Management Subsystem API
    // -------------------------------------------------------------------------

    fun tabOpenSession(
        url: String,
        title: String = "New Tab",
        isPrivate: Boolean = false,
        isTor: Boolean = false,
        groupId: String = "",
        groupTitle: String = ""
    ): JSONObject? {
        if (!isNativeLoaded) return null
        return try {
            val res = tabOpen(url, title, isPrivate, isTor, groupId, groupTitle)
            if (res != "null") JSONObject(res) else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Executes the tab close session operation.
     */
    fun tabCloseSession(id: String): JSONObject? {
        if (!isNativeLoaded || id.isBlank()) return null
        return try {
            val res = tabClose(id)
            if (res != "null") JSONObject(res) else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Executes the tab restore closed operation.
     */
    fun tabRestoreClosed(): JSONObject? {
        if (!isNativeLoaded) return null
        return try {
            val res = tabRestoreRecentlyClosed()
            if (res != "null") JSONObject(res) else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Executes the tab get active session operation.
     */
    fun tabGetActiveSession(): JSONObject? {
        if (!isNativeLoaded) return null
        return try {
            val res = tabGetActive()
            if (res != "null") JSONObject(res) else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Executes the tab set active session operation.
     */
    fun tabSetActiveSession(id: String): Boolean {
        if (!isNativeLoaded || id.isBlank()) return false
        return try {
            tabSetActive(id)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Executes the tab update session operation.
     */
    fun tabUpdateSession(id: String, url: String, title: String): Boolean {
        if (!isNativeLoaded || id.isBlank()) return false
        return try {
            tabUpdate(id, url, title)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Executes the tab get all sessions operation.
     */
    fun tabGetAllSessions(): org.json.JSONArray {
        if (!isNativeLoaded) return org.json.JSONArray()
        return try {
            org.json.JSONArray(tabGetAll())
        } catch (e: Exception) {
            org.json.JSONArray()
        }
    }

    /**
     * Executes the tab close all sessions operation.
     */
    fun tabCloseAllSessions(includePrivate: Boolean = false) {
        if (!isNativeLoaded) return
        try {
            tabCloseAll(includePrivate)
        } catch (e: Exception) {}
    }

    /**
     * Executes the tab close private sessions operation.
     */
    fun tabClosePrivateSessions() {
        if (!isNativeLoaded) return
        try {
            tabClosePrivate()
        } catch (e: Exception) {}
    }

    /**
     * Executes the tab auto group domains operation.
     */
    fun tabAutoGroupDomains() {
        if (!isNativeLoaded) return
        try {
            tabAutoGroupByDomain()
        } catch (e: Exception) {}
    }

    /**
     * Executes the tab export persistent json operation.
     */
    fun tabExportPersistentJson(): String {
        if (!isNativeLoaded) return "[]"
        return try {
            tabExportJson()
        } catch (e: Exception) {
            "[]"
        }
    }

    /**
     * Executes the tab import persistent json operation.
     */
    fun tabImportPersistentJson(jsonData: String): Int {
        if (!isNativeLoaded || jsonData.isBlank()) return 0
        return try {
            tabImportJson(jsonData)
        } catch (e: Exception) {
            0
        }
    }

    // -------------------------------------------------------------------------
    // Universal Protocol Dispatcher API
    // -------------------------------------------------------------------------

    fun dispatchProtocol(envelopeJson: String): JSONObject {
        if (!isNativeLoaded || envelopeJson.isBlank()) return JSONObject()
        return try {
            val responseJson = protocolDispatch(envelopeJson)
            JSONObject(responseJson)
        } catch (e: Exception) {
            JSONObject()
        }
    }

    /**
     * Clears the global sovereign passkey vault in native Rust memory.
     */
    fun passkeyClearVault() {
        if (!isNativeLoaded) return
        try {
            passkeyClearVaultNative()
        } catch (_: Throwable) {}
    }
}

