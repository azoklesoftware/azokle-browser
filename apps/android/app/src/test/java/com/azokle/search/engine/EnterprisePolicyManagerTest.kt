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

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EnterprisePolicyManagerTest {

    @Before
    fun setUp() {
        EnterprisePolicyManager.resetForTest()
    }

    @After
    fun tearDown() {
        EnterprisePolicyManager.resetForTest()
    }

    @Test
    fun testDomainBlocklistMatchingUsesProductionPolicyManager() {
        EnterprisePolicyManager.applyPoliciesForTest(
            managed = true,
            disablePrivate = true,
            dohProvider = "quad9",
            homeUrl = "https://intranet.corp",
            blocked = setOf("MALICIOUS.COM", " gambling.org ")
        )

        assertTrue(EnterprisePolicyManager.isEnterpriseManaged())
        assertTrue(EnterprisePolicyManager.isPrivateBrowsingDisabled())
        assertEquals("quad9", EnterprisePolicyManager.getEnforcedDoh())
        assertEquals("https://intranet.corp", EnterprisePolicyManager.getEnforcedHomeUrl())

        assertTrue(EnterprisePolicyManager.isDomainBlockedByPolicy("malicious.com"))
        assertTrue(EnterprisePolicyManager.isDomainBlockedByPolicy("SUB.MALICIOUS.COM"))
        assertTrue(EnterprisePolicyManager.isDomainBlockedByPolicy("deep.sub.gambling.org"))
        assertFalse(EnterprisePolicyManager.isDomainBlockedByPolicy("safe-site.com"))
        assertFalse(EnterprisePolicyManager.isDomainBlockedByPolicy("notmalicious.com"))
        assertFalse(EnterprisePolicyManager.isDomainBlockedByPolicy(""))
    }

    @Test
    fun testResetClearsAllPoliciesSafely() {
        EnterprisePolicyManager.applyPoliciesForTest(
            managed = true,
            disablePrivate = true,
            dohProvider = "cloudflare",
            homeUrl = "https://corp.local",
            blocked = setOf("blocked.example")
        )

        EnterprisePolicyManager.resetForTest()

        assertFalse(EnterprisePolicyManager.isEnterpriseManaged())
        assertFalse(EnterprisePolicyManager.isPrivateBrowsingDisabled())
        assertNull(EnterprisePolicyManager.getEnforcedDoh())
        assertNull(EnterprisePolicyManager.getEnforcedHomeUrl())
        assertFalse(EnterprisePolicyManager.isDomainBlockedByPolicy("blocked.example"))
    }
}
