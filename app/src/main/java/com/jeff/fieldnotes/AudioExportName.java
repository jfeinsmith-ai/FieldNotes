package com.jeff.fieldnotes;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The file name suggested by <b>Export audio</b>. The WAV has no metadata, so the name carries
 * the recording's local start time, e.g. {@code Fieldnotes-audio 2026-12-02 14-30-05.wav}.
 * The recording pipeline on the PC reads that time back. Nothing else about the recording
 * (type, title, speakers) goes in the name. The save dialog still lets the user change it.
 */
final class AudioExportName {
    /** Used when the start time is not known, such as a WAV imported without a date. */
    static final String UNDATED = "Fieldnotes-audio.wav";
    private static final DateTimeFormatter STAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss", Locale.US);

    private AudioExportName() {}

    /**
     * @param start when recording started, or null when unknown
     * @param zone the zone the recording was made in
     * @param startKnown false when {@code start} is only an import time, not the recording time
     */
    static String of(Instant start, ZoneId zone, boolean startKnown) {
        if (start == null || zone == null || !startKnown) return UNDATED;
        return "Fieldnotes-audio " + STAMP.format(start.atZone(zone)) + ".wav";
    }
}
