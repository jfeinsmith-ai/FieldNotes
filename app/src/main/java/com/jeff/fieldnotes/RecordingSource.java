package com.jeff.fieldnotes;

/** What a recording captures: the microphone, the phone's own playback (Android 10+), or both mixed together. */
enum RecordingSource {
    MICROPHONE("Recording", "Fieldnotes is recording", "Opening microphone…"),
    PHONE_AUDIO("Recording phone audio", "Fieldnotes is recording phone audio", "Starting phone audio…"),
    PHONE_AUDIO_AND_MIC("Recording phone audio + mic", "Fieldnotes is recording phone audio and the microphone",
        "Starting phone audio…");

    /** Status line on the recorder card while recording. */
    final String status;
    /** Title of the ongoing notification. */
    final String notificationTitle;
    /** Status line while the recording is starting. */
    final String starting;

    RecordingSource(String status, String notificationTitle, String starting) {
        this.status = status;
        this.notificationTitle = notificationTitle;
        this.starting = starting;
    }

    boolean phoneAudio() {
        return this != MICROPHONE;
    }

    boolean microphone() {
        return this != PHONE_AUDIO;
    }

    static RecordingSource forPhoneAudio(boolean withMicrophone) {
        return withMicrophone ? PHONE_AUDIO_AND_MIC : PHONE_AUDIO;
    }

    /** An unknown or missing name falls back to the microphone, the app's original source. */
    static RecordingSource parse(String name) {
        if (name != null) {
            for (RecordingSource source : values()) if (source.name().equals(name)) return source;
        }
        return MICROPHONE;
    }
}
