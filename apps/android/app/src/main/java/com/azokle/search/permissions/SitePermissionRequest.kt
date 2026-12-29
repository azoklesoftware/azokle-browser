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

package com.azokle.search.permissions

import android.Manifest
import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Storage
import androidx.compose.ui.graphics.vector.ImageVector
import org.mozilla.geckoview.GeckoSession
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class SitePermissionType(
    val displayName: String,
    val description: String,
    val icon: ImageVector
) {
    CAMERA(
        displayName = "Camera",
        description = "Access camera to capture video and photos",
        icon = Icons.Default.CameraAlt
    ),
    MICROPHONE(
        displayName = "Microphone",
        description = "Access microphone to record audio",
        icon = Icons.Default.Mic
    ),
    GEOLOCATION(
        displayName = "Location",
        description = "Access your precise geographical location",
        icon = Icons.Default.LocationOn
    ),
    NOTIFICATIONS(
        displayName = "Notifications",
        description = "Send alerts, sounds, and push notifications",
        icon = Icons.Default.Notifications
    ),
    MEDIA_KEY_SYSTEM(
        displayName = "DRM Content",
        description = "Play protected digital media and DRM content",
        icon = Icons.Default.Lock
    ),
    PERSISTENT_STORAGE(
        displayName = "Persistent Storage",
        description = "Store persistent offline browsing data",
        icon = Icons.Default.Storage
    ),
    STORAGE_ACCESS(
        displayName = "Embedded Site Storage",
        description = "Allow embedded content to access first-party cookies",
        icon = Icons.Default.Storage
    ),
    AUTOPLAY(
        displayName = "Autoplay",
        description = "Allow videos with audio to play automatically",
        icon = Icons.AutoMirrored.Filled.VolumeUp
    ),
    CLIPBOARD(
        displayName = "Clipboard Access",
        description = "Read text from your clipboard",
        icon = Icons.AutoMirrored.Filled.Assignment
    ),
    SCREEN_SHARE(
        displayName = "Screen Sharing",
        description = "Capture and share your device screen",
        icon = Icons.Default.CameraAlt
    ),
    VR_AR(
        displayName = "Virtual & Augmented Reality",
        description = "Access XR headsets, motion sensors, and 3D tracking",
        icon = Icons.Default.Lock
    );

    val requiredAndroidPermissions: List<String>
        get() = when (this) {
            CAMERA -> listOf(Manifest.permission.CAMERA)
            MICROPHONE -> listOf(Manifest.permission.RECORD_AUDIO)
            GEOLOCATION -> listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.POST_NOTIFICATIONS)
            } else emptyList()
            else -> emptyList()
        }

    /**
     * Checks if android permissions exists.
     */
    fun hasAndroidPermissions(context: android.content.Context): Boolean {
        return when (this) {
            GEOLOCATION -> {
                androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            else -> requiredAndroidPermissions.all {
                androidx.core.content.ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        }
    }
}

enum class SitePermissionState {
    ALLOW,
    BLOCK,
    ASK
}

data class SitePermissionRequest(
    val id: String = UUID.randomUUID().toString(),
    val host: String,
    val origin: String = host,
    val uri: String,
    val isPrivate: Boolean = false,
    val requestedTypes: List<SitePermissionType>,
    val videoSources: Array<out GeckoSession.PermissionDelegate.MediaSource>? = null,
    val audioSources: Array<out GeckoSession.PermissionDelegate.MediaSource>? = null,
    val mediaCallback: GeckoSession.PermissionDelegate.MediaCallback? = null,
    val contentCallback: ((Int) -> Unit)? = null,
    val clipboardCallback: ((org.mozilla.geckoview.AllowOrDeny) -> Unit)? = null
) {
    private val mediaResolved = AtomicBoolean(false)
    private val contentResolved = AtomicBoolean(false)
    private val clipboardResolved = AtomicBoolean(false)

    /**
     * Executes the grant media operation.
     */
    fun grantMedia(
        video: GeckoSession.PermissionDelegate.MediaSource?,
        audio: GeckoSession.PermissionDelegate.MediaSource?
    ) {
        if (mediaCallback != null && mediaResolved.compareAndSet(false, true)) {
            try {
                mediaCallback.grant(video, audio)
            } catch (e: Exception) {
                android.util.Log.e("SitePermissionRequest", "grantMedia error: ${e.message}")
            }
        }
    }

    /**
     * Executes the grant content operation.
     */
    fun grantContent(grantValue: Int = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW) {
        if (contentCallback != null && contentResolved.compareAndSet(false, true)) {
            try {
                contentCallback.invoke(grantValue)
            } catch (e: Exception) {
                android.util.Log.e("SitePermissionRequest", "grantContent error: ${e.message}")
            }
        }
    }

    /**
     * Executes the grant clipboard operation.
     */
    fun grantClipboard(allowOrDeny: org.mozilla.geckoview.AllowOrDeny = org.mozilla.geckoview.AllowOrDeny.ALLOW) {
        if (clipboardCallback != null && clipboardResolved.compareAndSet(false, true)) {
            try {
                clipboardCallback.invoke(allowOrDeny)
            } catch (e: Exception) {
                android.util.Log.e("SitePermissionRequest", "grantClipboard error: ${e.message}")
            }
        }
    }

    /**
     * Executes the reject operation.
     */
    fun reject(denyValue: Int = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY) {
        try {
            if (mediaResolved.compareAndSet(false, true)) {
                mediaCallback?.reject()
            }
            if (contentResolved.compareAndSet(false, true)) {
                contentCallback?.invoke(denyValue)
            }
            if (clipboardResolved.compareAndSet(false, true)) {
                clipboardCallback?.invoke(org.mozilla.geckoview.AllowOrDeny.DENY)
            }
        } catch (e: Exception) {
            android.util.Log.e("SitePermissionRequest", "reject error: ${e.message}")
        }
    }
}
