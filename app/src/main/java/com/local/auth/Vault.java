package com.local.auth;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.Key;
import java.security.KeyStore;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;

final class Vault {
    private static Key key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias("vault")) {
            KeyGenerator g = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder("vault", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build());
            g.generateKey();
        }
        return ks.getKey("vault", null);
    }

    private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP); }
    private static byte[] un(String s) { return Base64.decode(s, Base64.NO_WRAP); }

    private static JSONObject seal(Key k, String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, k);
        byte[] data = c.doFinal(plain.getBytes("UTF-8"));
        return new JSONObject().put("iv", b64(c.getIV())).put("data", b64(data));
    }

    private static String open(Key k, JSONObject o) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, un(o.getString("iv"))));
        return new String(c.doFinal(un(o.getString("data"))), "UTF-8");
    }

    static JSONArray load(Context c) throws Exception {
        String s = c.getSharedPreferences("vault", 0).getString("v", null);
        return s == null ? new JSONArray() : new JSONArray(open(key(), new JSONObject(s)));
    }

    static void save(Context c, JSONArray a) throws Exception {
        if (!c.getSharedPreferences("vault", 0).edit().putString("v", seal(key(), a.toString()).toString()).commit())
            throw new IllegalStateException("تعذر الحفظ");
    }

    private static Key passKey(char[] pass, byte[] salt) throws Exception {
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
        return new SecretKeySpec(f.generateSecret(new PBEKeySpec(pass, salt, 300000, 256)).getEncoded(), "AES");
    }

    static String export(char[] pass, String plain) throws Exception {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return seal(passKey(pass, salt), plain).put("salt", b64(salt)).toString();
    }

    static JSONArray restore(char[] pass, String file) throws Exception {
        JSONObject o = new JSONObject(file);
        return new JSONArray(open(passKey(pass, un(o.getString("salt"))), o));
    }
}
