package com.jeff.fieldnotes;

import android.content.Context;

/**
 * Which engine "Transcribe audio" uses. ElevenLabs is the default; AssemblyAI is the other cloud choice, and
 * on-device (Vosk) is the private, offline alternative.
 */
enum TranscriptionEngine {
    ELEVENLABS("ElevenLabs Cloud", "ElevenLabs"),
    ASSEMBLYAI("AssemblyAI Cloud", "AssemblyAI"),
    ON_DEVICE("On-device", "");

    private static final String PREF = "transcription_engine";
    final String title;
    /** The company name used in messages, empty for on-device. */
    final String provider;

    TranscriptionEngine(String title, String provider) {
        this.title = title;
        this.provider = provider;
    }

    boolean cloud() {
        return this != ON_DEVICE;
    }

    /** Where this engine's API key is stored, or null for on-device. */
    KeyVault vault() {
        switch (this) {
            case ELEVENLABS: return KeyVault.ELEVENLABS;
            case ASSEMBLYAI: return KeyVault.ASSEMBLYAI;
            default: return null;
        }
    }

    CloudTranscriber newRequest() {
        if (this == ASSEMBLYAI) return new AssemblyAiTranscription();
        if (this == ELEVENLABS) return new ElevenLabsTranscription();
        throw new IllegalStateException("On-device is not a cloud engine");
    }

    /** Words allowed in one keyterm by this engine. */
    int keytermWords() {
        return this == ASSEMBLYAI ? AssemblyAiTranscription.KEYTERM_WORDS : 5;
    }

    static TranscriptionEngine[] cloudEngines() {
        return new TranscriptionEngine[]{ELEVENLABS, ASSEMBLYAI};
    }

    static TranscriptionEngine fromPreference(String value) {
        if (ON_DEVICE.name().equals(value)) return ON_DEVICE;
        if (ASSEMBLYAI.name().equals(value)) return ASSEMBLYAI;
        return ELEVENLABS;
    }

    static TranscriptionEngine selected(Context context) {
        return fromPreference(AppSettings.prefs(context).getString(PREF, ""));
    }

    void select(Context context) {
        AppSettings.prefs(context).edit().putString(PREF, name()).apply();
    }

    /** The engine a new transcript actually uses: a cloud engine needs a saved key, otherwise on-device. */
    static TranscriptionEngine effective(TranscriptionEngine chosen, boolean hasKey) {
        return chosen.cloud() && !hasKey ? ON_DEVICE : chosen;
    }

    static String noKeyNotice(String model) {
        return ELEVENLABS.noKeyNoticeFor(model);
    }

    String noKeyNoticeFor(String model) {
        return "No " + provider + " API key is saved, so this recording was transcribed on your phone with " + model
            + ". Add a key in Settings to use " + provider + ".";
    }

    static String limitNotice(String reason, String model) {
        return ELEVENLABS.limitNoticeFor(reason, model);
    }

    String limitNoticeFor(String reason, String model) {
        return provider + " hit a usage limit (" + reason + "), so this recording was transcribed on your phone with "
            + model + " instead.";
    }
}
