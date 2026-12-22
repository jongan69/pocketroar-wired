package com.pocketroar.wired;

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
 * Local, platform-scoped destination storage. Keystore keys are never exported.
 * No plaintext preferences, Android backup, account sync, or diagnostic fields.
 */
final class DestinationVault {
    record Destination(String server, String key) {
        @Override public String toString() { return "Destination[redacted]"; }
    }
    private final SharedPreferences prefs;
    private final String namespace;
    DestinationVault(Context context) { this(context, "wired-destinations-v1"); }
    // A distinct namespace lets device tests use entirely disposable credentials.
    DestinationVault(Context context, String namespace) {
        this.namespace = namespace;
        prefs = context.getApplicationContext().getSharedPreferences(namespace, Context.MODE_PRIVATE);
    }
    static boolean eligible(StreamPolicy.Mode mode) { return mode != StreamPolicy.Mode.LAB; }
    private String alias(StreamPolicy.Mode mode) { return namespace + "." + mode.name(); }
    private byte[] aad(StreamPolicy.Mode mode) { return alias(mode).getBytes(StandardCharsets.UTF_8); }
    private KeyStore store() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return ks;
    }
    private SecretKey getKey(StreamPolicy.Mode mode, boolean create) throws Exception {
        KeyStore ks = store();
        java.security.Key existing = ks.getKey(alias(mode), null);
        if (existing instanceof SecretKey secret) return secret;
        if (!create) return null;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias(mode),
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
    synchronized boolean save(StreamPolicy.Mode mode, String server, String key, boolean debug) {
        if (!eligible(mode)) return false;
        try {
            StreamPolicy.endpoint(mode, server, key, debug);
            JSONObject data = new JSONObject().put("server", server.trim()).put("key", key.trim());
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getKey(mode, true));
            cipher.updateAAD(aad(mode));
            byte[] encrypted = cipher.doFinal(data.toString().getBytes(StandardCharsets.UTF_8));
            String blob = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP);
            return prefs.edit().putString(mode.name(),blob).commit();
        } catch (Exception ignored) { return false; }
    }
    synchronized Destination load(StreamPolicy.Mode mode, boolean debug) {
        if (!eligible(mode)) return null;
        try {
            String blob = prefs.getString(mode.name(), null);
            if (blob == null) return null;
            String[] parts = blob.split(":",-1);
            if (parts.length != 2) return null;
            SecretKey key = getKey(mode,false);
            if (key == null) return null;
            byte[] iv = Base64.decode(parts[0],Base64.NO_WRAP);
            if (iv.length != 12) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));
            cipher.updateAAD(aad(mode));
            JSONObject data = new JSONObject(new String(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8));
            Destination destination = new Destination(data.getString("server"),data.getString("key"));
            StreamPolicy.endpoint(mode,destination.server(),destination.key(),debug);
            return destination;
        } catch (Exception ignored) { return null; }
    }
    synchronized boolean forget(StreamPolicy.Mode mode) {
        if (!eligible(mode)) return true;
        try {
            KeyStore ks = store();
            if (ks.containsAlias(alias(mode))) ks.deleteEntry(alias(mode));
            return prefs.edit().remove(mode.name()).commit();
        } catch (Exception ignored) { return false; }
    }
}
