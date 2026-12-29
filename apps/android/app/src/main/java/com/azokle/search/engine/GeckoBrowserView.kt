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

package com.azokle.search.engine

import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.azokle.search.permissions.SitePermissionRequest
import com.azokle.search.media.GeckoMediaSessionBridge
import com.azokle.search.media.MediaPlaybackManager
import com.azokle.search.tabs.TabManager
import com.azokle.search.engine.ui.BrowserCrashRecoverySurface
import com.azokle.search.engine.ui.BrowserErrorType
import com.azokle.search.engine.delegates.AzokleContentBlockingDelegate
import com.azokle.search.engine.delegates.AzokleContentDelegate
import com.azokle.search.engine.delegates.AzokleHistoryDelegate
import com.azokle.search.engine.delegates.AzokleNavigationDelegate
import com.azokle.search.engine.delegates.AzoklePermissionDelegate
import com.azokle.search.engine.delegates.AzokleProgressDelegate
import com.azokle.search.engine.delegates.AzokleScrollDelegate
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ProgressDelegate.SecurityInformation
import org.mozilla.geckoview.GeckoView

data class DownloadConfirmationPayload(
    val url: String,
    val filename: String,
    val mimeType: String,
    val contentLength: Long,
    val headers: Map<String, String>? = null,
    val isPrivate: Boolean = false,
    val isTor: Boolean = false,
    val stagedFilePath: String? = null
)

/**
 * Composable that renders the gecko browser view UI component.
 */
@Composable
fun GeckoBrowserView(
    url: String,
    tabId: String? = null,
    isDesktopMode: Boolean,
    isDarkMode: Boolean = false,
    isPrivate: Boolean = false,
    isTor: Boolean = false,
    isFullScreenMode: Boolean = false,
    onUrlChanged: (String) -> Unit,
    onTitleChanged: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onLoadingChanged: (Boolean) -> Unit,
    onSecurityChanged: (SecurityInformation?) -> Unit,
    onCanGoBackChanged: (Boolean) -> Unit,
    onCanGoForwardChanged: (Boolean) -> Unit,
    onScrollChanged: (Int, Int) -> Unit = { _, _ -> },
    onLinkLongPressed: (com.azokle.search.engine.ui.LinkContextTarget) -> Unit = {},
    onNewWindowRequested: (String) -> Unit = {},
    onLoadErrorChanged: (BrowserErrorType?) -> Unit = {},
    onFullScreenChanged: (Boolean) -> Unit = {},
    onPermissionPromptRequested: (SitePermissionRequest) -> Unit = {},
    onDownloadConfirmationRequested: ((DownloadConfirmationPayload) -> Unit)? = null,
    onTextSelectionChanged: ((TextSelectionPayload?) -> Unit)? = null,
    onSessionReady: (GeckoSession, GeckoView) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val runtime = remember { GeckoEngineManager.getRuntime(context) }
    val session = remember(tabId, isPrivate, isTor) {
        if (tabId != null) {
            TabManager.getOrCreateSession(tabId, context, isPrivate, isTor)
        } else {
            GeckoEngineManager.createSession(context, isPrivate, isTor)
        }
    }
    var lastLoadedUrl by remember { androidx.compose.runtime.mutableStateOf("") }
    var isCrashed by remember { androidx.compose.runtime.mutableStateOf(false) }
    var isOomKill by remember { androidx.compose.runtime.mutableStateOf(false) }

    LaunchedEffect(session, isDesktopMode) {
        GeckoEngineManager.applyDesktopMode(session, isDesktopMode)
    }

    var swipeRefreshRef by remember { androidx.compose.runtime.mutableStateOf<GeckoSwipeRefreshLayout?>(null) }

    LaunchedEffect(tabId, url) {
        swipeRefreshRef?.currentUrl = url
        swipeRefreshRef?.resetGestureState()
        if (url.isNotBlank() && !url.equals("about:blank", ignoreCase = true) && !url.equals("about:home", ignoreCase = true) && !url.equals("about:tor", ignoreCase = true)) {
            val isAlreadyLoaded = (tabId != null && TabManager.isTabLoaded(tabId, url))
            if (!isAlreadyLoaded) {
                if (tabId != null) {
                    TabManager.markTabLoaded(tabId, url)
                }
                lastLoadedUrl = url
                if (!session.isOpen) {
                    try {
                        session.open(runtime)
                    } catch (e: Exception) {
                        android.util.Log.w("GeckoBrowserView", "Session open error: ${e.message}")
                    }
                }
                try {
                    session.loadUri(url)
                } catch (e: Exception) {
                    android.util.Log.e("GeckoBrowserView", "loadUri failed: ${e.message}")
                }
            }
        }
    }

    LaunchedEffect(isFullScreenMode) {
        swipeRefreshRef?.isFullScreen = isFullScreenMode
    }

    androidx.compose.foundation.layout.Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
        factory = { ctx ->
            val nativeBgColor = if (isFullScreenMode) {
                android.graphics.Color.BLACK
            } else if (isDarkMode) {
                android.graphics.Color.parseColor("#121212")
            } else {
                android.graphics.Color.parseColor("#FFFFFF")
            }
            val swipeRefresh = GeckoSwipeRefreshLayout(ctx).apply {
                currentUrl = url
                isFullScreen = isFullScreenMode
                currentScrollY = 0
                isContentAtTop = true
                setBackgroundColor(nativeBgColor)
                setColorSchemeColors(
                    android.graphics.Color.parseColor("#38BDF8"),
                    android.graphics.Color.parseColor("#818CF8"),
                    android.graphics.Color.parseColor("#C084FC")
                )
                setProgressBackgroundColorSchemeColor(
                    if (isDarkMode) android.graphics.Color.parseColor("#27272A")
                    else android.graphics.Color.parseColor("#FFFFFF")
                )
                setOnRefreshListener {
                    if (!canTriggerRefresh()) {
                        isRefreshing = false
                        return@setOnRefreshListener
                    }
                    onLoadErrorChanged(null)
                    if (session.isOpen) {
                        try {
                            session.reload(GeckoSession.LOAD_FLAGS_NONE)
                        } catch (e: Exception) {
                            // Safe reload fallback
                        }
                        postDelayed({
                            if (isRefreshing) {
                                isRefreshing = false
                            }
                        }, 10000L)
                    } else {
                        isRefreshing = false
                    }
                }
            }
            swipeRefreshRef = swipeRefresh

            val geckoView = NestedGeckoView(ctx).apply {
                setBackgroundColor(nativeBgColor)
                visibility = android.view.View.VISIBLE
                alpha = 1f
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )

                // Initialize native media subsystem & bridge GeckoView MediaSession
                MediaPlaybackManager.initialize(ctx)
                try {
                    val allowBackgroundAudio = com.azokle.search.common.util.PreferencesManager.getInstance(ctx).isBackgroundAudioEnabled()
                    session.settings.suspendMediaWhenInactive = !allowBackgroundAudio
                } catch (e: Exception) {}
                val tabSessionId = tabId ?: session.hashCode().toString()
                session.mediaSessionDelegate = GeckoMediaSessionBridge(
                    tabId = tabSessionId,
                    isPrivate = isPrivate,
                    isTor = isTor,
                    currentUrlProvider = { lastLoadedUrl }
                )

                // 1. Navigation Delegate & Error Interceptor
                session.navigationDelegate = AzokleNavigationDelegate(
                    context = context,
                    tabId = tabId,
                    isPrivate = isPrivate,
                    isTor = isTor,
                    onUrlChanged = { newUrl ->
                        lastLoadedUrl = newUrl
                        onUrlChanged(newUrl)
                    },
                    onLoadErrorChanged = onLoadErrorChanged,
                    onCanGoBackChanged = onCanGoBackChanged,
                    onCanGoForwardChanged = onCanGoForwardChanged,
                    onNewWindowRequested = onNewWindowRequested,
                    onRefreshStateChanged = { isRefreshing ->
                        swipeRefresh.isRefreshing = isRefreshing
                    }
                )

                // 2. Content Blocking & Shield Delegate
                session.contentBlockingDelegate = AzokleContentBlockingDelegate()

                // 3. Progress & Security Delegate
                session.progressDelegate = AzokleProgressDelegate(
                    viewProvider = { this@apply },
                    swipeRefreshProvider = { swipeRefresh },
                    tabId = tabId,
                    isPrivate = isPrivate,
                    isTor = isTor,
                    onLoadingChanged = onLoadingChanged,
                    onProgressChanged = onProgressChanged,
                    onSecurityChanged = onSecurityChanged,
                    onLoadErrorChanged = onLoadErrorChanged,
                    onCrashStateReset = {
                        isCrashed = false
                        isOomKill = false
                    }
                )

                // 4. Content Delegate (Title, Fullscreen, Context Menu, Downloads, Crash Recovery, PWA)
                session.contentDelegate = AzokleContentDelegate(
                    context = context,
                    viewProvider = { this@apply },
                    swipeRefreshProvider = { swipeRefresh },
                    tabId = tabId,
                    isPrivate = isPrivate,
                    isTor = isTor,
                    currentUrlProvider = { lastLoadedUrl.ifBlank { url } },
                    onTitleChanged = onTitleChanged,
                    onFullScreenChanged = onFullScreenChanged,
                    onLinkLongPressed = onLinkLongPressed,
                    onDownloadConfirmationRequested = onDownloadConfirmationRequested,
                    onCrashStateChanged = { crashed, oom ->
                        isCrashed = crashed
                        isOomKill = oom
                    }
                )

                // 5. Scroll Delegate (Hides bottom bar when scrolling down and enables Pull-to-Refresh strictly at top)
                session.scrollDelegate = AzokleScrollDelegate(
                    swipeRefreshProvider = { swipeRefresh },
                    onScrollChanged = onScrollChanged
                )

                // 6. History Delegate (Visit tracking, redirect filtering, and back/forward stack sync)
                session.historyDelegate = AzokleHistoryDelegate(
                    tabId = tabId,
                    isPrivate = isPrivate,
                    isTor = isTor,
                    onCanGoBackChanged = onCanGoBackChanged,
                    onCanGoForwardChanged = onCanGoForwardChanged
                )

                // 7. Prompt Delegate (JavaScript alerts, confirms, prompts, HTTP Auth, Popups, Form Controls)
                // AzokleNavigationDelegate.onNewSession owns popup tab/session creation; omit onPopupRequested to avoid duplicate tabs
                session.promptDelegate = GeckoPromptDelegateImpl(
                    context = context,
                    isPrivate = isPrivate,
                    isTor = isTor,
                    hasRecentUserInteraction = { this@apply.hasRecentUserInteraction() }
                )

                // 8. Selection Action Delegate (Floating Context Menu: Copy, Cut, Paste, Select All, Share, Web Search)
                session.selectionActionDelegate = AzokleSelectionDelegate(
                    context = context,
                    isPrivate = isPrivate,
                    isTor = isTor,
                    onPermissionPromptRequested = onPermissionPromptRequested,
                    onSelectionAction = onTextSelectionChanged
                )

                // 9. Permission Delegate (Two-Tier Brave-Grade Origin Security & Hardware Access Engine)
                session.permissionDelegate = AzoklePermissionDelegate(
                    context = context,
                    isPrivate = isPrivate,
                    isTor = isTor,
                    onPermissionPromptRequested = onPermissionPromptRequested
                )

                // 10. Android Autofill Framework Integration (Bitwarden, 1Password, Google Autofill)
                // Enabled in standard browsing mode; strictly disabled in Private & Tor browsing to protect anonymity.
                val allowAutofill = !isPrivate && !isTor
                try {
                    setAutofillEnabled(allowAutofill)
                    importantForAutofill = if (allowAutofill) {
                        android.view.View.IMPORTANT_FOR_AUTOFILL_YES
                    } else {
                        android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                    }
                } catch (e: Exception) {
                    android.util.Log.w("GeckoBrowserView", "Failed to configure autofill on GeckoView: ${e.message}")
                }

                // Attach session to GeckoView & open runtime
                setSession(session)
                if (!session.isOpen) {
                    try {
                        session.open(runtime)
                    } catch (e: Exception) {
                        android.util.Log.w("GeckoBrowserView", "session already open or opening: ${e.message}")
                    }
                }

                isFocusable = true
                isFocusableInTouchMode = true
                try {
                    if (session.isOpen) {
                        session.setFocused(true)
                    }
                } catch (e: Exception) {
                    android.util.Log.w("GeckoBrowserView", "Failed focusing GeckoSession: ${e.message}")
                }

                swipeRefresh.targetNestedGeckoView = this

                onSessionReady(session, this)
            }

            swipeRefresh.addView(geckoView)
            swipeRefresh
        },
        update = { swipeRefresh ->
            val currentBgColor = if (isFullScreenMode) {
                android.graphics.Color.BLACK
            } else if (isDarkMode) {
                android.graphics.Color.parseColor("#121212")
            } else {
                android.graphics.Color.parseColor("#FFFFFF")
            }
            swipeRefresh.setBackgroundColor(currentBgColor)
            swipeRefresh.targetNestedGeckoView?.setBackgroundColor(currentBgColor)
            swipeRefresh.currentUrl = url
            swipeRefresh.isFullScreen = isFullScreenMode
            (session.selectionActionDelegate as? AzokleSelectionDelegate)?.onSelectionAction = onTextSelectionChanged

            val allowAutofill = !isPrivate && !isTor
            swipeRefresh.targetNestedGeckoView?.let { gv ->
                try {
                    gv.setAutofillEnabled(allowAutofill)
                    gv.importantForAutofill = if (allowAutofill) {
                        android.view.View.IMPORTANT_FOR_AUTOFILL_YES
                    } else {
                        android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                    }
                } catch (_: Exception) {}
            }
        },
        onRelease = { swipeRefresh ->
            try {
                swipeRefresh.removeCallbacks(null)
                (session.progressDelegate as? com.azokle.search.engine.delegates.AzokleProgressDelegate)?.release()
                (session.promptDelegate as? GeckoPromptDelegateImpl)?.dismissAllPendingDialogs()
                (session.selectionActionDelegate as? AzokleSelectionDelegate)?.onSelectionAction = null
                session.navigationDelegate = null
                session.progressDelegate = null
                session.contentDelegate = null
                session.contentBlockingDelegate = null
                session.scrollDelegate = null
                session.historyDelegate = null
                session.permissionDelegate = null
                session.promptDelegate = null
                session.selectionActionDelegate = null
                session.mediaSessionDelegate = null
                swipeRefresh.targetNestedGeckoView = null
                for (i in 0 until swipeRefresh.childCount) {
                    val child = swipeRefresh.getChildAt(i)
                    if (child is org.mozilla.geckoview.GeckoView) {
                        child.visibility = android.view.View.INVISIBLE
                        child.alpha = 0f
                        child.releaseSession()
                    }
                }
                if (tabId == null) {
                    try {
                        session.close()
                    } catch (e: Exception) {
                        android.util.Log.w("GeckoBrowserView", "Failed closing ephemeral session: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("GeckoBrowserView", "Release cleanup error: ${e.message}")
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .focusProperties { canFocus = false }
    )

    if (isCrashed) {
        BrowserCrashRecoverySurface(
            isDarkMode = isDarkMode,
            isOomKill = isOomKill,
            onRestoreTab = {
                isCrashed = false
                isOomKill = false
                try {
                    if (session.isOpen) {
                        session.reload(GeckoSession.LOAD_FLAGS_NONE)
                    } else {
                        session.open(runtime)
                        session.loadUri(url)
                    }
                } catch (e: Exception) {
                    // Safe reload fallback
                }
            },
            onCloseTab = {
                if (tabId != null) {
                    TabManager.closeTab(tabId)
                }
            }
        )
    }
    }
}

