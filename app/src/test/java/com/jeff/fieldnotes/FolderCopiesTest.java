package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Set;

/** The "Saved to folder" badge on the recordings list. */
public class FolderCopiesTest {
    private static final String FOLDER = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FFieldnotes";
    private static final String NAME = "Fieldnotes-audio 2026-12-05 09-15-00 Dentist visit.wav";
    private static final String MARKER = FOLDER + "\n" + NAME;

    @Test public void neverSavedRecordingIsNotSaved() {
        assertFalse(FolderCopies.isSaved(""));
        assertFalse(FolderCopies.isSaved(null));
        assertFalse(FolderCopies.isSaved("  \n"));
    }

    @Test public void markedRecordingStaysSaved() {
        // Saved once means saved for good: the folder isn't consulted, so a file moved out
        // of it, a folder that can't be listed, or another folder chosen since changes nothing.
        assertTrue(FolderCopies.isSaved(MARKER));
    }

    @Test public void olderSaveFoundByItsTimeStamp() {
        assertEquals("Fieldnotes-audio 2026-12-05 09-15-00.wav",
            FolderCopies.olderSave(NAME, Set.of("Fieldnotes-audio 2026-12-05 09-15-00.wav")));
        assertEquals("fieldnotes-audio 2026-12-05 09-15-00 Old name (2).WAV",
            FolderCopies.olderSave(NAME, Set.of("fieldnotes-audio 2026-12-05 09-15-00 Old name (2).WAV")));
    }

    @Test public void noOlderSaveWhenTheFolderCannotBeListedOrIsEmpty() {
        assertNull(FolderCopies.olderSave(NAME, null));
        assertNull(FolderCopies.olderSave(NAME, Set.of()));
    }

    @Test public void differentTimeOrNotAudioDoesNotMatch() {
        assertNull(FolderCopies.olderSave(NAME, Set.of("Fieldnotes-audio 2026-12-05 09-15-01.wav")));
        assertNull(FolderCopies.olderSave(NAME, Set.of("Fieldnotes-audio 2026-12-05 09-15-00.md")));
        assertNull(FolderCopies.olderSave(NAME, Set.of("Fieldnotes-audio 2026-12-05 09-15-001.wav")));
    }

    @Test public void undatedRecordingNeedsTheMarker() {
        assertNull(FolderCopies.stamp(AudioExportName.UNDATED));
        assertNull(FolderCopies.olderSave(AudioExportName.UNDATED, Set.of(AudioExportName.UNDATED)));
    }

    @Test public void stampIsTheTimePartOfTheName() {
        assertEquals("fieldnotes-audio 2026-12-05 09-15-00", FolderCopies.stamp(NAME));
    }
}
