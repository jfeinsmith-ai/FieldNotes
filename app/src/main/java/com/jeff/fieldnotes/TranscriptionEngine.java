package com.jeff.fieldnotes;

import android.content.Context;

/** Which engine "Transcribe audio" uses. ElevenLabs is the default; on-device (Vosk) is the opt-in alternative. */
enum TranscriptionEngine {
    ELEVENLABS("ElevenLabs Cloud"),
    ON_DEVICE("On-device");

    private static final String PREF = "transcription_engine";
    final String title;

    TranscriptionEngine(String title) {
        this.title = title;
    }

    static TranscriptionEngine fromPreference(String value) {
        return ON_DEVICE.name().equals(value) ? ON_DEVICE : ELEVENLABS;
    }

    static TranscriptionEngine selected(Context context) {
        return fromPreference(context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString(PREF, ""));
    }

    void select(Context context) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString(PREF, name()).apply();
    }

    /** The engine a new transcript actually uses: ElevenLabs needs a saved key, otherwise on-device. */
    static TranscriptionEngine effective(TranscriptionEngine chosen, boolean hasKey) {
        return chosen == ELEVENLABS && !hasKey ? ON_DEVICE : chosen;
    }

    static String noKeyNotice(String model) {
        return "No ElevenLabs API key is saved, so this recording was transcribed on your phone with " + model
            + ". Add a key in Settings to use ElevenLabs.";
    }

    static String limitNotice(String reason, String model) {
        return "ElevenLabs hit a usage limit (" + reason + "), so this recording was transcribed on your phone with "
            + model + " instead.";
    }
}
