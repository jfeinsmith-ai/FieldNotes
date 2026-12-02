package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Share works the same for every template's checkbox tasks. */
public class TaskShareTest {
    @Test
    public void meetingNotesActionItemsShareWithTheirDueDate() {
        // The checkbox shows the rendered text, so **Jeff:** arrives as plain "Jeff:".
        assertEquals("Jeff: Send the draft by next Monday.\nDue 2026-12-07",
            TaskMarkdown.shareText("Jeff: Send the draft by next Monday. ➕ 2026-12-01 📅 2026-12-07"));
        assertEquals("Jeff: Send the draft next week.",
            TaskMarkdown.shareText("Jeff: Send the draft next week. #needs-date #verify-date ➕ 2026-12-01"));
    }

    @Test
    public void transcriptSourceMarkersNeverLeakIntoSharedText() {
        assertEquals("Call the printer tomorrow.\nDue 2026-12-02", TaskMarkdown.shareText(
            "Call the printer tomorrow. ➕ 2026-12-01 📅 2026-12-02 <!-- fieldnotes-source:0a1b-2c/3 -->"));
    }

    @Test
    public void doctorVisitTasksShareWithTheirDueDate() {
        assertEquals("Get fasting labs before your next visit #owner/patient\nDue 2027-01-11",
            TaskMarkdown.shareText("Get fasting labs before your next visit #owner/patient ➕ 2026-12-01 📅 2027-01-11"));
        assertEquals("Take lisinopril 10 mg daily #owner/patient",
            TaskMarkdown.shareText("Take lisinopril 10 mg daily #owner/patient #needs-date ➕ 2026-12-01"));
    }
}
