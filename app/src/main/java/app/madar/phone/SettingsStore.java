package app.madar.phone;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Private provider profiles. API keys have no plaintext persistence path. */
public final class SettingsStore {
    private static final Object LOCK = new Object();
    private static final String PREFS_NAME = "app.madar.phone.settings";
    private static final String SELECTED_PROVIDER = "selected_provider";
    private static final String FOLDER_URI = "folder_uri";
    private static final String PROFILE_PREFIX = "profile.v1.";
    private static final String SECRET_PREFIX = "profile_secret.";
    private static final String KEY_ALIAS = "app.madar.phone.api_keys.v1";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int FORMAT_VERSION = 1;
    private static final int TAG_BITS = 128;
    private static final int IV_BYTES = 12;

    private final SharedPreferences prefs;
    private final Gson gson = new Gson();
    private String error = "";

    public SettingsStore(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("A context is required.");
        }
        Context application = context.getApplicationContext();
        prefs = (application == null ? context : application)
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public Config current() {
        synchronized (LOCK) {
            error = "";
            String provider;
            try {
                provider = Config.defaults(prefs.getString(SELECTED_PROVIDER, "demo")).provider;
            } catch (RuntimeException e) {
                provider = "demo";
                setError("The saved provider is unavailable; demo mode is selected. "
                        + "Stored profiles were not changed.");
            }
            return readProfile(provider);
        }
    }

    public Config profile(String provider) {
        synchronized (LOCK) {
            String normalized = Config.defaults(provider).provider;
            error = "";
            return readProfile(normalized);
        }
    }

    /**
     * Saves metadata and selection in the same committed preferences transaction.
     * An empty API key preserves an existing encrypted key. Use clearSecrets()
     * to remove keys explicitly, including keys unavailable on this device.
     */
    public void save(Config config) throws Exception {
        synchronized (LOCK) {
            if (config == null) {
                throw new IllegalArgumentException("A configuration is required.");
            }
            config.validateForStorage();
            try {
                String envelope = null;
                boolean demo = "demo".equals(config.provider);
                if (!demo && !config.apiKey.isEmpty()) {
                    // Encryption must succeed before any preferences are changed.
                    envelope = encrypt(config.provider, config.apiKey);
                }
                ProfileMetadata metadata = new ProfileMetadata();
                metadata.version = FORMAT_VERSION;
                metadata.model = config.model;
                metadata.baseUrl = config.baseUrl;
                SharedPreferences.Editor editor = prefs.edit()
                        .putString(PROFILE_PREFIX + config.provider, gson.toJson(metadata))
                        .putString(SELECTED_PROVIDER, config.provider);
                if (demo) {
                    editor.remove(SECRET_PREFIX + config.provider);
                } else if (envelope != null) {
                    editor.putString(SECRET_PREFIX + config.provider, envelope);
                }
                if (!editor.commit()) {
                    throw new IOException("Could not persist provider settings.");
                }
                error = "";
                // Retained but unreadable keys remain visible through lastError().
                if (!demo && config.apiKey.isEmpty()) {
                    readKey(config.provider);
                }
            } catch (Exception e) {
                if (error.isEmpty()) {
                    error = "Settings could not be saved securely. No plaintext key was stored.";
                }
                // Never propagate provider exception text that could contain input.
                throw new IOException(
                        "Settings could not be saved securely. Check device storage and keystore.");
            }
        }
    }

    public String folderUri() {
        synchronized (LOCK) {
            try {
                return nonNull(prefs.getString(FOLDER_URI, ""));
            } catch (ClassCastException e) {
                setError("The saved folder selection is unavailable; choose the folder again.");
                return "";
            }
        }
    }

    public void saveFolder(String uri) {
        synchronized (LOCK) {
            SharedPreferences.Editor editor = prefs.edit();
            if (uri == null || uri.trim().isEmpty()) {
                editor.remove(FOLDER_URI);
            } else {
                editor.putString(FOLDER_URI, uri.trim());
            }
            // Folder selection is nonsecret and independent of key transactions.
            editor.apply();
        }
    }

    /** Leaves model, endpoint, provider selection, and folder preferences intact. */
    public void clearSecrets() throws Exception {
        synchronized (LOCK) {
            try {
                SharedPreferences.Editor editor = prefs.edit();
                for (String name : prefs.getAll().keySet()) {
                    if (name.startsWith(SECRET_PREFIX)) {
                        editor.remove(name);
                    }
                }
                // Do not invalidate surviving ciphertext if disk persistence fails.
                if (!editor.commit()) {
                    throw new IOException("Could not remove stored API keys.");
                }
                KeyStore keyStore = openKeyStore();
                if (keyStore.containsAlias(KEY_ALIAS)) {
                    keyStore.deleteEntry(KEY_ALIAS);
                }
                error = "";
            } catch (Exception e) {
                error = "Stored API keys could not be fully cleared. Try again.";
                throw new IOException("Stored API keys could not be fully cleared. Try again.");
            }
        }
    }

    /** Nonsecret diagnostic for the latest profile read or settings operation. */
    public String lastError() {
        synchronized (LOCK) {
            return error;
        }
    }

    // All helpers below run while holding LOCK, including across store instances.
    private Config readProfile(String provider) {
        Config metadata = Config.defaults(provider);
        try {
            String json = prefs.getString(PROFILE_PREFIX + provider, null);
            if (json != null) {
                ProfileMetadata stored = gson.fromJson(json, ProfileMetadata.class);
                if (stored == null || stored.version != FORMAT_VERSION) {
                    throw new IllegalArgumentException("Unsupported profile.");
                }
                Config candidate = new Config(provider, "",
                        stored.model == null ? metadata.model : stored.model,
                        stored.baseUrl == null ? metadata.baseUrl : stored.baseUrl);
                candidate.validateForStorage();
                metadata = candidate;
            }
        } catch (RuntimeException e) {
            setError("Saved provider options are unavailable; defaults are shown. "
                    + "Stored data was not changed.");
        }
        return new Config(provider, readKey(provider), metadata.model, metadata.baseUrl);
    }

    private String readKey(String provider) {
        if ("demo".equals(provider)) {
            return "";
        }
        try {
            String envelope = prefs.getString(SECRET_PREFIX + provider, null);
            if (envelope == null) {
                return "";
            }
            return decrypt(provider, envelope);
        } catch (Exception e) {
            setError("The saved API key for " + Config.defaults(provider).displayName()
                    + " is unavailable. Re-enter it or clear stored keys. "
                    + "The encrypted value was kept.");
            return "";
        }
    }

    private String encrypt(String provider, String apiKey) throws Exception {
        SecretKey key = getEncryptionKey();
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        cipher.updateAAD(aad(provider));
        byte[] plaintext = apiKey.getBytes(StandardCharsets.UTF_8);
        try {
            byte[] ciphertext = cipher.doFinal(plaintext);
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != IV_BYTES) {
                throw new GeneralSecurityException("Unsupported GCM IV.");
            }
            KeyEnvelope envelope = new KeyEnvelope();
            envelope.version = FORMAT_VERSION;
            envelope.iv = Base64.encodeToString(iv, Base64.NO_WRAP);
            envelope.ciphertext = Base64.encodeToString(ciphertext, Base64.NO_WRAP);
            return gson.toJson(envelope);
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private String decrypt(String provider, String json) throws Exception {
        KeyEnvelope envelope = gson.fromJson(json, KeyEnvelope.class);
        if (envelope == null || envelope.version != FORMAT_VERSION
                || envelope.iv == null || envelope.ciphertext == null) {
            throw new GeneralSecurityException("Unsupported encrypted key format.");
        }
        byte[] iv = Base64.decode(envelope.iv, Base64.DEFAULT);
        byte[] ciphertext = Base64.decode(envelope.ciphertext, Base64.DEFAULT);
        if (iv.length != IV_BYTES || ciphertext.length < TAG_BITS / 8) {
            throw new GeneralSecurityException("Invalid encrypted key.");
        }
        // A read must never create or replace a missing device key.
        KeyStore keyStore = openKeyStore();
        Key storedKey = keyStore.getKey(KEY_ALIAS, null);
        if (!(storedKey instanceof SecretKey)) {
            throw new GeneralSecurityException("The device encryption key is unavailable.");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, (SecretKey) storedKey,
                new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(aad(provider));
        byte[] plaintext = cipher.doFinal(ciphertext);
        try {
            String value = new String(plaintext, StandardCharsets.UTF_8);
            if (value.isEmpty()) {
                throw new GeneralSecurityException("The saved key is empty.");
            }
            return value;
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private static SecretKey getEncryptionKey() throws Exception {
        KeyStore keyStore = openKeyStore();
        if (keyStore.containsAlias(KEY_ALIAS)) {
            Key key = keyStore.getKey(KEY_ALIAS, null);
            if (!(key instanceof SecretKey)) {
                throw new GeneralSecurityException("The device encryption key is unavailable.");
            }
            return (SecretKey) key;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,
                KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

    private static KeyStore openKeyStore() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        return keyStore;
    }

    private static byte[] aad(String provider) {
        return ("app.madar.phone.api-key.v1:" + provider).getBytes(StandardCharsets.UTF_8);
    }

    private void setError(String message) {
        error = error.isEmpty() ? message : error + " " + message;
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }

    private static final class ProfileMetadata {
        int version;
        String model;
        String baseUrl;
    }

    private static final class KeyEnvelope {
        int version;
        String iv;
        String ciphertext;
    }
}
