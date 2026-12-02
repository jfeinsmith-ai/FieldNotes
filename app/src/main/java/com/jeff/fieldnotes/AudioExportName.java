package com.jeff.fieldnotes;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The file name suggested by <b>Export audio</b>. The WAV has no metadata, so the name carries
 * the recording's local start time, e.g. {@code Fieldnotes-audio 2026-12-02 14-30-05.wav}.
 * The recording pipeline on the PC reads that time back. A recording name set with Rename goes
 * after the time, e.g. {@code Fieldnotes-audio 2026-12-02 14-30-05 Dentist visit.wav}; the
 * time stays first so the pipeline still finds it. Type and speakers never go in the name.
 * The save dialog still lets the user change it.
 */
final class AudioExportName {
    /** Used only when the recording's entry time can't be read. */
    static final String UNDATED = "Fieldnotes-audio.wav";
    private static final DateTimeFormatter STAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss", Locale.US);

    private static final int MAX_TITLE = 80;

    private AudioExportName() {}

    /**
     * @param start the recording's entry time: when recording started, or for an import whose
     *     file had no date of its own, when it was imported. Null when unknown.
     * @param zone the zone the recording was made in
     */
    static String of(Instant start, ZoneId zone) {
        return of(start, zone, null);
    }

    /** @param title the name the user gave the recording, or null/blank for none */
    static String of(Instant start, ZoneId zone, String title) {
        if (start == null || zone == null) return UNDATED;
        String name = "Fieldnotes-audio " + STAMP.format(start.atZone(zone));
        String clean = cleanTitle(title);
        return (clean.isEmpty() ? name : name + " " + clean) + ".wav";
    }

    /** Removes characters file systems reject, joins lines, and keeps the name a sane length. */
    static String cleanTitle(String title) {
        if (title == null) return "";
        String clean = title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ")
            .replaceAll("\\s+", " ").trim();
        if (clean.length() > MAX_TITLE) clean = clean.substring(0, MAX_TITLE).trim();
        return clean.replaceAll("[ .]+$", "");
    }
}
