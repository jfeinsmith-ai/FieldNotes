package com.jeff.fieldnotes;

import android.content.Context;

import java.io.IOException;

/** The ElevenLabs key. Its Keystore alias and file name are unchanged, so keys saved by earlier versions still work. */
final class ElevenLabsKey {
    static final KeyVault VAULT = new KeyVault("fieldnotes-elevenlabs", "elevenlabs-key.enc", "ElevenLabs");

    private ElevenLabsKey() {}

    static boolean configured(Context context) {
        return VAULT.configured(context);
    }

    static void save(Context context, String value) throws IOException {
        VAULT.save(context, value);
    }

    static String read(Context context) throws IOException {
        return VAULT.read(context);
    }

    static void remove(Context context) {
        VAULT.remove(context);
    }
}
