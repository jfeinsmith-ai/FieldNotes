package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Set;

/** Save audio to folder: readable folder names, and never overwriting a file already there. */
public class AudioExportFolderTest {
    private static final String NAME = "Fieldnotes-audio 2026-12-05 09-15-00 Dentist visit.wav";

    @Test public void keepsTheNameWhenTheFolderDoesNotHaveIt() {
        assertEquals(NAME, AudioExportFolder.uniqueName(NAME, Set.of("other.wav")));
    }

    @Test public void numbersASecondSaveOfTheSameRecording() {
        assertEquals("Fieldnotes-audio 2026-12-05 09-15-00 Dentist visit (2).wav",
            AudioExportFolder.uniqueName(NAME, Set.of(NAME)));
    }

    @Test public void skipsNumbersAlreadyTakenIgnoringCase() {
        assertEquals("Fieldnotes-audio 2026-12-05 09-15-00 Dentist visit (4).wav",
            AudioExportFolder.uniqueName(NAME, Set.of(NAME.toUpperCase(),
                "Fieldnotes-audio 2026-12-05 09-15-00 Dentist visit (2).wav",
                "fieldnotes-audio 2026-12-05 09-15-00 dentist visit (3).WAV")));
    }

    @Test public void numberedNameStillStartsWithTheTimeThePipelineReads() {
        String second = AudioExportFolder.uniqueName("Fieldnotes-audio 2026-12-05 09-15-00.wav",
            Set.of("Fieldnotes-audio 2026-12-05 09-15-00.wav"));
        assertEquals("Fieldnotes-audio 2026-12-05 09-15-00 (2).wav", second);
    }

    @Test public void labelsInternalStorageFolders() {
        assertEquals("Music/Fieldnotes", AudioExportFolder.label("primary:Music/Fieldnotes"));
        assertEquals("Download", AudioExportFolder.label("primary:Download/"));
        assertEquals("Internal storage", AudioExportFolder.label("primary:"));
        assertEquals("Documents/Audio", AudioExportFolder.label("home:Audio"));
    }

    @Test public void labelsSdCardsAndOtherProviders() {
        assertEquals("SD card: Recordings", AudioExportFolder.label("1A2B-3C4D:Recordings"));
        assertEquals("SD card", AudioExportFolder.label("1A2B-3C4D:"));
        assertEquals("abc123", AudioExportFolder.label("abc123"));
        assertEquals("the chosen folder", AudioExportFolder.label(""));
    }
}
