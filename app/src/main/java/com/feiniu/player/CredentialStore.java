package com.feiniu.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Optional "remember password" storage. The password is encrypted with an AES-256-GCM key that
 * lives in the Android Keystore; only the ciphertext and IV are kept in SharedPreferences. The
 * plaintext password is never written to disk, logged, or exported.
 */
public final class CredentialStore {
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "feiniu_password_key";
    private static final String PREFS = "feiniu_credentials";
    private static final String KEY_REMEMBER = "remember";
    private static final String KEY_CIPHER = "password_cipher";
    private static final String KEY_IV = "password_iv";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    private CredentialStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        Key existing = keyStore.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) {
            return (SecretKey) existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build();
        generator.init(spec);
        return generator.generateKey();
    }

    /** Encrypts and saves the password. Returns false if the Keystore operation failed. */
    public static synchronized boolean savePassword(Context context, String password) {
        if (password == null) {
            return false;
        }
        try {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new SecureRandom());
            byte[] cipherText = cipher.doFinal(password.getBytes(StandardCharsets.UTF_8));
            String encodedCipher = Base64.encodeToString(cipherText, Base64.NO_WRAP);
            String encodedIv = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP);
            return prefs(context).edit()
                    .putBoolean(KEY_REMEMBER, true)
                    .putString(KEY_CIPHER, encodedCipher)
                    .putString(KEY_IV, encodedIv)
                    .commit();
        } catch (Exception e) {
            return false;
        }
    }

    /** Returns the saved password, or an empty string when none is saved or decryption fails. */
    public static synchronized String loadPassword(Context context) {
        SharedPreferences preferences = prefs(context);
        if (!preferences.getBoolean(KEY_REMEMBER, false)) {
            return "";
        }
        String encodedCipher = preferences.getString(KEY_CIPHER, "");
        String encodedIv = preferences.getString(KEY_IV, "");
        if (encodedCipher.isEmpty() || encodedIv.isEmpty()) {
            return "";
        }
        try {
            KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
            keyStore.load(null);
            Key key = keyStore.getKey(KEY_ALIAS, null);
            if (!(key instanceof SecretKey)) {
                clear(context);
                return "";
            }
            byte[] cipherText = Base64.decode(encodedCipher, Base64.NO_WRAP);
            byte[] iv = Base64.decode(encodedIv, Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, (SecretKey) key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
        } catch (Exception e) {
            // Key invalidated or corrupt data: drop it and fall back to an empty password field.
            clear(context);
            return "";
        }
    }

    public static synchronized boolean isRemembered(Context context) {
        SharedPreferences preferences = prefs(context);
        return preferences.getBoolean(KEY_REMEMBER, false)
                && !preferences.getString(KEY_CIPHER, "").isEmpty();
    }

    /** Removes the encrypted password, the flag and the Keystore key. */
    public static synchronized void clear(Context context) {
        prefs(context).edit()
                .remove(KEY_REMEMBER)
                .remove(KEY_CIPHER)
                .remove(KEY_IV)
                .commit();
        try {
            KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
            keyStore.load(null);
            if (keyStore.containsAlias(KEY_ALIAS)) {
                keyStore.deleteEntry(KEY_ALIAS);
            }
        } catch (Exception ignored) {
            // The ciphertext is already gone; a leftover Keystore key is harmless.
        }
    }
}
