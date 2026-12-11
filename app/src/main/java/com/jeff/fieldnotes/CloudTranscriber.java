package com.jeff.fieldnotes;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/** A cloud speech-to-text service that transcribes a saved recording with the user's own API key. */
interface CloudTranscriber {
    Transcript transcribe(File audio, String key, boolean speakers, List<String> terms, Consumer<String> status)
        throws IOException;

    /** Stops the request from another thread; the blocked call then fails. */
    void cancel();

    /**
     * A usage, quota, credit or rate limit on the cloud account. Fieldnotes falls back to on-device transcription and
     * tells the user why.
     */
    class UsageLimit extends UserError {
        final String reason;

        UsageLimit(String provider, String reason) {
            super(provider + " hit a usage limit (" + reason + ").");
            this.reason = reason;
        }
    }
}
