package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;

/** Every template is dated by the recording, and the tidy-ups that came with it. */
public class RecordingDateTest {
    private static final LocalDate RECORDED = LocalDate.of(2026, 11, 20);
    private static final Transcript NONE = new Transcript("Small English", "", false);

    @Test
    public void customAndMeetingPromptsGetTheRecordingDate() {
        assertEquals("Recording date: 2026-11-20",
            LocalSummaries.metadata(SummaryKind.CUSTOM, RECORDED, RECORDED, "", NONE));
        assertEquals("Recording date: 2026-11-20\nSource transcript filename stem: standup",
            LocalSummaries.metadata(SummaryKind.MEETING_NOTES, RECORDED, RECORDED, "standup", NONE));
    }

    @Test
    public void anImportWithoutADateSaysSo() {
        assertEquals("Recording date: unknown (added to Fieldnotes on 2026-12-02)",
            LocalSummaries.metadata(SummaryKind.CUSTOM, null, LocalDate.of(2026, 12, 2), "", NONE));
        assertEquals("The original local recording date is unknown.",
            LocalSummaries.metadata(SummaryKind.TODO_MEMO, null, LocalDate.of(2026, 12, 2), "", NONE));
    }

    @Test
    public void todoAndVisitKeepTheirOwnWording() {
        assertEquals("Original local recording date: 2026-11-20",
            LocalSummaries.metadata(SummaryKind.TODO_MEMO, RECORDED, RECORDED, "x", NONE));
        assertTrue(LocalSummaries.metadata(SummaryKind.VISIT_NOTES, RECORDED, RECORDED, "", NONE)
            .startsWith("TRANSCRIPT_DATE: 2026-11-20"));
    }

    @Test
    public void meetingNotesCreatedIsTheDateItIsGiven() {
        String note = SummaryMarkdown.normalize("# Standup\n\n## Executive Summary\n\nShipped.", RECORDED, true);
        assertTrue(note, note.contains("\ncreated: 2026-11-20\n"));
    }

    @Test
    public void oneTurnRuleForEveryEngine() {
        assertFalse(Transcript.breaksTurn(0, 1000, 2000));
        assertTrue(Transcript.breaksTurn(0, 1000, 2101));
        assertTrue(Transcript.breaksTurn(0, 13_900, 14_001));
        assertFalse(Transcript.breaksTurn(-1, -1, 50_000));
    }

    @Test
    public void onlyBuiltInTemplatesAddRules() {
        assertEquals("", PromptSummarizer.kindRules(SummaryKind.CUSTOM));
        assertTrue(PromptSummarizer.kindRules(SummaryKind.TODO_MEMO).startsWith("\nStart with ## Tasks."));
        assertEquals(PromptSummarizer.VISIT_RULES, PromptSummarizer.kindRules(SummaryKind.VISIT_NOTES));
    }
}
