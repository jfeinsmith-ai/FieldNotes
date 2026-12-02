package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Ignore;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.List;

/**
 * Regression fixture from Jeff's first Doctor Visit Notes run (2026-12-01): a simulated 9-minute ER history for low
 * back pain that ends before the exam, and the note the on-device Qwen2.5-1.5B produced from it. Scored against the
 * visit's facts with {@link VisitRecall}. The same visit run through Meeting Notes is a second baseline; the target is at least 95% recall and no contradictions.
 */
public class VisitNotesRegressionTest {
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    private static String fixture(String name) throws IOException {
        return new String(Files.readAllBytes(Paths.get("src/test/resources/visit/" + name)), StandardCharsets.UTF_8);
    }

    private static String qwenNote() throws IOException {
        return VisitNotesMarkdown.normalize(fixture("er-low-back-pain-qwen-output.md"), null, DEC_1);
    }

    @Test
    public void everyFactIsInTheTranscriptAndNoContradictionIs() throws IOException {
        VisitRecall recall = VisitRecall.load("er-low-back-pain-facts.tsv");
        String transcript = fixture("er-low-back-pain-transcript.txt");
        assertEquals(List.of(), recall.missing(transcript));
        assertEquals(List.of(), recall.contradicted(transcript));
    }

    @Test
    public void qwenBaselineIsRecorded() throws IOException {
        VisitRecall recall = VisitRecall.load("er-low-back-pain-facts.tsv");
        String note = qwenNote();
        System.out.printf("Qwen 1.5B baseline: recall %.0f%% (%d of %d), missing %s, contradictions %s%n",
            recall.recall(note) * 100, recall.facts.size() - recall.missing(note).size(), recall.facts.size(),
            recall.missing(note), recall.contradicted(note));
        assertTrue(recall.recall(note) < 0.95);
        assertFalse(recall.contradicted(note).isEmpty());
    }

    @Test
    public void meetingNotesBaselineIsRecorded() throws IOException {
        VisitRecall recall = VisitRecall.load("er-low-back-pain-facts.tsv");
        String note = fixture("er-low-back-pain-qwen-meeting-notes.md");
        System.out.printf("Qwen 1.5B Meeting Notes baseline: recall %.0f%% (%d of %d), missing %s, contradictions %s%n",
            recall.recall(note) * 100, recall.facts.size() - recall.missing(note).size(), recall.facts.size(),
            recall.missing(note), recall.contradicted(note));
        assertTrue(recall.recall(note) < 0.95);
        assertFalse(recall.contradicted(note).isEmpty());
    }

    @Test
    public void placeholderTasksAreDropped() throws IOException {
        String note = qwenNote();
        assertFalse(note, note.contains("- [ ] None"));
        assertFalse(note.contains("### Caregiver"));
    }

    @Ignore("Known bug: on-device visit notes miss facts and contradict the transcript; target is 95% recall")
    @Test
    public void qwenNoteMeetsTheRecallTarget() throws IOException {
        VisitRecall recall = VisitRecall.load("er-low-back-pain-facts.tsv");
        String note = qwenNote();
        assertTrue(recall.missing(note).toString(), recall.recall(note) >= 0.95);
        assertEquals(List.of(), recall.contradicted(note));
    }
}
