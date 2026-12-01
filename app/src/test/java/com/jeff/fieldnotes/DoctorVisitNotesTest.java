package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Doctor Visit Notes: task due dates, owner grouping, frontmatter, export name and the seeded prompt. */
public class DoctorVisitNotesTest {
    /** Tuesday. */
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    private static String task(String raw) {
        return VisitNotesMarkdown.task(raw, "patient", DEC_1, DEC_1, null).line;
    }

    private static String dated(String text, String due) {
        return text + " #owner/patient ➕ 2026-12-01 📅 " + due;
    }

    // --- Shared resolver rules, identical to To-do Voice Memo and Meeting Notes ---

    @Test
    public void sharedRelativeDaysResolve() {
        assertEquals(dated("Call the pharmacy tomorrow", "2026-12-02"), task("Call the pharmacy tomorrow #owner/patient"));
        assertEquals(dated("Drop off the form Friday", "2026-12-04"), task("Drop off the form Friday"));
        assertEquals(dated("Email the nurse next Monday", "2026-12-07"), task("Email the nurse next Monday"));
    }

    @Test
    public void bareWeekdayIncludesTheRecordingDayLikeTheOtherPrompts() {
        assertEquals(dated("Send the log by Tuesday", "2026-12-01"), task("Send the log by Tuesday"));
    }

    @Test
    public void nextWeekStaysTextAndIsFlaggedForVerification() {
        VisitNotesMarkdown.Task result = VisitNotesMarkdown.task("Call with results next week", "", DEC_1, DEC_1, null);
        assertEquals("Call with results next week #owner/unresolved #needs-date #verify-date ➕ 2026-12-01", result.line);
        assertTrue(result.verify);
    }

    // --- Doctor Visit Notes phrases ---

    @Test
    public void inAnAmountAddsExactlyThatAmount() {
        assertEquals(dated("Get blood work in two weeks", "2026-12-15"), task("Get blood work in two weeks"));
        assertEquals(dated("Recheck blood pressure in 10 days", "2026-12-11"), task("Recheck blood pressure in 10 days"));
        assertEquals(dated("Schedule a follow-up in 3 months", "2027-03-01"), task("Schedule a follow-up in 3 months"));
        assertEquals(dated("Book a scan within a month", "2027-01-01"), task("Book a scan within a month"));
    }

    @Test
    public void coupleAndFewWeeksFollowThePrompt() {
        assertEquals(dated("Repeat the test in a couple of weeks", "2026-12-15"),
            task("Repeat the test in a couple of weeks"));
        assertEquals(dated("Repeat the test in a few weeks", "2026-12-22"), task("Repeat the test in a few weeks"));
    }

    @Test
    public void businessDaysSkipWeekends() {
        assertEquals(dated("Results arrive within 5 business days", "2026-12-08"),
            task("Results arrive within 5 business days"));
        assertEquals(dated("Fax the form in 3 days", "2026-12-04"), task("Fax the form in 3 days"));
    }

    @Test
    public void endOfTheMonthIsItsLastDay() {
        assertEquals(dated("Finish the food diary by the end of the month", "2026-12-31"),
            task("Finish the food diary by the end of the month"));
        assertEquals(dated("Send the readings by end of next month", "2027-01-31"),
            task("Send the readings by end of next month"));
    }

    @Test
    public void beforeTheNextVisitUsesTheNextAppointment() {
        LocalDate visit = LocalDate.of(2027, 1, 12);
        assertEquals(dated("Get fasting labs before your next visit", "2027-01-11"),
            VisitNotesMarkdown.task("Get fasting labs before your next visit", "patient", DEC_1, DEC_1, visit).line);
        assertEquals("Get fasting labs before your next visit #owner/patient #needs-date ➕ 2026-12-01",
            task("Get fasting labs before your next visit"));
    }

    @Test
    public void urgentWordingIsDueOnTheVisitDateWithHighPriority() {
        assertEquals("Start the antibiotic right away #owner/patient ⏫ ➕ 2026-12-01 📅 2026-12-01",
            task("Start the antibiotic right away"));
        assertEquals("Call about the rash as soon as possible #owner/patient ⏫ ➕ 2026-12-01 📅 2026-12-01",
            task("Call about the rash as soon as possible"));
        assertEquals("Pick up the prescription today #owner/patient ⏫ ➕ 2026-12-01 📅 2026-12-01",
            task("Pick up the prescription today"));
    }

    @Test
    public void modelPriorityIsKept() {
        assertEquals("Go to the ER if chest pain returns #owner/patient #needs-date ⏫ ➕ 2026-12-01",
            task("Go to the ER if chest pain returns ⏫"));
    }

    @Test
    public void noTimeframeNeedsADate() {
        assertEquals("Ask for a copy of the MRI report #owner/patient #needs-date ➕ 2026-12-01",
            task("Ask for a copy of the MRI report"));
    }

    @Test
    public void ambiguousTimeframesAreFlagged() {
        assertEquals("Book the sleep study soon #owner/patient #needs-date #verify-date ➕ 2026-12-01",
            task("Book the sleep study soon"));
        assertEquals("Recheck the A1C in 2-3 months #owner/patient #needs-date #verify-date ➕ 2026-12-01",
            task("Recheck the A1C in 2-3 months"));
    }

    @Test
    public void appDatesReplaceModelDateMath() {
        assertEquals(dated("Get blood work in two weeks", "2026-12-15"),
            task("Get blood work in two weeks #owner/patient ➕ 2026-11-30 📅 2026-12-14"));
    }

    @Test
    public void statedCalendarDateIsKept() {
        assertEquals(dated("Bring the insulin log to the January 6 appointment", "2027-01-06"),
            task("Bring the insulin log to the January 6 appointment 📅 2027-01-06"));
    }

    @Test
    public void unknownRecordingDateLeavesRelativeWording() {
        LocalDate added = LocalDate.of(2026, 12, 3);
        assertEquals("Get blood work in two weeks #owner/patient #needs-date ➕ 2026-12-03",
            VisitNotesMarkdown.task("Get blood work in two weeks", "patient", null, added, null).line);
        assertEquals("Pick up the prescription tomorrow #owner/patient #needs-date ➕ 2026-12-03",
            VisitNotesMarkdown.task("Pick up the prescription tomorrow", "patient", null, added, null).line);
    }

    @Test
    public void tagsGoBeforeEmojiFieldsAndExtraTagsAreKept() {
        assertEquals("Upload the photos #owner/caregiver #portal #needs-date ➕ 2026-12-01",
            VisitNotesMarkdown.task("Upload the photos #portal #owner/caregiver", "", DEC_1, DEC_1, null).line);
    }

    // --- Whole note ---

    private static final String MODEL_NOTE = "```markdown\n"
        + "---\n"
        + "type: visit-summary\n"
        + "date: 2026-11-30\n"
        + "provider: Dr. Patel\n"
        + "specialty: Cardiology\n"
        + "facility: Heart Center: North Campus\n"
        + "patient: Jeff\n"
        + "attendees: [Jeff, \"Sandy\"]\n"
        + "visit-type: follow-up   # new patient, follow-up\n"
        + "next-appointment: 2027-01-12\n"
        + "tags: [health/visit]\n"
        + "---\n\n"
        + "# Visit Summary: Dr. Patel | 2026-11-30\n\n"
        + "## At a Glance\n"
        + "Blood pressure is improving.\n\n"
        + "## Action Items\n"
        + "Obsidian Tasks format, grouped by owner.\n"
        + "### Patient\n"
        + "- [ ] Get fasting labs before your next visit #owner/patient\n"
        + "- [ ] Take lisinopril 10 mg daily #owner/patient\n"
        + "### Caregiver\n"
        + "### Provider / Office\n"
        + "- [ ] Send the referral to sleep medicine soon #owner/provider\n"
        + "- [ ] Call with the echo results in a couple of weeks #owner/staff\n"
        + "### Unassigned\n\n"
        + "## Open Questions and Items to Verify\n"
        + "- Dose of the water pill sounded garbled ⚠️ VERIFY\n\n"
        + "## Glossary\n"
        + "- Echo: an ultrasound of the heart.\n\n"
        + "# FINAL CHECK\n"
        + "- every action item has an owner tag\n"
        + "```";

    private static String note() {
        return VisitNotesMarkdown.normalize(MODEL_NOTE, DEC_1, DEC_1);
    }

    private static Map<String, Object> frontmatter(String markdown) {
        assertTrue(markdown, markdown.startsWith("---\n"));
        return new Yaml().load(markdown.substring(4, markdown.indexOf("\n---\n", 4)));
    }

    @Test
    public void frontmatterKeepsTheTemplateAndUsesTheRecordingDate() {
        Map<String, Object> yaml = frontmatter(note());
        assertEquals("visit-summary", yaml.get("type"));
        assertTrue(note().contains("\ntype: visit-summary\ndate: 2026-12-01\n"));
        assertEquals("Dr. Patel", yaml.get("provider"));
        assertEquals("Heart Center: North Campus", yaml.get("facility"));
        assertEquals(List.of("Jeff", "Sandy"), yaml.get("attendees"));
        assertEquals("follow-up", yaml.get("visit-type"));
        assertEquals(List.of("health/visit"), yaml.get("tags"));
        assertTrue(note().contains("\nnext-appointment: 2027-01-12\n"));
    }

    @Test
    public void emptyFieldsStayInTheFrontmatter() {
        Map<String, Object> yaml = frontmatter(VisitNotesMarkdown.normalize("## At a Glance\nCheckup.", DEC_1, DEC_1));
        assertTrue(yaml.containsKey("provider"));
        assertNull(yaml.get("provider"));
        assertEquals(List.of(), yaml.get("attendees"));
        assertEquals(List.of("health/visit"), yaml.get("tags"));
    }

    @Test
    public void titleIsRebuiltFromProviderAndDate() {
        assertTrue(note().contains("---\n\n# Visit Summary: Dr. Patel | 2026-12-01\n\n## At a Glance\n"));
        assertFalse(note().contains("2026-11-30 |"));
    }

    @Test
    public void actionItemsAreGroupedByOwnerWithAppDates() {
        String note = note();
        assertTrue(note, note.contains("## Action Items\n\n### Patient\n\n"
            + "- [ ] Get fasting labs before your next visit #owner/patient ➕ 2026-12-01 📅 2027-01-11\n"
            + "- [ ] Take lisinopril 10 mg daily #owner/patient #needs-date ➕ 2026-12-01\n\n"
            + "### Provider / Office\n\n"
            + "- [ ] Send the referral to sleep medicine soon #owner/provider #needs-date #verify-date ➕ 2026-12-01\n"
            + "- [ ] Call with the echo results in a couple of weeks #owner/staff ➕ 2026-12-01 📅 2026-12-15\n\n"
            + "## Open Questions"));
        assertFalse(note.contains("### Caregiver"));
        assertFalse(note.contains("Obsidian Tasks format"));
    }

    @Test
    public void verifyDateTasksAreListedUnderOpenQuestions() {
        assertTrue(note().contains("- Dose of the water pill sounded garbled ⚠️ VERIFY\n"
            + "- Confirm the due date for: Send the referral to sleep medicine soon\n\n## Glossary"));
    }

    @Test
    public void echoedFinalCheckAndCodeFenceAreDropped() {
        assertFalse(note().contains("FINAL CHECK"));
        assertFalse(note().contains("```"));
        assertTrue(note().endsWith("- Echo: an ultrasound of the heart.\n"));
    }

    @Test
    public void missingActionItemsSectionIsAddedBeforeOpenQuestions() {
        String note = VisitNotesMarkdown.normalize("## At a Glance\nCheckup.\n\n## Open Questions and Items to Verify\n- None",
            DEC_1, DEC_1);
        assertTrue(note, note.contains("## Action Items\n\nNo action items were discussed.\n\n## Open Questions"));
    }

    @Test
    public void exportUsesTheVisitTitleAndKeepsTasks() {
        String note = note();
        assertTrue(VisitNotesMarkdown.isVisitSummary(note));
        assertEquals("Visit Summary - Dr. Patel - 2026-12-01.md", SummaryMarkdown.exportName(note));
        assertEquals("Visit Summary - Dr. Patel - 2026-12-01", SummaryMarkdown.recordingTitle(note, "Recording"));
        assertEquals(note, TranscriptCommitments.forExport(note));
    }

    @Test
    public void meetingNotesAreNotVisitSummaries() {
        String meeting = SummaryMarkdown.normalize("# Plan\n\n## Executive Summary\nA plan.", DEC_1, true);
        assertFalse(VisitNotesMarkdown.isVisitSummary(meeting));
        assertEquals("Summary - Plan.md", SummaryMarkdown.exportName(meeting));
    }

    // --- Prompt preset ---

    @Test
    public void promptFilesMapToKinds() {
        assertEquals(SummaryKind.VISIT_NOTES, SummaryKind.forPrompt("Doctor Visit Notes.md"));
        assertEquals(SummaryKind.MEETING_NOTES, SummaryKind.forPrompt("Meeting Notes.md"));
        assertEquals(SummaryKind.TODO_MEMO, SummaryKind.forPrompt("To-do Voice Memo.md"));
        assertEquals(SummaryKind.CUSTOM, SummaryKind.forPrompt("My prompt.md"));
        assertFalse(SummaryKind.VISIT_NOTES.pickerHint().isEmpty());
        assertEquals("", SummaryKind.MEETING_NOTES.pickerHint());
    }

    @Test
    public void seededPromptHasEverySectionAndFitsTheModel() throws IOException {
        byte[] bytes = Files.readAllBytes(Paths.get("src/main/assets/doctor-visit-notes-prompt.md"));
        String prompt = new String(bytes, StandardCharsets.UTF_8);
        for (String heading : new String[]{"## At a Glance", "## Participants", "## Purpose of the Visit",
            "## What Happened", "## Key Findings and Decisions", "## Medications", "## Tests, Referrals, and Orders",
            "## Instructions and Warning Signs", "## Questions Asked and Answers Given", "## Next Steps",
            "## Action Items", "## Open Questions and Items to Verify", "## Glossary", "type: visit-summary",
            "tags: [health/visit]", "⚠️ VERIFY", "#owner/patient"}) {
            assertTrue(heading, prompt.contains(heading));
        }
        // Meeting Notes (about 5 KB) already uses most of the 4,096-token window. The visit prompt stays well
        // under it so the longer note has room to finish.
        assertTrue(bytes.length + PromptSummarizer.VISIT_RULES.length() < 4300);
        assertTrue(PromptSummarizer.maxOutputTokens(SummaryKind.VISIT_NOTES) <= 1800);
    }
}
