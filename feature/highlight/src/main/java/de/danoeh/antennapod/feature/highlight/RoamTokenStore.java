package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.ProviderException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

class RoamTokenStore {
    private static final String TAG = "RoamTokenStore";
    private static final String FILE_NAME = "roam_session";
    private static final String KEY_ALIAS = "roam_session_key";
    private static final String PROVIDER = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int TAG_BITS = 128;
    private static final int KEY_BITS = 256;

    private final AtomicFile file;

    RoamTokenStore(Context context) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), FILE_NAME));
    }

    String read() {
        if (!file.getBaseFile().exists()) {
            return null;
        }
        try {
            byte[] content = file.readFully();
            int ivEnd = 1 + content[0];
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, getKey(),
                    new GCMParameterSpec(TAG_BITS, Arrays.copyOfRange(content, 1, ivEnd)));
            return new String(cipher.doFinal(content, ivEnd, content.length - ivEnd), StandardCharsets.UTF_8);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            Log.w(TAG, "Stored session is unreadable: " + e.getClass().getSimpleName());
            clear();
            return null;
        }
    }

    void save(String token) throws IOException {
        byte[] iv;
        byte[] encrypted;
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, createKey());
            iv = cipher.getIV();
            encrypted = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException | ProviderException e) {
            throw new IOException("Unable to encrypt session", e);
        }
        FileOutputStream out = file.startWrite();
        try {
            out.write(iv.length);
            out.write(iv);
            out.write(encrypted);
            file.finishWrite(out);
        } catch (IOException e) {
            file.failWrite(out);
            throw e;
        }
    }

    void clear() {
        file.delete();
    }

    private static SecretKey getKey() throws IOException, GeneralSecurityException {
        KeyStore keyStore = KeyStore.getInstance(PROVIDER);
        keyStore.load(null);
        return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
    }

    private static SecretKey createKey() throws GeneralSecurityException {
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build());
        return generator.generateKey();
    }
}
