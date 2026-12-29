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

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Reusable delegate encapsulating GeckoView FilePrompt and Android runtime permission
 * ActivityResultContracts so MainActivity and PwaActivity avoid duplicating ~150 lines of host boilerplate.
 */
class ActivityPromptHostDelegate(
    private val activity: ComponentActivity
) : FilePromptHost, AndroidPermissionHost {

    private var pendingFilePrompt: Pair<GeckoSession.PromptDelegate.FilePrompt, GeckoResult<GeckoSession.PromptDelegate.PromptResponse>>? = null
    private val pendingAndroidPermissions = ConcurrentLinkedQueue<Pair<Array<String>, GeckoSession.PermissionDelegate.Callback>>()
    private var isRequestingAndroidPermission = false

    private val filePickerLauncher = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val pending = pendingFilePrompt
        pendingFilePrompt = null
        if (pending == null) return@registerForActivityResult
        val (prompt, result) = pending

        if (res.resultCode == Activity.RESULT_OK) {
            val data = res.data
            val singleUri = data?.data
            val clipData = data?.clipData
            if (clipData != null && clipData.itemCount > 0) {
                val uris = Array(clipData.itemCount) { clipData.getItemAt(it).uri }
                result.complete(prompt.confirm(activity, uris))
            } else if (singleUri != null) {
                result.complete(prompt.confirm(activity, singleUri))
            } else {
                result.complete(prompt.dismiss())
            }
        } else {
            result.complete(prompt.dismiss())
        }
    }

    private val androidPermissionsLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissionsMap ->
        val current = pendingAndroidPermissions.poll()
        if (current != null) {
            val (perms, cb) = current
            val isLocationReq = perms.any {
                it == android.Manifest.permission.ACCESS_FINE_LOCATION ||
                    it == android.Manifest.permission.ACCESS_COARSE_LOCATION
            }
            val locationOk = if (isLocationReq) {
                (permissionsMap[android.Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
                    (permissionsMap[android.Manifest.permission.ACCESS_COARSE_LOCATION] == true) ||
                    ContextCompat.checkSelfPermission(activity, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(activity, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            } else true

            val otherOk = perms.filter {
                it != android.Manifest.permission.ACCESS_FINE_LOCATION &&
                    it != android.Manifest.permission.ACCESS_COARSE_LOCATION
            }.all {
                permissionsMap[it] == true ||
                    ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED
            }

            if (locationOk && otherOk) {
                cb.grant()
            } else {
                cb.reject()
            }
        }
        isRequestingAndroidPermission = false
        processNextAndroidPermissionRequest()
    }

    override fun launchFilePicker(
        prompt: GeckoSession.PromptDelegate.FilePrompt,
        result: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>
    ) {
        pendingFilePrompt = Pair(prompt, result)
        try {
            val intent = if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.FOLDER) {
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            } else {
                Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    val types = prompt.mimeTypes?.filter { it.isNotBlank() }
                    if (!types.isNullOrEmpty()) {
                        type = types.first()
                        if (types.size > 1) {
                            putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                        }
                    } else {
                        type = "*/*"
                    }
                    if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }
            }
            filePickerLauncher.launch(Intent.createChooser(intent, "Select File"))
        } catch (e: Exception) {
            pendingFilePrompt = null
            result.complete(prompt.dismiss())
        }
    }

    override fun requestAndroidPermissions(
        permissions: Array<String>,
        callback: GeckoSession.PermissionDelegate.Callback
    ) {
        val isLocationReq = permissions.any {
            it == android.Manifest.permission.ACCESS_FINE_LOCATION ||
                it == android.Manifest.permission.ACCESS_COARSE_LOCATION
        }
        val locationSatisfied = if (isLocationReq) {
            ContextCompat.checkSelfPermission(activity, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(activity, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        } else true

        val nonLocationUngranted = permissions.filter {
            it != android.Manifest.permission.ACCESS_FINE_LOCATION &&
                it != android.Manifest.permission.ACCESS_COARSE_LOCATION &&
                ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
        }

        if (locationSatisfied && nonLocationUngranted.isEmpty()) {
            callback.grant()
            return
        }

        pendingAndroidPermissions.offer(Pair(permissions, callback))
        if (!isRequestingAndroidPermission) {
            processNextAndroidPermissionRequest()
        }
    }

    private fun processNextAndroidPermissionRequest() {
        val next = pendingAndroidPermissions.peek() ?: return
        isRequestingAndroidPermission = true
        val (perms, _) = next
        val hasLocation = ContextCompat.checkSelfPermission(activity, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(activity, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        val ungranted = perms.filter { perm ->
            if (perm == android.Manifest.permission.ACCESS_FINE_LOCATION || perm == android.Manifest.permission.ACCESS_COARSE_LOCATION) {
                !hasLocation
            } else {
                ContextCompat.checkSelfPermission(activity, perm) != PackageManager.PERMISSION_GRANTED
            }
        }.distinct()

        if (ungranted.isEmpty()) {
            val polled = pendingAndroidPermissions.poll()
            polled?.second?.grant()
            isRequestingAndroidPermission = false
            processNextAndroidPermissionRequest()
        } else {
            androidPermissionsLauncher.launch(ungranted.toTypedArray())
        }
    }
}
