package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Export audio suggests a name with the recording's local start time. */
public class AudioExportNameTest {
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final Instant START = LocalDateTime.of(2026, 12, 2, 14, 30, 5).atZone(NEW_YORK).toInstant();

    /** The pattern recording-pipeline's Audio Drop intake reads (intake/audio_drop.py, _DASHED). */
    private static final Pattern PIPELINE = Pattern.compile(
        "(?<!\\d)(\\d{4})-(\\d{2})-(\\d{2})"
            + "(?:[ _T]+(\\d{1,2})[-.:h](\\d{2})(?:[-.:m](\\d{2}))?)?"
            + "(?!\\d)");

    @Test
    public void recordingIsNamedByItsLocalStartTime() {
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05.wav", AudioExportName.of(START, NEW_YORK, true));
    }

    @Test
    public void usesTheZoneTheRecordingWasMadeIn() {
        assertEquals("Fieldnotes-audio 2026-12-02 11-30-05.wav",
            AudioExportName.of(START, ZoneId.of("America/Los_Angeles"), true));
    }

    @Test
    public void earlyMorningKeepsTwoDigitHours() {
        Instant early = LocalDateTime.of(2026, 1, 9, 7, 4, 0).atZone(NEW_YORK).toInstant();
        assertEquals("Fieldnotes-audio 2026-01-09 07-04-00.wav", AudioExportName.of(early, NEW_YORK, true));
    }

    @Test
    public void unknownStartKeepsTheOldName() {
        assertEquals("Fieldnotes-audio.wav", AudioExportName.of(START, NEW_YORK, false));
        assertEquals("Fieldnotes-audio.wav", AudioExportName.of(null, NEW_YORK, true));
        assertEquals("Fieldnotes-audio.wav", AudioExportName.of(START, null, true));
    }

    @Test
    public void thePipelineReadsTheSameTimeBack() {
        Matcher m = PIPELINE.matcher("Fieldnotes-audio 2026-12-02 14-30-05");
        assertTrue(m.find());
        assertEquals("2026", m.group(1));
        assertEquals("12", m.group(2));
        assertEquals("02", m.group(3));
        assertEquals("14", m.group(4));
        assertEquals("30", m.group(5));
        assertEquals("05", m.group(6));
    }

    @Test
    public void entryTimeUsesTheRecordingStart() {
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05.wav",
            new NoteStore.EntryTime(START, NEW_YORK, "Recorded").audioExportName());
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05.wav",
            new NoteStore.EntryTime(START, NEW_YORK, NoteStore.IMPORTED_RECORDING).audioExportName());
    }

    @Test
    public void anImportWithoutItsOwnDateIsNotStamped() {
        assertEquals("Fieldnotes-audio.wav",
            new NoteStore.EntryTime(START, NEW_YORK, "Imported").audioExportName());
    }

    @Test
    public void recordingNameGoesAfterTheTime() {
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05 Dentist visit.wav",
            AudioExportName.of(START, NEW_YORK, true, "Dentist visit"));
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05 Dentist visit.wav",
            new NoteStore.EntryTime(START, NEW_YORK, "Recorded").audioExportName("  Dentist visit\n"));
    }

    @Test
    public void blankRecordingNameKeepsTheTimeOnlyName() {
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05.wav", AudioExportName.of(START, NEW_YORK, true, "  "));
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05.wav", AudioExportName.of(START, NEW_YORK, true, null));
    }

    @Test
    public void recordingNameLosesCharactersFileSystemsReject() {
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05 Q3 plan A B what.wav",
            AudioExportName.of(START, NEW_YORK, true, "Q3: plan A/B \"what?\"..."));
    }

    @Test
    public void longRecordingNameIsCut() {
        String name = AudioExportName.of(START, NEW_YORK, true, "x".repeat(200));
        assertEquals("Fieldnotes-audio 2026-12-02 14-30-05 ".length() + 80 + ".wav".length(), name.length());
    }

    @Test
    public void undatedRecordingLeavesTheNameOut() {
        assertEquals("Fieldnotes-audio.wav",
            new NoteStore.EntryTime(START, NEW_YORK, "Imported").audioExportName("2025-01-01 checkup"));
    }

    @Test
    public void thePipelineStillReadsTheTimeWithANameAfterIt() {
        Matcher m = PIPELINE.matcher("Fieldnotes-audio 2026-12-02 14-30-05 2025-01-01 checkup");
        assertTrue(m.find());
        assertEquals("2026-12-02 14:30:05",
            m.group(1) + "-" + m.group(2) + "-" + m.group(3) + " " + m.group(4) + ":" + m.group(5) + ":" + m.group(6));
    }
}
