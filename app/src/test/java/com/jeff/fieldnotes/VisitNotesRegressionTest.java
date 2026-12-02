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

    private static String checkedQwenNote() throws IOException {
        String checked = VisitChecks.withoutUnsupported(fixture("er-low-back-pain-qwen-output.md"),
            fixture("er-low-back-pain-transcript.txt"));
        return VisitNotesMarkdown.normalize(checked, null, DEC_1);
    }

    @Test
    public void theVisitEndsBeforeAnyAssessment() throws IOException {
        assertFalse(VisitChecks.coversAssessment(fixture("er-low-back-pain-transcript.txt")));
    }

    @Test
    public void onDeviceChecksClearInventedSectionsWithoutLosingFacts() throws IOException {
        VisitRecall recall = VisitRecall.load("er-low-back-pain-facts.tsv");
        String before = qwenNote();
        String after = checkedQwenNote();
        System.out.printf("Qwen 1.5B with on-device checks: recall %.0f%% (%d of %d), contradictions %s%n",
            recall.recall(after) * 100, recall.facts.size() - recall.missing(after).size(), recall.facts.size(),
            recall.contradicted(after));
        assertEquals(recall.missing(before), recall.missing(after));
        List<String> left = recall.contradicted(after);
        for (String invented : List.of("invented diagnosis", "invented follow-up", "invented exam", "invented plan")) {
            assertFalse(invented, left.contains(invented));
        }
        assertTrue(after, after.contains("## Key Findings and Decisions\n\n" + VisitChecks.NOT_COVERED));
        assertTrue(after.contains(VisitNotesMarkdown.NO_ACTIONS));
    }

    private static void report(String label, String note, VisitRecall recall) {
        System.out.printf("%s: recall %.0f%% (%d of %d), missing %s, contradictions %s%n", label,
            recall.recall(note) * 100, recall.facts.size() - recall.missing(note).size(), recall.facts.size(),
            recall.missing(note), recall.contradicted(note));
    }

    /** Jeff's run of the 2.3.2 test build with OpenAI gpt-6.2-astra, saved by the app (2026-12-02). */
    @Test
    public void cloudVisitNoteMeetsTheRecallTarget() throws IOException {
        VisitRecall recall = VisitRecall.load("er-low-back-pain-facts.tsv");
        String note = fixture("er-low-back-pain-cloud-visit-notes.md");
        report("Cloud Doctor Visit Notes", note, recall);
        assertTrue(recall.missing(note).toString(), recall.recall(note) >= 0.95);
        assertEquals(List.of(), recall.contradicted(note));
    }

    @Test
    public void cloudMeetingNotesAreRecorded() throws IOException {
        VisitRecall recall = VisitRecall.load("er-low-back-pain-facts.tsv");
        report("Cloud Meeting Notes", fixture("er-low-back-pain-cloud-meeting-notes.md"), recall);
    }

    /** Jeff's second simulated visit: a chest pain history that also ends before the exam (OpenAI, 2026-12-02). */
    @Test
    public void chestPainFactsAreAllInTheTranscript() throws IOException {
        VisitRecall recall = VisitRecall.load("chest-pain-facts.tsv");
        String transcript = fixture("chest-pain-transcript.txt");
        assertEquals(List.of(), recall.missing(transcript));
        assertEquals(List.of(), recall.contradicted(transcript));
    }

    @Test
    public void cloudChestPainVisitNoteMeetsTheRecallTarget() throws IOException {
        VisitRecall recall = VisitRecall.load("chest-pain-facts.tsv");
        String note = fixture("chest-pain-cloud-visit-notes.md");
        report("Cloud Doctor Visit Notes, chest pain", note, recall);
        assertTrue(recall.missing(note).toString(), recall.recall(note) >= 0.95);
        assertEquals(List.of(), recall.contradicted(note));
    }

    @Test
    public void cloudChestPainMeetingNotesAreRecorded() throws IOException {
        VisitRecall recall = VisitRecall.load("chest-pain-facts.tsv");
        report("Cloud Meeting Notes, chest pain", fixture("chest-pain-cloud-meeting-notes.md"), recall);
    }

    @Test
    public void chestPainVisitEndsBeforeAnyAssessment() throws IOException {
        assertFalse(VisitChecks.coversAssessment(fixture("chest-pain-transcript.txt")));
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
