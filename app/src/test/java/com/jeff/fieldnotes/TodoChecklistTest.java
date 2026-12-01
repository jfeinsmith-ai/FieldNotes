package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;

/**
 * To-do Voice Memo checklist parsing (spec 2.2.5 "Preserve wrapped To-do Voice Memo tasks",
 * 2.2.6 "To-do Voice Memo failure handling", 2.2.7 relative due dates, 2.1.1 task sharing).
 */
public class TodoChecklistTest {
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    private static String parse(String model) {
        return TaskMarkdown.fromModel(model, DEC_1);
    }

    private static String checklist(String... tasks) {
        return "## Tasks\n\n- [ ] " + String.join("\n- [ ] ", tasks);
    }

    // --- spec example ---

    @Test
    public void reportedDecemberFirstExampleResolvesTomorrow() {
        assertEquals(checklist("Call the vet tomorrow ➕ 2026-12-01 📅 2026-12-02", "Pick up the prescription #needs-date ➕ 2026-12-01"),
            parse("## Tasks\n\n- [ ] Call the vet tomorrow\n- [ ] Pick up the prescription"));
    }

    // --- checkbox styles ---

    @Test
    public void acceptsNumberedBareAndAlternateBulletCheckboxes() {
        String model = "## Tasks\n"
            + "1. [ ] Buy milk\n"
            + "2) [ ] Water the plants\n"
            + "[ ] Email the landlord\n"
            + "* [ ] Charge the camera\n"
            + "+ [ ] Order printer ink\n";
        assertEquals(checklist("Buy milk #needs-date ➕ 2026-12-01", "Water the plants #needs-date ➕ 2026-12-01", "Email the landlord #needs-date ➕ 2026-12-01", "Charge the camera #needs-date ➕ 2026-12-01",
            "Order printer ink #needs-date ➕ 2026-12-01"), parse(model));
    }

    @Test
    public void dropsCompletedTasks() {
        assertEquals(checklist("Book flights #needs-date ➕ 2026-12-01"),
            parse("## Tasks\n- [x] Renew the lease\n- [X] Pay the plumber\n- [ ] Book flights"));
    }

    // --- wrapped tasks ---

    @Test
    public void joinsWrappedDescriptionLines() {
        String model = "## Tasks\n\n"
            + "- [ ] Email Dr. Smith about the\n"
            + "  quarterly report and the 2.5 percent\n"
            + "  budget change\n"
            + "- [ ] Call Ann";
        assertEquals(checklist("Email Dr. Smith about the quarterly report and the 2.5 percent budget change #needs-date ➕ 2026-12-01",
            "Call Ann #needs-date ➕ 2026-12-01"), parse(model));
    }

    @Test
    public void dateMarkerAndIsoDateMayBeOnSeparateLines() {
        String model = "## Tasks\n- [ ] Renew the car\n  registration 📅\n  2026-12-15\n";
        assertEquals(checklist("Renew the car registration ➕ 2026-12-01 📅 2026-12-15"), parse(model));
    }

    @Test
    public void wrappedRelativeDeadlineResolves() {
        String model = "## Tasks\n- [ ] Send the draft to Mr. Lee by\n  next Monday";
        assertEquals(checklist("Send the draft to Mr. Lee by next Monday ➕ 2026-12-01 📅 2026-12-07"), parse(model));
    }

    @Test
    public void blankLineHeadingAndOtherBlocksEndATask() {
        String model = "## Tasks\n"
            + "- [ ] Call Ann\n"
            + "\n"
            + "stray paragraph text\n"
            + "- [ ] Buy stamps\n"
            + "### Later\n"
            + "heading text\n"
            + "- [ ] Mail the card\n"
            + "> a quote\n"
            + "- [x] Done already\n"
            + "  continuation of a completed task\n";
        assertEquals(checklist("Call Ann #needs-date ➕ 2026-12-01", "Buy stamps #needs-date ➕ 2026-12-01", "Mail the card #needs-date ➕ 2026-12-01"), parse(model));
    }

    @Test
    public void windowsLineEndingsAreHandled() {
        assertEquals(checklist("Buy milk tomorrow ➕ 2026-12-01 📅 2026-12-02", "Call Ann #needs-date ➕ 2026-12-01"),
            parse("## Tasks\r\n\r\n- [ ] Buy milk\r\n  tomorrow\r\n- [ ] Call Ann\r\n"));
    }

    // --- model wrappers ---

    @Test
    public void stripsCodeFenceAndFrontmatterFromModelOutput() {
        String model = "```markdown\n---\ntitle: Errands\n---\n## Tasks\n\n- [ ] Buy milk\n```";
        assertEquals(checklist("Buy milk #needs-date ➕ 2026-12-01"), parse(model));
    }

    // --- no-task result and unrecognized output ---

    @Test
    public void recognizesNoTaskMessageWithOrWithoutPeriod() {
        String expected = "## Tasks\n\nNo actionable tasks found.";
        assertEquals(expected, parse("## Tasks\n\nNo actionable tasks found."));
        assertEquals(expected, parse("## Tasks\n\nNo actionable tasks found"));
        assertEquals(expected, parse("no actionable tasks found."));
    }

    @Test
    public void unrecognizedOutputThrows() {
        assertThrows(TaskMarkdown.UnrecognizedChecklist.class,
            () -> parse("Here is a summary of your memo: you talked about groceries."));
        assertThrows(TaskMarkdown.UnrecognizedChecklist.class, () -> parse("## Tasks\n\n- [x] Already done"));
        assertThrows(TaskMarkdown.UnrecognizedChecklist.class, () -> parse(""));
    }

    @Test
    public void modelBodyKeepsTextForTheFallbackDraft() {
        assertEquals("Tasks: buy milk, call Ann", TaskMarkdown.modelBody("```\nTasks: buy milk, call Ann\n```"));
    }

    // --- duplicates ---

    @Test
    public void mergesDuplicatesIgnoringCaseAndTrailingPunctuation() {
        assertEquals(checklist("Buy milk #needs-date ➕ 2026-12-01", "Call Ann #needs-date ➕ 2026-12-01"),
            parse("## Tasks\n- [ ] Buy milk\n- [ ] Call Ann\n- [ ] buy milk.\n- [ ] BUY MILK!"));
    }

    @Test
    public void duplicateWithADateReplacesTheUndatedCopy() {
        assertEquals(checklist("Buy milk ➕ 2026-12-01 📅 2026-12-03"),
            parse("## Tasks\n- [ ] Buy milk\n- [ ] Buy milk 📅 2026-12-03"));
    }

    @Test
    public void firstDatedDuplicateWins() {
        assertEquals(checklist("Buy milk ➕ 2026-12-01 📅 2026-12-03"),
            parse("## Tasks\n- [ ] Buy milk 📅 2026-12-03\n- [ ] Buy milk 📅 2026-12-09"));
    }

    // --- invalid and explicit dates ---

    @Test
    public void invalidDatesAreRemovedButTheTaskIsKept() {
        assertEquals(checklist("Pay rent #needs-date ➕ 2026-12-01", "File taxes #needs-date ➕ 2026-12-01", "Buy a gift #needs-date ➕ 2026-12-01"),
            parse("## Tasks\n- [ ] Pay rent 📅 2026-02-30\n- [ ] File taxes 📅 someday\n- [ ] Buy a gift 📅"));
    }

    @Test
    public void validExplicitDatesArePreserved() {
        assertEquals(checklist("Renew the passport ➕ 2026-12-01 📅 2027-03-01"),
            parse("## Tasks\n- [ ] Renew the passport 📅 2027-03-01"));
    }

    @Test
    public void unknownRecordingDateKeepsRelativeWordingWithoutAMarker() {
        assertEquals(checklist("Call the vet tomorrow #needs-date", "Renew the passport 📅 2027-03-01"),
            TaskMarkdown.fromModel("## Tasks\n- [ ] Call the vet tomorrow\n- [ ] Renew the passport 📅 2027-03-01",
                null));
    }

    // --- saved checklist and sharing ---

    @Test
    public void savedChecklistCarriesThePromptIdentity() {
        String saved = TaskMarkdown.savedChecklist("  ## Tasks\n\n- [ ] Buy milk  \n");
        assertTrue(TaskMarkdown.isSavedChecklist(saved));
        assertEquals("---\nfieldnotes_prompt: todo-voice-memo\n---\n## Tasks\n\n- [ ] Buy milk\n", saved);
        assertFalse(TaskMarkdown.isSavedChecklist("---\ntitle: \"Summary - Meeting Notes\"\n---\n"));
    }

    @Test
    public void shareTextPutsAValidDueDateOnItsOwnLine() {
        assertEquals("Call the vet\nDue 2026-12-02", TaskMarkdown.shareText("Call the vet 📅 2026-12-02"));
        assertEquals("Pick up the prescription", TaskMarkdown.shareText("  Pick up the prescription "));
        assertEquals("Pay rent 📅 2026-02-30", TaskMarkdown.shareText("Pay rent 📅 2026-02-30"));
        assertEquals("Edited task 📅 soon", TaskMarkdown.shareText("Edited task 📅 soon"));
    }
}
