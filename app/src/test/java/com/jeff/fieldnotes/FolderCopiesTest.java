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
    private static final String OTHER = "content://com.android.externalstorage.documents/tree/primary%3ADownload";
    private static final String NAME = "Fieldnotes-audio 2026-12-05 09-15-00 Dentist visit.wav";
    private static final String MARKER = FOLDER + "\n" + NAME;

    @Test public void notSavedWhenNoFolderIsChosen() {
        assertFalse(FolderCopies.isSaved(MARKER, null, NAME, null));
    }

    @Test public void markerCountsWhileTheFolderCannotBeListed() {
        assertTrue(FolderCopies.isSaved(MARKER, FOLDER, NAME, null));
    }

    @Test public void markerForAnotherFolderDoesNotCount() {
        assertFalse(FolderCopies.isSaved(MARKER, OTHER, NAME, null));
        assertFalse(FolderCopies.isSaved(MARKER, OTHER, NAME, Set.of("other.wav")));
    }

    @Test public void neverSavedRecordingIsNotSaved() {
        assertFalse(FolderCopies.isSaved("", FOLDER, NAME, null));
        assertFalse(FolderCopies.isSaved("", FOLDER, NAME, Set.of()));
    }

    @Test public void savedWhenTheMarkedFileIsStillThere() {
        assertTrue(FolderCopies.isSaved(FOLDER + "\nmy own name.wav", FOLDER, NAME, Set.of("My Own Name.wav")));
    }

    @Test public void fileDeletedFromTheFolderClearsTheBadge() {
        assertFalse(FolderCopies.isSaved(FOLDER + "\nmy own name.wav", FOLDER, NAME, Set.of("unrelated.wav")));
    }

    @Test public void olderSaveFoundByItsTimeStamp() {
        assertTrue(FolderCopies.isSaved("", FOLDER, NAME, Set.of("Fieldnotes-audio 2026-12-05 09-15-00.wav")));
        assertTrue(FolderCopies.isSaved("", FOLDER, NAME, Set.of("fieldnotes-audio 2026-12-05 09-15-00 Old name (2).WAV")));
    }

    @Test public void differentTimeOrNotAudioDoesNotMatch() {
        assertFalse(FolderCopies.isSaved("", FOLDER, NAME, Set.of("Fieldnotes-audio 2026-12-05 09-15-01.wav")));
        assertFalse(FolderCopies.isSaved("", FOLDER, NAME, Set.of("Fieldnotes-audio 2026-12-05 09-15-00.md")));
        assertFalse(FolderCopies.isSaved("", FOLDER, NAME, Set.of("Fieldnotes-audio 2026-12-05 09-15-001.wav")));
    }

    @Test public void undatedRecordingNeedsTheMarker() {
        assertNull(FolderCopies.stamp(AudioExportName.UNDATED));
        assertFalse(FolderCopies.isSaved("", FOLDER, AudioExportName.UNDATED, Set.of(AudioExportName.UNDATED)));
        assertTrue(FolderCopies.isSaved(FOLDER + "\n" + AudioExportName.UNDATED, FOLDER, AudioExportName.UNDATED,
            Set.of(AudioExportName.UNDATED)));
    }

    @Test public void stampIsTheTimePartOfTheName() {
        assertEquals("fieldnotes-audio 2026-12-05 09-15-00", FolderCopies.stamp(NAME));
    }
}
