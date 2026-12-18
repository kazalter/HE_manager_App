package com.hemanager.motion;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * A single opt-in, device-local identity. The authenticated payload includes the exact API base.
 */
final class SessionVault {
    private static final String ALIAS = "he.viewer.session.v1";

    private static SharedPreferences store(Context c) {
        return c.getSharedPreferences(ALIAS, Context.MODE_PRIVATE);
    }

    private static KeyStore keys() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return ks;
    }

    static synchronized void clear(Context context) {
        store(context).edit().clear().apply();
        try {
            keys().deleteEntry(ALIAS);
        } catch (Exception ignored) {
        }
    }

    static synchronized void save(Context context, String api, String account, String token)
            throws Exception {
        clear(context);
        KeyGenerator key =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        key.init(
                new KeyGenParameterSpec.Builder(
                                ALIAS,
                                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build());
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key.generateKey());
        byte[] plain =
                new JSONObject()
                        .put("api", api)
                        .put("account", account)
                        .put("access", token)
                        .toString()
                        .getBytes(StandardCharsets.UTF_8);
        byte[] sealed = cipher.doFinal(plain);
        if (!store(context)
                .edit()
                .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .putString("data", Base64.encodeToString(sealed, Base64.NO_WRAP))
                .commit()) throw new java.io.IOException("无法保存登录状态");
    }

    static synchronized JSONObject open(Context context) {
        SharedPreferences p = store(context);
        if (!p.contains("data")) return null;
        try {
            SecretKey key = (SecretKey) keys().getKey(ALIAS, null);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    new GCMParameterSpec(
                            128, Base64.decode(p.getString("iv", ""), Base64.NO_WRAP)));
            byte[] plain = cipher.doFinal(Base64.decode(p.getString("data", ""), Base64.NO_WRAP));
            return new JSONObject(new String(plain, StandardCharsets.UTF_8));
        } catch (Exception invalid) {
            clear(context);
            return null;
        }
    }
}
