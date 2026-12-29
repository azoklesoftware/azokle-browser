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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SitePermissionsTest {

    @Test
    fun testSitePermissionTypesExist() {
        val types = SitePermissionType.values()
        assertTrue(types.contains(SitePermissionType.AUTOPLAY))
        assertTrue(types.contains(SitePermissionType.CAMERA))
        assertTrue(types.contains(SitePermissionType.MICROPHONE))
        assertTrue(types.contains(SitePermissionType.GEOLOCATION))
        assertTrue(types.contains(SitePermissionType.NOTIFICATIONS))
        assertTrue(types.contains(SitePermissionType.STORAGE_ACCESS))
    }

    @Test
    fun testSitePermissionStates() {
        assertEquals("ALLOW", SitePermissionState.ALLOW.name)
        assertEquals("BLOCK", SitePermissionState.BLOCK.name)
        assertEquals("ASK", SitePermissionState.ASK.name)
    }

    @Test
    fun testAutoplayRequiredAndroidPermissionsIsEmpty() {
        // Autoplay is a browser content permission and does not require OS-level runtime hardware permissions
        assertTrue(SitePermissionType.AUTOPLAY.requiredAndroidPermissions.isEmpty())
        assertTrue(SitePermissionType.PERSISTENT_STORAGE.requiredAndroidPermissions.isEmpty())
        assertTrue(SitePermissionType.MEDIA_KEY_SYSTEM.requiredAndroidPermissions.isEmpty())
    }

    @Test
    fun testHardwarePermissionsRequireAndroidManifestPermissions() {
        assertFalse(SitePermissionType.CAMERA.requiredAndroidPermissions.isEmpty())
        assertFalse(SitePermissionType.MICROPHONE.requiredAndroidPermissions.isEmpty())
        assertFalse(SitePermissionType.GEOLOCATION.requiredAndroidPermissions.isEmpty())
    }

    @Test
    fun testSitePermissionRequestResolution() {
        var grantCount = 0
        var denyCount = 0

        val request = SitePermissionRequest(
            host = "example.com",
            origin = "https://example.com",
            uri = "https://example.com/video",
            requestedTypes = listOf(SitePermissionType.AUTOPLAY),
            contentCallback = { result ->
                if (result == 1) grantCount++ else denyCount++
            }
        )

        request.grantContent(1)
        assertEquals(1, grantCount)
        assertEquals(0, denyCount)

        // Verify idempotency (AtomicBoolean prevents double completion)
        request.grantContent(1)
        request.reject()
        assertEquals(1, grantCount)
        assertEquals(0, denyCount)
    }

    @Test
    fun testSplitCallbacksAllowMediaAndContentResolutionOnSameRequest() {
        var contentResult = -1
        val request = SitePermissionRequest(
            host = "meet.example.com",
            origin = "https://meet.example.com",
            uri = "https://meet.example.com/room",
            requestedTypes = listOf(SitePermissionType.CAMERA, SitePermissionType.MICROPHONE),
            mediaCallback = null,
            contentCallback = { result -> contentResult = result }
        )

        // Attempting media resolution when mediaCallback is null must not prevent contentCallback resolution
        request.grantMedia(null, null)
        request.grantContent(1)
        assertEquals(1, contentResult)

        // Second grantContent call must be ignored by per-callback AtomicBoolean
        request.grantContent(2)
        assertEquals(1, contentResult)
    }
}
