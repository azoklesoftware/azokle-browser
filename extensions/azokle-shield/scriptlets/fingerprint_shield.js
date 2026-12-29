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

// Azokle WebKit Input Compatibility Helper
// Fingerprinting, WebRTC host ICE suppression, and hardware concurrency resistance
// are enforced natively at the Gecko engine layer via GeckoConfigManager.

(function() {
    'use strict';

    if (window.__azokle_fp_shield_active) return;
    window.__azokle_fp_shield_active = true;

    // Input Search Event Dispatcher for WebKit compatibility
    try {
        document.addEventListener('keydown', function(event) {
            if (event.key === 'Enter' && event.target && event.target.tagName === 'INPUT' && event.target.type === 'search') {
                var searchEvt = new CustomEvent('search', { bubbles: true, cancelable: true });
                event.target.dispatchEvent(searchEvt);
            }
        }, true);
    } catch (e) {}
})();
