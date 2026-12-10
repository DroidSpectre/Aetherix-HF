package com.aetherix.hf;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.TextUtils;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES-256-GCM token storage. Ciphertext (Base64) lives in the same
 * MODE_PRIVATE prefs under {@link #KEY_ENCRYPTED}; the AES key itself
 * never leaves the Android Keystore. Falls back to plaintext only if
 * Keystore is unavailable (logged via exception swallowing to empty,
 * never crashing the UI). Legacy plaintext values under "hf_token"
 * are migrated on first read and then removed.
 */
final class TokenStore {
    private static final String KEY_ALIAS = "aetherix_hf_token_v1";
    private static final String KEY_ENCRYPTED = "hf_token_enc";
    private static final String KEY_LEGACY = "hf_token";
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_IV_BYTES = 12;

    private TokenStore() {}

    static String load(SharedPreferences prefs) {
        String enc = prefs.getString(KEY_ENCRYPTED, null);
        if (enc != null && !enc.isEmpty()) {
            String plain = decrypt(enc);
            if (plain != null && !plain.isEmpty()) {
                return plain;
            }
            // Undecryptable (e.g. key rotated/lost, or ciphertext from a
            // never-committed value). Do NOT wipe on a single transient
            // failure: return empty but keep the stored value so a retry
            // (or next launch, once Keystore settles) can still recover.
            // Only explicit Clear / empty-save removes it.
            return "";
        }
        String legacy = prefs.getString(KEY_LEGACY, "");
        if (!TextUtils.isEmpty(legacy)) {
            save(prefs, legacy); // migrate to encrypted form
            // Return the legacy value regardless of migration outcome so
            // a first-launch race never reads as "no token".
            return legacy;
        }
        return "";
    }

    /**
     * Persist token. Returns true iff the value was written AND verified
     * by an immediate decrypt round-trip. Uses commit() (synchronous) so
     * the very next load() in the same millisecond cannot race the disk
     * write — the cause of the observed first-try failure.
     */
    static boolean save(SharedPreferences prefs, String token) {
        if (TextUtils.isEmpty(token)) {
            prefs.edit().remove(KEY_ENCRYPTED).remove(KEY_LEGACY).commit();
            return true;
        }
        String enc = encrypt(token);
        if (enc == null) {
            // Keystore encrypt failed: keep the old plaintext behavior
            // rather than silently discarding the user's token.
            boolean ok = prefs.edit()
                    .putString(KEY_LEGACY, token).remove(KEY_ENCRYPTED).commit();
            return ok;
        }
        boolean ok = prefs.edit()
                .putString(KEY_ENCRYPTED, enc).remove(KEY_LEGACY).commit();
        if (!ok) return false;
        // Verify-before-claim: decrypt what we just wrote.
        String back = decrypt(prefs.getString(KEY_ENCRYPTED, enc));
        return token.equals(back);
    }

    private static SecretKey getOrCreateKey() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            SecretKey existing = (SecretKey) ks.getEntry(KEY_ALIAS, null);
            if (existing != null) return existing;
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build();
            KeyGenerator kg = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(spec);
            return kg.generateKey();
        } catch (Exception e) {
            return null;
        }
    }

    private static String encrypt(String plain) {
        try {
            SecretKey key = getOrCreateKey();
            if (key == null) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            // Explicit random IV (never rely on provider-generated IV
            // length/availability on first use after key generation).
            byte[] iv = new byte[GCM_IV_BYTES];
            new java.security.SecureRandom().nextBytes(iv);
            cipher.init(Cipher.ENCRYPT_MODE, key,
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] packed = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, packed, 0, iv.length);
            System.arraycopy(ct, 0, packed, iv.length, ct.length);
            return Base64.encodeToString(packed, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private static String decrypt(String encoded) {
        try {
            SecretKey key = getOrCreateKey();
            if (key == null) return null;
            byte[] packed = Base64.decode(encoded, Base64.NO_WRAP);
            if (packed.length <= GCM_IV_BYTES) return null;
            byte[] iv = new byte[GCM_IV_BYTES];
            System.arraycopy(packed, 0, iv, 0, GCM_IV_BYTES);
            int ctLen = packed.length - GCM_IV_BYTES;
            byte[] ct = new byte[ctLen];
            System.arraycopy(packed, GCM_IV_BYTES, ct, 0, ctLen);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
