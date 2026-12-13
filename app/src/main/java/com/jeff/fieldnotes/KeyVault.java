package com.jeff.fieldnotes;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * An API key encrypted with its own AES-GCM key from the Android Keystore. The ciphertext lives in the no-backup
 * directory, so it never leaves the phone in a backup or an export, and the Keystore key can't be read out at all.
 */
final class KeyVault {
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    /** The ElevenLabs key. Its alias and file name are unchanged, so keys saved by earlier versions still work. */
    static final KeyVault ELEVENLABS = new KeyVault("fieldnotes-elevenlabs", "elevenlabs-key.enc", "ElevenLabs");
    /** The AssemblyAI key, stored the same way with its own Keystore key. */
    static final KeyVault ASSEMBLYAI = new KeyVault("fieldnotes-assemblyai", "assemblyai-key.enc", "AssemblyAI");
    final String alias;
    final String filename;
    final String service;

    KeyVault(String alias, String filename, String service) {
        this.alias = alias;
        this.filename = filename;
        this.service = service;
    }

    private File file(Context context) {
        return new File(context.getNoBackupFilesDir(), filename);
    }

    boolean configured(Context context) {
        return file(context).isFile();
    }

    static boolean validKey(String value) {
        return value.matches("[!-~]{1,512}");
    }

    void save(Context context, String value) throws IOException {
        if (!validKey(value)) throw new IOException("Enter the API key without spaces.");
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secret(true));
            NoteStore.write(file(context), encode(cipher.getIV()) + "\n"
                + encode(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8))));
        } catch (GeneralSecurityException error) {
            throw new IOException("Could not encrypt the API key.");
        }
    }

    String read(Context context) throws IOException {
        String[] stored = NoteStore.read(file(context)).split("\n", -1);
        if (stored.length != 2) throw new UserError("Add your " + service + " API key in Settings.");
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secret(false), new GCMParameterSpec(128, Base64.decode(stored[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(stored[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            throw new UserError("Could not unlock the " + service + " key. Enter it again in Settings.");
        }
    }

    void remove(Context context) {
        new android.util.AtomicFile(file(context)).delete();
    }

    private static String encode(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    private SecretKey secret(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(alias)) return (SecretKey) store.getKey(alias, null);
        if (!create) throw new GeneralSecurityException("Device key missing");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return generator.generateKey();
    }
}
