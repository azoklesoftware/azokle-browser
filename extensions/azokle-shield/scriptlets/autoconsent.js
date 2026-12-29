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

// Azokle AutoConsent Sovereign Scriptlet
// Automatically detects Consent Management Platforms (CMPs) and rejects tracking cookies
// Suppresses annoying cookie banners (OneTrust, Didomi, Cookiebot, TrustArc, Quantcast Choice)

(function() {
    'use strict';

    // Top-level frames only; Gecko CookieBannerService handles primary banner suppression natively
    if (window.self !== window.top) return;
    if (window.__azokle_autoconsent_initialized) return;
    window.__azokle_autoconsent_initialized = true;

    function findAndClickRejectButton() {
        var oneTrustReject = document.querySelector('#onetrust-reject-all-handler, .ot-pc-refuse-all-handler');
        if (oneTrustReject && isElementVisible(oneTrustReject)) {
            oneTrustReject.click();
            hideElement('#onetrust-consent-sdk');
            unlockScroll();
            return true;
        }

        var cookiebotReject = document.querySelector('#CybotCookiebotDialogBodyLevelButtonLevelOptinDeclineAll, #CybotCookiebotDialogBodyButtonDecline');
        if (cookiebotReject && isElementVisible(cookiebotReject)) {
            cookiebotReject.click();
            hideElement('#CybotCookiebotDialog');
            unlockScroll();
            return true;
        }

        var didomiDisagree = document.querySelector('#didomi-notice-disagree-button, .didomi-continue-without-agreeing, button[id*="didomi-notice-disagree"]');
        if (didomiDisagree && isElementVisible(didomiDisagree)) {
            didomiDisagree.click();
            hideElement('#didomi-host');
            unlockScroll();
            return true;
        }

        var qcReject = document.querySelector('.qc-cmp2-summary-buttons button[mode="secondary"], button.qc-cmp2-button[mode="secondary"]');
        if (qcReject && isElementVisible(qcReject)) {
            qcReject.click();
            hideElement('.qc-cmp2-container');
            unlockScroll();
            return true;
        }

        var trustArcReject = document.querySelector('.trustarc-banner button.reject, #truste-consent-required');
        if (trustArcReject && isElementVisible(trustArcReject)) {
            trustArcReject.click();
            hideElement('.trustarc-banner-container, #truste-consent-track');
            unlockScroll();
            return true;
        }

        return false;
    }

    function isElementVisible(el) {
        return !!(el && el.offsetWidth > 0 && el.offsetHeight > 0);
    }

    function hideElement(selector) {
        try {
            var el = document.querySelector(selector);
            if (el) {
                el.style.setProperty('display', 'none', 'important');
                el.style.setProperty('visibility', 'hidden', 'important');
            }
        } catch(e) {}
    }

    function unlockScroll() {
        try {
            if (document.documentElement) {
                document.documentElement.style.removeProperty('overflow');
                document.documentElement.classList.remove('modal-open', 'ot-modal-open', 'didomi-popup-open');
            }
            if (document.body) {
                document.body.style.removeProperty('overflow');
                document.body.classList.remove('modal-open', 'ot-modal-open', 'didomi-popup-open');
            }
        } catch(e) {}
    }

    function runBoundedPass() {
        if (!findAndClickRejectButton()) {
            setTimeout(findAndClickRejectButton, 1200);
        }
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', runBoundedPass, { once: true });
    } else {
        runBoundedPass();
    }
})();
