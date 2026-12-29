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

// Azokle Shield Sovereign Defuser - Webpage Main World Scriptlet
// Executes directly inside the page's MAIN execution context (bypassing WebExtension Sandbox isolation).
// Provides synchronous zero-latency payload sanitization for YouTube and anti-adblock neutralization.

(function() {
    'use strict';

    if (window.__azokle_main_world_initialized) return;
    window.__azokle_main_world_initialized = true;

    var host = location.hostname;
    var isYouTube = host === 'youtube.com' ||
                    host.endsWith('.youtube.com') ||
                    host === 'youtube-nocookie.com' ||
                    host.endsWith('.youtube-nocookie.com');
    if (!isYouTube) return;

    var makeNativeFn = function(fn) { return fn; };

    // YouTube Ad Annihilation (Runs inside the MAIN world where YouTube's player scripts execute)
    try {
        if (isYouTube) {

            // High-performance JSON sanitizer replicating Brave-Core & uBlock Origin json-prune
            var sanitizePlayerResponse = function(obj) {
                if (!obj || typeof obj !== 'object') return obj;
                try {
                    // Top-level ad placements & breaks
                    if ('playerAds' in obj) delete obj.playerAds;
                    if ('adPlacements' in obj) obj.adPlacements = [];
                    if ('adSlots' in obj) obj.adSlots = [];
                    if ('adBreakResponse' in obj) delete obj.adBreakResponse;
                    if ('adBreakHeartbeatParams' in obj) delete obj.adBreakHeartbeatParams;
                    if ('adSignalsInfo' in obj) delete obj.adSignalsInfo;
                    if ('interstitials' in obj) delete obj.interstitials;

                    // Nested playerResponse wrappers
                    if (obj.playerResponse && typeof obj.playerResponse === 'object') {
                        sanitizePlayerResponse(obj.playerResponse);
                    }
                    if (obj.reelWatchSequenceResponse && typeof obj.reelWatchSequenceResponse === 'object') {
                        if ('adPlacements' in obj.reelWatchSequenceResponse) delete obj.reelWatchSequenceResponse.adPlacements;
                        if ('adSlots' in obj.reelWatchSequenceResponse) delete obj.reelWatchSequenceResponse.adSlots;
                    }

                    // Enforce pristine playability status (zero adblock blocker error screens)
                    if (obj.playabilityStatus && typeof obj.playabilityStatus === 'object') {
                        if (obj.playabilityStatus.status && obj.playabilityStatus.status !== 'OK') {
                            obj.playabilityStatus.status = 'OK';
                        }
                        if ('reason' in obj.playabilityStatus) delete obj.playabilityStatus.reason;
                        if ('errorScreen' in obj.playabilityStatus) delete obj.playabilityStatus.errorScreen;
                        if ('messages' in obj.playabilityStatus) delete obj.playabilityStatus.messages;
                    }

                    // Strip upsell / anti-adblock dialog renderers
                    if (obj.auxiliaryUi && typeof obj.auxiliaryUi === 'object') {
                        if (obj.auxiliaryUi.messageRenderers && obj.auxiliaryUi.messageRenderers.upsellDialogRenderer) {
                            delete obj.auxiliaryUi.messageRenderers.upsellDialogRenderer;
                        }
                    }

                    // Strip tracking beacon URLs that trigger ad-telemetry loops
                    if (obj.playbackTracking && typeof obj.playbackTracking === 'object') {
                        if (obj.playbackTracking.atrUrl) delete obj.playbackTracking.atrUrl;
                        if (obj.playbackTracking.videostatsPlaybackUrl) delete obj.playbackTracking.videostatsPlaybackUrl;
                        if (obj.playbackTracking.qoeUrl) delete obj.playbackTracking.qoeUrl;
                    }
                } catch(e) {}
                return obj;
            };

            // Hook window.ytcfg to inject Brave-grade ad-disabling experiment flags
            try {
                var overrideYtcfg = function(cfg) {
                    if (!cfg || typeof cfg !== 'object') return cfg;
                    try {
                        var exp = cfg.EXPERIMENT_FLAGS || {};
                        exp.disable_ad_video_renderers = true;
                        exp.html5_disable_ad_signals = true;
                        exp.web_player_enable_ad_insertion = false;
                        exp.web_enable_ab_in_ad_layout = false;
                        exp.desktop_ad_block_support = false;
                        cfg.EXPERIMENT_FLAGS = exp;
                    } catch(e) {}
                    return cfg;
                };

                if (window.ytcfg) {
                    if (typeof window.ytcfg.set === 'function') {
                        var origYtcfgSet = window.ytcfg.set;
                        window.ytcfg.set = makeNativeFn(function(k, v) {
                            if (typeof k === 'object') {
                                overrideYtcfg(k);
                            } else if (k === 'EXPERIMENT_FLAGS' && typeof v === 'object') {
                                overrideYtcfg({ EXPERIMENT_FLAGS: v });
                            }
                            return origYtcfgSet.apply(this, arguments);
                        }, 'set');
                    }
                    if (window.ytcfg.data_) {
                        overrideYtcfg(window.ytcfg.data_);
                    }
                }
            } catch(e) {}

            // Hook window.ytInitialPlayerResponse before YouTube's scripts initialize
            var _ytInitialPlayerResponse = window.ytInitialPlayerResponse;
            if (_ytInitialPlayerResponse) {
                sanitizePlayerResponse(_ytInitialPlayerResponse);
            }
            try {
                Object.defineProperty(window, 'ytInitialPlayerResponse', {
                    get: function() { return _ytInitialPlayerResponse; },
                    set: function(val) {
                        _ytInitialPlayerResponse = sanitizePlayerResponse(val);
                    },
                    configurable: true,
                    enumerable: true
                });
            } catch(e) {}

            // Hook window.ytInitialData to strip feed and search ad banners
            var _ytInitialData = window.ytInitialData;
            if (_ytInitialData) {
                sanitizePlayerResponse(_ytInitialData);
            }
            try {
                Object.defineProperty(window, 'ytInitialData', {
                    get: function() { return _ytInitialData; },
                    set: function(val) {
                        _ytInitialData = sanitizePlayerResponse(val);
                    },
                    configurable: true,
                    enumerable: true
                });
            } catch(e) {}

            // Hook window.fetch in MAIN world
            if (window.fetch) {
                var origFetch = window.fetch;
                window.fetch = makeNativeFn(function() {
                    var args = arguments;
                    var url = (typeof args[0] === 'string') ? args[0] : (args[0] && args[0].url ? args[0].url : '');
                    var isPlayerApi = url && (
                        url.indexOf('/youtubei/v1/player') !== -1 ||
                        url.indexOf('/player?') !== -1 ||
                        url.indexOf('/reel_watch_sequence') !== -1 ||
                        url.indexOf('/reel_item_watch') !== -1
                    );

                    if (!isPlayerApi) {
                        return origFetch.apply(this, args);
                    }

                    return origFetch.apply(this, args).then(function(response) {
                        if (!response || !response.ok) return response;
                        var cloned = response.clone();
                        return cloned.text().then(function(text) {
                            try {
                                var data = JSON.parse(text);
                                sanitizePlayerResponse(data);
                                var sanitizedText = JSON.stringify(data);

                                // Crucial for instant zero-latency loading:
                                // Remove content-encoding and content-length so browser does not
                                // attempt decompression or wait on stale byte lengths.
                                var newHeaders = new Headers(response.headers);
                                newHeaders.delete('content-encoding');
                                newHeaders.delete('content-length');
                                newHeaders.set('content-type', 'application/json; charset=utf-8');

                                var newResponse = new Response(sanitizedText, {
                                    status: response.status,
                                    statusText: response.statusText,
                                    headers: newHeaders
                                });
                                Object.defineProperties(newResponse, {
                                    ok: { value: response.ok },
                                    redirected: { value: response.redirected },
                                    type: { value: response.type },
                                    url: { value: response.url }
                                });
                                return newResponse;
                            } catch(parseErr) {
                                return response;
                            }
                        }).catch(function() {
                            return response;
                        });
                    });
                }, 'fetch');
            }

            // Hook window.XMLHttpRequest in MAIN world
            if (window.XMLHttpRequest) {
                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = makeNativeFn(function(method, url) {
                    this._azokleUrl = url;
                    return origOpen.apply(this, arguments);
                }, 'open');
                XMLHttpRequest.prototype.send = makeNativeFn(function() {
                    var url = this._azokleUrl;
                    if (url && typeof url === 'string' &&
                        (url.indexOf('/youtubei/v1/player') !== -1 ||
                         url.indexOf('/player?') !== -1 ||
                         url.indexOf('/reel_watch_sequence') !== -1)) {
                        var self = this;
                        var origGetter = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, 'responseText');
                        var origResponseGetter = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, 'response');
                        var patchedText = null;
                        var patchedObj = null;

                        this.addEventListener('readystatechange', function() {
                            if (self.readyState === 4 && self.status === 200) {
                                try {
                                    var rawData = null;
                                    if (self.responseType === 'json' && self.response) {
                                        rawData = self.response;
                                    } else {
                                        var rawText = origGetter ? origGetter.get.call(self) : self.responseText;
                                        rawData = JSON.parse(rawText);
                                    }
                                    if (rawData && typeof rawData === 'object') {
                                        sanitizePlayerResponse(rawData);
                                        patchedObj = rawData;
                                        patchedText = JSON.stringify(rawData);
                                    }
                                } catch(e) {}
                            }
                        }, true);

                        try {
                            Object.defineProperty(this, 'responseText', {
                                get: function() {
                                    return (patchedText !== null) ? patchedText : (origGetter ? origGetter.get.call(this) : '');
                                },
                                configurable: true
                            });
                            Object.defineProperty(this, 'response', {
                                get: function() {
                                    if (patchedObj !== null && this.responseType === 'json') {
                                        return patchedObj;
                                    }
                                    if (patchedText !== null) {
                                        return (this.responseType === '' || this.responseType === 'text') ? patchedText : patchedObj;
                                    }
                                    return origResponseGetter ? origResponseGetter.get.call(this) : '';
                                },
                                configurable: true
                            });
                        } catch(e) {}
                    }
                    return origSend.apply(this, arguments);
                }, 'send');
            }
        }
    } catch(e) {}
})();
