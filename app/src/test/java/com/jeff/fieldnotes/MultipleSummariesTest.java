package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** A recording keeps every summary, one per file, labeled by template; old single summaries move in safely. */
public class MultipleSummariesTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static final String MEETING = "---\ntitle: \"Summary - Budget review\"\ncreated: 2026-12-01\n"
        + "tags:\n  - meeting-notes\n  - summary\n---\n# Summary - Budget review\n\n## Key Points\n- Cut travel\n";
    private static final String CHECKLIST = "---\nfieldnotes_prompt: todo-voice-memo\n---\n## Tasks\n\n- [ ] Call the vet\n";
    private static final String VISIT = "---\ntype: visit-summary\n---\n# Visit Summary: Dr. Patel | 2026-12-01\n";

    private File recording() throws IOException {
        return temp.newFolder("1764547200000-abc");
    }

    private static void write(File file, String text) throws IOException {
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static File save(File recording, String prompt, long time, String text) throws IOException {
        File file = SummaryFiles.newFile(recording, prompt, time);
        write(file, text);
        return file;
    }

    @Test
    public void recordingWithoutSummariesListsNone() throws IOException {
        File recording = recording();
        assertTrue(SummaryFiles.list(recording).isEmpty());
        assertNull(SummaryFiles.selected(recording, SummaryFiles.list(recording)));
    }

    @Test
    public void everySummaryIsKeptAndLabeledByItsTemplateOldestFirst() throws IOException {
        File recording = recording();
        save(recording, "Mind Map.md", 2000, "# Map");
        save(recording, NoteStore.MEETING_PROMPT, 1000, MEETING);
        save(recording, "Kate - Difficult Meeting Prep.md", 3000, "# Prep");
        List<SummaryFiles.Entry> entries = SummaryFiles.list(recording);
        assertEquals(3, entries.size());
        assertEquals("Meeting Notes", entries.get(0).label);
        assertEquals("Mind Map", entries.get(1).label);
        assertEquals("Kate - Difficult Meeting Prep", entries.get(2).label);
        assertEquals("Kate - Difficult Meeting Prep.md", SummaryFiles.promptFilename(entries.get(2)));
    }

    @Test
    public void twoSummariesFromOneTemplateAreNumbered() throws IOException {
        File recording = recording();
        save(recording, NoteStore.MEETING_PROMPT, 1000, MEETING);
        save(recording, "Mind Map.md", 1500, "# Map");
        save(recording, NoteStore.MEETING_PROMPT, 2000, MEETING);
        List<SummaryFiles.Entry> entries = SummaryFiles.list(recording);
        assertEquals("Meeting Notes 1", entries.get(0).label);
        assertEquals("Mind Map", entries.get(1).label);
        assertEquals("Meeting Notes 2", entries.get(2).label);
        assertEquals("Meeting Notes", entries.get(2).template);
    }

    @Test
    public void sameMillisecondNeverOverwritesAnotherSummary() throws IOException {
        File recording = recording();
        File first = save(recording, "Mind Map.md", 5000, "first");
        File second = save(recording, "Mind Map.md", 5000, "second");
        assertFalse(first.equals(second));
        assertEquals("first", read(first));
        assertEquals(2, SummaryFiles.list(recording).size());
    }

    @Test
    public void unfinishedAndForeignFilesAreIgnored() throws IOException {
        File recording = recording();
        save(recording, "Mind Map.md", 1000, "# Map");
        write(new File(SummaryFiles.folder(recording), "2000--Mind Map.md.new"), "partial");
        write(new File(SummaryFiles.folder(recording), "notes.md"), "stray");
        write(new File(SummaryFiles.folder(recording), "3000--Empty.md"), "");
        assertEquals(1, SummaryFiles.list(recording).size());
    }

    @Test
    public void newestIsShownUntilAnotherIsChosenAndChoiceIsRemembered() throws IOException {
        File recording = recording();
        File meeting = save(recording, NoteStore.MEETING_PROMPT, 1000, MEETING);
        File map = save(recording, "Mind Map.md", 2000, "# Map");
        assertEquals(map, SummaryFiles.selected(recording, SummaryFiles.list(recording)).file);
        SummaryFiles.select(recording, meeting);
        assertEquals(meeting, SummaryFiles.selected(recording, SummaryFiles.list(recording)).file);
    }

    @Test
    public void deletingTheChosenSummaryFallsBackToTheNewest() throws IOException {
        File recording = recording();
        save(recording, NoteStore.MEETING_PROMPT, 1000, MEETING);
        File map = save(recording, "Mind Map.md", 2000, "# Map");
        save(recording, "Slides.md", 1500, "# Slides");
        SummaryFiles.select(recording, map);
        SummaryFiles.delete(SummaryFiles.selected(recording, SummaryFiles.list(recording)));
        List<SummaryFiles.Entry> left = SummaryFiles.list(recording);
        assertEquals(2, left.size());
        assertEquals("Slides", SummaryFiles.selected(recording, left).label);
    }

    @Test
    public void recordingTitleComesFromTheFirstSummarySoLaterOnesDontRenameIt() throws IOException {
        File recording = recording();
        save(recording, NoteStore.MEETING_PROMPT, 1000, MEETING);
        save(recording, "Mind Map.md", 2000, "---\ntitle: \"Summary - Mind map\"\n---\n# Map");
        SummaryFiles.Entry first = SummaryFiles.titleSource(SummaryFiles.list(recording));
        assertEquals("Budget review", SummaryMarkdown.recordingTitle(read(first.file), "Recording"));
    }

    @Test
    public void regeneratingKeepsThePlaceAndTakesTheNewTemplateName() throws IOException {
        File recording = recording();
        save(recording, NoteStore.MEETING_PROMPT, 1000, MEETING);
        save(recording, "Mind Map.md", 2000, "# Map");
        SummaryFiles.Entry old = SummaryFiles.list(recording).get(0);
        assertEquals(old.file, SummaryFiles.replacement(old, NoteStore.MEETING_PROMPT));
        File swapped = SummaryFiles.replacement(old, "Slides.md");
        assertEquals("1000--Slides.md", swapped.getName());
    }

    // --- migration of the pre-build-26 single summary.md ---

    @Test
    public void oldMeetingSummaryMovesIntoTheListUnchanged() throws IOException {
        File recording = recording();
        File legacy = new File(recording, SummaryFiles.LEGACY);
        write(legacy, MEETING);
        legacy.setLastModified(1764550000000L);
        List<SummaryFiles.Entry> entries = SummaryFiles.list(recording);
        assertEquals(1, entries.size());
        assertEquals("Meeting Notes", entries.get(0).label);
        assertEquals(MEETING, read(entries.get(0).file));
        assertEquals(1764550000000L, entries.get(0).created);
        assertFalse(legacy.exists());
        assertEquals(1, SummaryFiles.list(recording).size());
    }

    @Test
    public void oldSummariesAreLabeledByTheirContent() {
        assertEquals("To-do Voice Memo", SummaryFiles.legacyTemplate(CHECKLIST));
        assertEquals("Doctor Visit Notes", SummaryFiles.legacyTemplate(VISIT));
        assertEquals("Meeting Notes", SummaryFiles.legacyTemplate(MEETING));
        assertEquals("Summary", SummaryFiles.legacyTemplate("---\ntitle: \"Slides\"\n---\n# Slides\n"));
        assertEquals("Summary", SummaryFiles.legacyTemplate("Plain text from a custom prompt"));
    }

    @Test
    public void oldSummaryRestoredFromAnInterruptedSaveBackup() throws IOException {
        File recording = recording();
        write(new File(recording, SummaryFiles.LEGACY + ".bak"), CHECKLIST);
        List<SummaryFiles.Entry> entries = SummaryFiles.list(recording);
        assertEquals(1, entries.size());
        assertEquals(CHECKLIST, read(entries.get(0).file));
        assertFalse(new File(recording, SummaryFiles.LEGACY + ".bak").exists());
    }

    @Test
    public void blankOldSummaryIsDroppedRatherThanShownAsAnEmptyTab() throws IOException {
        File recording = recording();
        write(new File(recording, SummaryFiles.LEGACY), "  \n");
        assertTrue(SummaryFiles.list(recording).isEmpty());
        assertFalse(new File(recording, SummaryFiles.LEGACY).exists());
    }

    @Test
    public void migratedSummarySitsBeforeOnesMadeAfterIt() throws IOException {
        File recording = recording();
        File legacy = new File(recording, SummaryFiles.LEGACY);
        write(legacy, MEETING);
        legacy.setLastModified(1000);
        save(recording, "Mind Map.md", 5000, "# Map");
        List<SummaryFiles.Entry> entries = SummaryFiles.list(recording);
        assertEquals("Meeting Notes", entries.get(0).label);
        assertEquals("Mind Map", entries.get(1).label);
    }

    @Test
    public void deletingARecordingRemovesItsSummariesFolder() throws IOException {
        File recording = recording();
        write(new File(recording, "audio.wav"), "x");
        save(recording, "Mind Map.md", 1000, "# Map");
        save(recording, NoteStore.MEETING_PROMPT, 2000, MEETING);
        NoteStore.deleteRecording(recording);
        assertFalse(recording.exists());
    }
}
