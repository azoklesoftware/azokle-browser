// Copyright (c) 2026 The Azokle Authors.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

use argon2::{password_hash::rand_core::OsRng, Algorithm, Argon2, Params, Version};
use chacha20poly1305::{
    aead::{Aead, AeadCore, KeyInit},
    ChaCha20Poly1305, Nonce,
};
use thiserror::Error;
use zeroize::{Zeroize, ZeroizeOnDrop};

/// Errors occurring during cryptographic operations in the Azokle Vault.
#[derive(Error, Debug)]
pub enum VaultCryptoError {
    #[error("Encryption failed")]
    EncryptionError,
    #[error("Decryption failed / invalid authentication tag")]
    DecryptionError,
    #[error("Key derivation failed: {0}")]
    KdfError(String),
}

/// Secure container for 256-bit symmetric encryption keys.
///
/// Implements [`Zeroize`] and [`ZeroizeOnDrop`] to guarantee memory is overwritten
/// with zeros when dropped, mitigating key leakage via memory dumps or cold-boot attacks.
#[derive(Zeroize, ZeroizeOnDrop)]
pub struct SecretKey([u8; 32]);

impl SecretKey {
    /// Wraps a raw 32-byte key array.
    pub fn new(key: [u8; 32]) -> Self {
        Self(key)
    }

    /// Accesses the underlying 32-byte key slice.
    pub fn as_bytes(&self) -> &[u8; 32] {
        &self.0
    }
}

/// Core cryptographic operations provider for the secure storage vault.
pub struct VaultCrypto;

impl VaultCrypto {
    /// Derives a 256-bit [`SecretKey`] from a user passphrase and cryptographic salt.
    ///
    /// # Cryptographic Parameters:
    /// - Algorithm: Argon2id (v0x13), combining data-dependent and data-independent memory passes.
    /// - Memory Cost: 64 MiB (65,536 KiB) to defeat GPU/ASIC parallel brute-force crackers.
    /// - Iterations: 3 time passes.
    /// - Parallelism: 4 threads.
    /// - Salt: Enforces a strict minimum of 16 cryptographically random bytes.
    pub fn derive_key(passphrase: &str, salt: &[u8]) -> Result<SecretKey, VaultCryptoError> {
        if salt.len() < 16 {
            return Err(VaultCryptoError::KdfError(
                "Salt must be at least 16 bytes for sovereign security.".to_string(),
            ));
        }

        // Pinned Parameters: 64 MiB memory cost, 3 time iterations, 4 parallelism threads
        let params = Params::new(65536, 3, 4, Some(32))
            .map_err(|e| VaultCryptoError::KdfError(e.to_string()))?;
        let argon2 = Argon2::new(Algorithm::Argon2id, Version::V0x13, params);

        let mut key = [0u8; 32];
        if let Err(e) = argon2.hash_password_into(passphrase.as_bytes(), salt, &mut key) {
            key.zeroize();
            return Err(VaultCryptoError::KdfError(e.to_string()));
        }
        let secret = SecretKey::new(key);
        key.zeroize();
        Ok(secret)
    }

    /// Encrypts plaintext bytes using ChaCha20-Poly1305 authenticated encryption (AEAD).
    ///
    /// Generates a fresh 96-bit (12-byte) CSPRNG nonce for every invocation.
    ///
    /// # Wire Format:
    /// `[12-byte Nonce] || [Ciphertext] || [16-byte Poly1305 MAC Tag]`
    /// Encrypts plaintext using ChaCha20-Poly1305 with authenticated associated data (AAD).
    ///
    /// AZK-LOW-08: Binds context metadata (e.g. account domain, user id) to the ciphertext
    /// tag, cryptographically preventing record-swapping and cut-and-paste tampering attacks.
    pub fn encrypt_with_aad(
        key: &SecretKey,
        plaintext: &[u8],
        aad: &[u8],
    ) -> Result<Vec<u8>, VaultCryptoError> {
        let cipher = ChaCha20Poly1305::new(key.as_bytes().into());
        let nonce = ChaCha20Poly1305::generate_nonce(&mut OsRng);
        let payload = chacha20poly1305::aead::Payload {
            msg: plaintext,
            aad,
        };

        let mut ciphertext = cipher
            .encrypt(&nonce, payload)
            .map_err(|_| VaultCryptoError::EncryptionError)?;

        let mut result = Vec::with_capacity(12 + ciphertext.len());
        result.extend_from_slice(nonce.as_slice());
        result.append(&mut ciphertext);
        Ok(result)
    }

    /// Decrypts a ChaCha20-Poly1305 payload and verifies the Poly1305 tag against provided AAD.
    pub fn decrypt_with_aad(
        key: &SecretKey,
        payload: &[u8],
        aad: &[u8],
    ) -> Result<Vec<u8>, VaultCryptoError> {
        if payload.len() < 12 + 16 {
            return Err(VaultCryptoError::DecryptionError);
        }

        let (nonce_bytes, ciphertext) = payload.split_at(12);
        let cipher = ChaCha20Poly1305::new(key.as_bytes().into());
        let nonce = Nonce::from_slice(nonce_bytes);
        let payload = chacha20poly1305::aead::Payload {
            msg: ciphertext,
            aad,
        };

        cipher
            .decrypt(nonce, payload)
            .map_err(|_| VaultCryptoError::DecryptionError)
    }

    /// Encrypts plaintext using ChaCha20-Poly1305 AEAD.
    pub fn encrypt(key: &SecretKey, plaintext: &[u8]) -> Result<Vec<u8>, VaultCryptoError> {
        Self::encrypt_with_aad(key, plaintext, &[])
    }

    /// Decrypts a ChaCha20-Poly1305 payload and verifies the Poly1305 authentication tag.
    pub fn decrypt(key: &SecretKey, payload: &[u8]) -> Result<Vec<u8>, VaultCryptoError> {
        Self::decrypt_with_aad(key, payload, &[])
    }
}
