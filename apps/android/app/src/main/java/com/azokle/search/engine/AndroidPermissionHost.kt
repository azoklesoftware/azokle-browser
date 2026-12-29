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

import org.mozilla.geckoview.GeckoSession

/**
 * Interface implemented by host Activities (MainActivity, PwaActivity)
 * that can request Android runtime permissions on behalf of GeckoView sessions.
 */
interface AndroidPermissionHost {
    fun requestAndroidPermissions(
        permissions: Array<String>,
        callback: GeckoSession.PermissionDelegate.Callback
    )
}
