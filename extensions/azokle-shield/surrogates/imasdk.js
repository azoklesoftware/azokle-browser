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

// Google IMA SDK Neutral Surrogate Mock for Video Players
(function() {
    'use strict';
    var dummyFn = function() {};
    var dummyClass = function() {
        return {
            _listeners: {},
            addEventListener: function(type, fn) {
                if (type && typeof fn === 'function') {
                    this._listeners[type] = fn;
                }
            },
            removeEventListener: function(type) {
                if (type && this._listeners) {
                    delete this._listeners[type];
                }
            },
            start: dummyFn,
            stop: dummyFn,
            destroy: dummyFn,
            init: dummyFn,
            requestAds: function() {
                var self = this;
                setTimeout(function() {
                    if (self._listeners && self._listeners['adsManagerLoaded']) {
                        self._listeners['adsManagerLoaded']({
                            getAdsManager: function() {
                                return {
                                    init: dummyFn,
                                    start: dummyFn,
                                    stop: dummyFn,
                                    destroy: dummyFn,
                                    addEventListener: dummyFn,
                                    removeEventListener: dummyFn,
                                    resize: dummyFn,
                                    collapse: dummyFn
                                };
                            }
                        });
                    }
                }, 10);
            }
        };
    };

    window.google = window.google || {};
    window.google.ima = {
        AdDisplayContainer: dummyClass,
        AdsLoader: dummyClass,
        AdsManager: dummyClass,
        AdsRequest: dummyClass,
        AdsRenderingSettings: dummyClass,
        ImaSdkSettings: {
            getInstance: function() {
                return {
                    setAutoPlayAdBreaks: dummyFn,
                    setVpaidMode: dummyFn,
                    setLocale: dummyFn,
                    setNumRedirects: dummyFn,
                    setPlayerType: dummyFn,
                    setPlayerVersion: dummyFn
                };
            }
        },
        AdErrorEvent: { Type: { AD_ERROR: 'adError' } },
        AdsManagerLoadedEvent: { Type: { ADS_MANAGER_LOADED: 'adsManagerLoaded' } },
        AdEvent: { Type: { ALL_ADS_COMPLETED: 'allAdsCompleted', COMPLETE: 'complete', CONTENT_PAUSE_REQUESTED: 'contentPauseRequested', CONTENT_RESUME_REQUESTED: 'contentResumeRequested' } },
        ViewMode: { NORMAL: 0, FULLSCREEN: 1 },
        settings: {}
    };
})();
