package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.time.LocalDate;

/**
 * Meeting Notes action-item extraction from the transcript (spec 2.2.3 punctuation,
 * 2.2.4 executive summary, 2.2.9 deadline resolution).
 */
public class MeetingNotesActionItemsTest {
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final String DOCUMENT = "---\ntitle: \"Summary - Budget review\"\ncreated: 2026-12-01\n---\n"
        + "# Summary - Budget review\n\n"
        + "## Executive Summary\n\nMr. Smith approved the plan. The budget rises next quarter.\n\n"
        + "## Action Items\n\n- [ ] Model-written item that should be replaced\n\n"
        + "## Decisions\n\n- Keep the vendor\n";

    private Transcript transcript;

    @Before
    public void setUp() {
        transcript = new Transcript("vosk-test", "test", true);
        transcript.nameSpeaker(1, "Jeff");
        transcript.nameSpeaker(2, "Dana");
    }

    private int say(int speaker, String text) {
        return say(speaker, text, 1_000L * transcript.turns.size(), false);
    }

    private int say(int speaker, String text, long startMs, boolean uncertain) {
        transcript.turns.add(new Transcript.Turn(startMs, startMs + 900, speaker, text, false, uncertain));
        return transcript.turns.size() - 1;
    }

    private String source(int turn) {
        return " <!-- fieldnotes-source:" + transcript.sourceKey(turn) + " -->";
    }

    private String actions(LocalDate date) {
        String document = TranscriptCommitments.replaceActionItems(DOCUMENT, transcript, date);
        int start = document.indexOf("## Action Items\n\n") + "## Action Items\n\n".length();
        int end = document.indexOf("\n\n## Decisions");
        return document.substring(start, end);
    }

    // --- 2.2.9: deadline resolution ---

    @Test
    public void specExampleResolvesNextMondayAndKeepsSpeakerAndSource() {
        int turn = say(1, "Thanks everyone. I’ll send the draft by next Monday.");
        assertEquals("- [ ] **Jeff:** Send the draft by next Monday. ➕ 2026-12-01 📅 2026-12-07" + source(turn), actions(DEC_1));
    }

    @Test
    public void nextWeekStaysAsText() {
        int turn = say(1, "I will send the draft next week.");
        assertEquals("- [ ] **Jeff:** Send the draft next week. #needs-date #verify-date ➕ 2026-12-01" + source(turn), actions(DEC_1));
    }

    @Test
    public void unknownRecordingDateKeepsRelativeWording() {
        int turn = say(1, "I'll send the draft by next Monday.");
        assertEquals("- [ ] **Jeff:** Send the draft by next Monday. #needs-date" + source(turn), actions(null));
    }

    @Test
    public void resolvesTomorrowAndBareWeekdays() {
        int first = say(1, "I'll call the printer tomorrow.");
        int second = say(2, "I will book the room Thursday afternoon.");
        assertEquals("- [ ] **Jeff:** Call the printer tomorrow. ➕ 2026-12-01 📅 2026-12-02" + source(first) + "\n"
            + "- [ ] **Dana:** Book the room Thursday afternoon. ➕ 2026-12-01 📅 2026-12-03" + source(second), actions(DEC_1));
    }

    // --- 2.2.3: honorifics, initials, decimals, separate commitments ---

    @Test
    public void honorificsDoNotSplitACommitment() {
        int turn = say(1, "I'll ask Mr. Smith and Dr. Jones to review the budget. Then we can close.");
        assertEquals("- [ ] **Jeff:** Ask Mr. Smith and Dr. Jones to review the budget. #needs-date ➕ 2026-12-01" + source(turn),
            actions(DEC_1));
    }

    @Test
    public void initialsDoNotSplitACommitment() {
        int turn = say(2, "I will call J. R. Smith tomorrow.");
        assertEquals("- [ ] **Dana:** Call J. R. Smith tomorrow. ➕ 2026-12-01 📅 2026-12-02" + source(turn), actions(DEC_1));
    }

    @Test
    public void decimalsDoNotSplitACommitment() {
        int turn = say(1, "I'll raise the estimate by 2.5 percent.");
        assertEquals("- [ ] **Jeff:** Raise the estimate by 2.5 percent. #needs-date ➕ 2026-12-01" + source(turn), actions(DEC_1));
    }

    @Test
    public void separateSentencesProduceSeparateItems() {
        int turn = say(1, "I'll update the deck. I will email Ms. Park the notes!");
        assertEquals("- [ ] **Jeff:** Update the deck. #needs-date ➕ 2026-12-01" + source(turn) + "\n"
            + "- [ ] **Jeff:** Email Ms. Park the notes! #needs-date ➕ 2026-12-01" + source(turn), actions(DEC_1));
    }

    @Test
    public void commitToPhrasingIsRecognized() {
        int turn = say(1, "I commit to finishing the audit");
        assertEquals("- [ ] **Jeff:** Finishing the audit. #needs-date ➕ 2026-12-01" + source(turn), actions(DEC_1));
    }

    // --- Initials and abbreviations at sentence ends ---

    @Test
    public void singleCapitalLetterAtSentenceEndStillSplitsCommitments() {
        int turn = say(1, "I'll go with plan B. We will meet Friday.");
        assertEquals("- [ ] **Jeff:** Go with plan B. #needs-date ➕ 2026-12-01" + source(turn) + "\n"
            + "- [ ] **Unassigned:** Meet Friday. ➕ 2026-12-01 📅 2026-12-04" + source(turn), actions(DEC_1));
    }

    @Test
    public void dottedAbbreviationsDoNotCutACommitmentShort() {
        int turn = say(1, "I'll check with the U.S. Embassy tomorrow.");
        assertEquals("- [ ] **Jeff:** Check with the U.S. Embassy tomorrow. ➕ 2026-12-01 📅 2026-12-02" + source(turn),
            actions(DEC_1));
    }

    @Test
    public void titlesStayWithTheirNameEvenBeforeAStarterWord() {
        int turn = say(1, "I'll call Mr. Will tomorrow.");
        assertEquals("- [ ] **Jeff:** Call Mr. Will tomorrow. ➕ 2026-12-01 📅 2026-12-02" + source(turn), actions(DEC_1));
    }

    @Test
    public void abbreviationBeforeAStarterWordEndsTheSentence() {
        int turn = say(1, "I'll call the U.S. office. We will send the forms Friday.");
        assertEquals("- [ ] **Jeff:** Call the U.S. office. #needs-date ➕ 2026-12-01" + source(turn) + "\n"
            + "- [ ] **Unassigned:** Send the forms Friday. ➕ 2026-12-01 📅 2026-12-04" + source(turn), actions(DEC_1));
    }

    @Test
    public void initialFollowedByAContractionStarterEndsTheSentence() {
        int turn = say(1, "I'll take option A. I'll also book the room tomorrow.");
        assertEquals("- [ ] **Jeff:** Take option A. #needs-date ➕ 2026-12-01" + source(turn) + "\n"
            + "- [ ] **Jeff:** Also book the room tomorrow. ➕ 2026-12-01 📅 2026-12-02" + source(turn), actions(DEC_1));
    }

    // --- questions, negation, non-commitments ---

    @Test
    public void questionsNegationsAndOtherSentencesAreIgnored() {
        say(1, "I'll send it tomorrow?");
        say(1, "I will not attend.");
        say(2, "We'll never agree to that.");
        say(2, "Will I see you there? You'll handle the slides. They will call.");
        assertEquals("No explicit action items were established.", actions(DEC_1));
    }

    // --- speaker assignment ---

    @Test
    public void speakerAssignment() {
        int we = say(1, "We will publish the schedule.");
        int unnamed = say(3, "I'll bring the projector.");
        int unlabeled = say(0, "I'll order lunch.");
        int uncertain = say(2, "I'll draft the memo.", 9_000, true);
        assertEquals("- [ ] **Unassigned:** Publish the schedule. #needs-date ➕ 2026-12-01" + source(we) + "\n"
            + "- [ ] **Speaker 3:** Bring the projector. #needs-date ➕ 2026-12-01" + source(unnamed) + "\n"
            + "- [ ] **Unassigned:** Order lunch. #needs-date ➕ 2026-12-01" + source(unlabeled) + "\n"
            + "- [ ] **Unassigned:** Draft the memo. #needs-date ➕ 2026-12-01" + source(uncertain), actions(DEC_1));
    }

    // --- View source links ---

    @Test
    public void untimedTurnsHaveNoSourceLink() {
        say(1, "I'll file the report.", -1, false);
        assertEquals("- [ ] **Jeff:** File the report. #needs-date ➕ 2026-12-01", actions(DEC_1));
    }

    @Test
    public void sourceKeyRoundTripsToTheTurn() {
        say(2, "Opening remarks.");
        int turn = say(1, "I'll file the report.");
        String document = TranscriptCommitments.replaceActionItems(DOCUMENT, transcript, DEC_1);
        java.util.regex.Matcher link = TranscriptCommitments.SOURCE.matcher(document);
        assertTrue(link.find());
        assertEquals(turn, transcript.sourceIndex(link.group(1)));
        assertEquals(-1, transcript.sourceIndex("00000000-0000-0000-0000-000000000000/1"));
    }

    @Test
    public void duplicateCommitmentKeepsTheFirstSource() {
        int first = say(1, "I'll file the report.");
        say(1, "Again, I'll file the report.");
        say(1, "I'll file the report.");
        assertEquals("- [ ] **Jeff:** File the report. #needs-date ➕ 2026-12-01" + source(first), actions(DEC_1));
    }

    // --- section replacement ---

    @Test
    public void replacesTheGeneratedSectionAndKeepsTheFollowingSection() {
        say(1, "I'll send the draft by next Monday.");
        String document = TranscriptCommitments.replaceActionItems(DOCUMENT, transcript, DEC_1);
        assertFalse(document.contains("Model-written item"));
        assertTrue(document.contains("Mr. Smith approved the plan. The budget rises next quarter."));
        assertTrue(document.endsWith("\n\n## Decisions\n\n- Keep the vendor\n"));
    }

    @Test
    public void appendsASectionWhenTheModelOmittedIt() {
        int turn = say(1, "I'll send the draft.");
        String document = TranscriptCommitments.replaceActionItems("# Summary\n\n## Key Points\n\n- One\n",
            transcript, DEC_1);
        assertEquals("# Summary\n\n## Key Points\n\n- One\n\n## Action Items\n\n"
            + "- [ ] **Jeff:** Send the draft. #needs-date ➕ 2026-12-01" + source(turn) + "\n", document);
    }

    // --- Export .md ---

    @Test
    public void exportRemovesSourceCommentsAndKeepsDates() {
        say(1, "I'll send the draft by next Monday.");
        String exported = TranscriptCommitments.forExport(
            TranscriptCommitments.replaceActionItems(DOCUMENT, transcript, DEC_1));
        assertFalse(exported.contains("fieldnotes-source"));
        assertTrue(exported.contains("\n- [ ] **Jeff:** Send the draft by next Monday. ➕ 2026-12-01 📅 2026-12-07\n"));
    }
}
