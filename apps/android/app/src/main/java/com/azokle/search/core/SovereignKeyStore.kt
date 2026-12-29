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

package com.azokle.search.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-Backed Cryptographic KeyStore & Sovereign Data Vault.
 * Leverages Android KeyStore, Hardware Security Modules (HSM), TEE, and StrongBox Keymaster
 * to guarantee non-exportable hardware cryptographic isolation for browser secrets.
 */
object SovereignKeyStore {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val MASTER_KEY_ALIAS = "azokle_sovereign_master_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_LENGTH = 128

    /**
     * Retrieves the or create master key.
     */
    @Synchronized
    private fun getOrCreateMasterKey(context: Context): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(MASTER_KEY_ALIAS)) {
            val entry = keyStore.getEntry(MASTER_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) {
                return entry.secretKey
            }
        }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val hasStrongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

        fun buildSpec(useStrongBox: Boolean): KeyGenParameterSpec {
            val builder = KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)

            if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                builder.setIsStrongBoxBacked(true)
            }
            return builder.build()
        }

        if (hasStrongBox) {
            try {
                keyGenerator.init(buildSpec(useStrongBox = true))
                return keyGenerator.generateKey()
            } catch (_: Throwable) {
                // Fall back to standard hardware-backed TEE Keystore if StrongBox is unavailable or busy
            }
        }

        keyGenerator.init(buildSpec(useStrongBox = false))
        return keyGenerator.generateKey()
    }

    /**
     * Authenticated AES-256-GCM Hardware-Backed Encryption.
     * Output format: [12-byte IV] + [Ciphertext with 16-byte Poly/GCM Authentication Tag]
     */
    fun encrypt(context: Context, plaintext: ByteArray): ByteArray {
        val key = getOrCreateMasterKey(context)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)

        val result = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, result, 0, iv.size)
        System.arraycopy(ciphertext, 0, result, iv.size, ciphertext.size)
        return result
    }

    /**
     * Authenticated AES-256-GCM Hardware-Backed Decryption.
     * Verifies cryptographic tag before releasing plaintext.
     */
    fun decrypt(context: Context, payload: ByteArray): ByteArray {
        if (payload.size <= GCM_IV_LENGTH) {
            throw IllegalArgumentException("Invalid payload size for AES-GCM decryption")
        }

        val key = getOrCreateMasterKey(context)
        val iv = ByteArray(GCM_IV_LENGTH)
        System.arraycopy(payload, 0, iv, 0, GCM_IV_LENGTH)

        val ciphertextLen = payload.size - GCM_IV_LENGTH
        val ciphertext = ByteArray(ciphertextLen)
        System.arraycopy(payload, GCM_IV_LENGTH, ciphertext, 0, ciphertextLen)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
        cipher.init(Cipher.DECRYPT_MODE, key, spec)

        return cipher.doFinal(ciphertext)
    }
}

/**
 * Shared fail-closed factory for Jetpack EncryptedSharedPreferences without main-thread sleep stalls
 * or unencrypted disk fallback XML files.
 */
@Suppress("DEPRECATION")
object EncryptedPrefsFactory {
    data class OpenResult(
        val prefs: android.content.SharedPreferences,
        val isEncrypted: Boolean
    )

    fun create(
        context: Context,
        fileName: String,
        logTag: String,
        onMigratedPrefs: ((android.content.SharedPreferences) -> Unit)? = null
    ): OpenResult {
        val appContext = context.applicationContext ?: context
        return try {
            val masterKey = androidx.security.crypto.MasterKey.Builder(appContext)
                .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM)
                .build()
            val encPrefs = androidx.security.crypto.EncryptedSharedPreferences.create(
                appContext,
                fileName,
                masterKey,
                androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            onMigratedPrefs?.invoke(encPrefs)
            OpenResult(encPrefs, isEncrypted = true)
        } catch (e: Exception) {
            android.util.Log.e(logTag, "Keystore unavailable ($fileName); remaining in RAM-only fail-closed mode: ${e.message}")
            OpenResult(InMemorySharedPreferences(), isEncrypted = false)
        }
    }
}

/**
 * Ephemeral in-memory SharedPreferences used strictly as a fail-closed fallback when Android Keystore is unavailable.
 */
class InMemorySharedPreferences : android.content.SharedPreferences {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Any?>()
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<android.content.SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = (map[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = key != null && map.containsKey(key)

    override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
        private val pending = HashMap<String, Any?>()
        private var clearRequested = false
        override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
        override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
        override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
        override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
        override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
        override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
        override fun clear() = apply { clearRequested = true; pending.clear() }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            val changed = mutableListOf<String>()
            if (clearRequested) {
                changed.addAll(map.keys)
                map.clear()
            }
            for ((k, v) in pending) {
                if (v == null) map.remove(k) else map[k] = v
                changed.add(k)
            }
            changed.forEach { k -> listeners.forEach { it.onSharedPreferenceChanged(this@InMemorySharedPreferences, k) } }
        }
    }

    override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.add(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.remove(listener)
    }
}
