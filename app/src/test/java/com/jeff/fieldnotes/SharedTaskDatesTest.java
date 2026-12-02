package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;

/** The richer Obsidian Tasks date rules apply to To-do Voice Memo and Meeting Notes, not only visit notes. */
public class SharedTaskDatesTest {
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    private static String todo(String task) {
        return TaskMarkdown.fromModel("## Tasks\n- [ ] " + task, DEC_1);
    }

    @Test
    public void todoResolvesAmountsMonthEndAndBusinessDays() {
        assertEquals("## Tasks\n\n- [ ] Renew the permit in three weeks ➕ 2026-12-01 📅 2026-12-22",
            todo("Renew the permit in three weeks"));
        assertEquals("## Tasks\n\n- [ ] Pay the invoice by the end of the month ➕ 2026-12-01 📅 2026-12-31",
            todo("Pay the invoice by the end of the month"));
        assertEquals("## Tasks\n\n- [ ] Return the form within 2 business days ➕ 2026-12-01 📅 2026-12-03",
            todo("Return the form within 2 business days"));
    }

    @Test
    public void todoUrgentAndAmbiguousWording() {
        assertEquals("## Tasks\n\n- [ ] Call the bank ASAP ⏫ ➕ 2026-12-01 📅 2026-12-01", todo("Call the bank ASAP"));
        assertEquals("## Tasks\n\n- [ ] Fix the gate soon #needs-date #verify-date ➕ 2026-12-01", todo("Fix the gate soon"));
    }

    @Test
    public void todoReplacesModelFieldsWithAppFields() {
        assertEquals("## Tasks\n\n- [ ] Renew the permit in two weeks ➕ 2026-12-01 📅 2026-12-15",
            todo("Renew the permit in two weeks #needs-date ➕ 2026-11-01 📅 2026-12-14"));
    }

    @Test
    public void meetingNotesUseTheSameRules() {
        Transcript transcript = new Transcript("vosk-test", "test", true);
        transcript.names.put(1, "Jeff");
        transcript.turns.add(new Transcript.Turn(0, 900, 1, "I'll send the budget in a couple of weeks.", false, false));
        String document = TranscriptCommitments.replaceActionItems("# Summary\n", transcript, DEC_1);
        assertTrue(document, document.contains(
            "- [ ] **Jeff:** Send the budget in a couple of weeks. ➕ 2026-12-01 📅 2026-12-15"));
    }

    @Test
    public void shareTextDropsTasksFields() {
        assertEquals("Call the bank ASAP\nDue 2026-12-01",
            TaskMarkdown.shareText("Call the bank ASAP ⏫ ➕ 2026-12-01 📅 2026-12-01"));
        assertEquals("Fix the gate", TaskMarkdown.shareText("Fix the gate #needs-date ➕ 2026-12-01"));
    }
}
