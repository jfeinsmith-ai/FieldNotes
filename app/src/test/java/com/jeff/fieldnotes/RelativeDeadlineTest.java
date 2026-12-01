package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.time.LocalDate;

/**
 * Relative deadline resolution shared by To-do Voice Memo and Meeting Notes
 * (spec: "Resolve relative To-do Voice Memo due dates" 2.2.7 and
 * "Resolve next weekday deadlines" 2.2.8).
 */
public class RelativeDeadlineTest {
    /** Tuesday, the date used by the spec's examples. */
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    private static String due(String task, LocalDate recorded) {
        return TaskMarkdown.dueDateSuffix(task, recorded, "");
    }

    private static String marker(String isoDate) {
        return " 📅 " + isoDate;
    }

    // --- today, tonight, tomorrow, the day after tomorrow ---

    @Test
    public void todayAndTonightResolveToTheRecordingDate() {
        assertEquals(marker("2026-12-01"), due("Call the pharmacy today", DEC_1));
        assertEquals(marker("2026-12-01"), due("Call Mom tonight", DEC_1));
    }

    @Test
    public void tomorrowResolvesToTheNextDay() {
        assertEquals(marker("2026-12-02"), due("Call the vet tomorrow", DEC_1));
        assertEquals(marker("2026-12-02"), due("Call the vet tomorrow morning.", DEC_1));
    }

    @Test
    public void dayAfterTomorrowResolvesTwoDaysOut() {
        assertEquals(marker("2026-12-03"), due("Return the library books the day after tomorrow", DEC_1));
    }

    @Test
    public void matchingIsCaseInsensitive() {
        assertEquals(marker("2026-12-02"), due("Call the vet TOMORROW", DEC_1));
    }

    // --- bare weekdays: next occurrence, including the recording day ---

    @Test
    public void bareWeekdaysResolveToTheNextOccurrenceIncludingToday() {
        String[] days = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
        String[] expected = {"2026-12-07", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04",
            "2026-12-05", "2026-12-06"};
        for (int i = 0; i < days.length; i++) {
            assertEquals(days[i], marker(expected[i]), due("Submit the form " + days[i], DEC_1));
        }
    }

    @Test
    public void timeOfDayWordingIsAcceptedAfterAWeekday() {
        assertEquals(marker("2026-12-03"), due("Finish the slides Thursday night", DEC_1));
        assertEquals(marker("2026-12-04"), due("Pick up the cake Friday afternoon!", DEC_1));
    }

    // --- "next <weekday>": that weekday in the following Monday-Sunday week ---

    @Test
    public void nextWeekdayResolvesWithinTheFollowingCalendarWeek() {
        String[] days = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
        String[] expected = {"2026-12-07", "2026-12-08", "2026-12-09", "2026-12-10", "2026-12-11",
            "2026-12-12", "2026-12-13"};
        for (int i = 0; i < days.length; i++) {
            assertEquals("next " + days[i], marker(expected[i]), due("Send the draft by next " + days[i], DEC_1));
        }
    }

    @Test
    public void specExamplesForNextMondayAndNextThursday() {
        assertEquals(marker("2026-12-07"), due("Send the draft by next Monday", DEC_1));
        assertEquals(marker("2026-12-10"), due("Book the venue next Thursday", DEC_1));
    }

    @Test
    public void nextWeekdayAtWeekBoundaries() {
        LocalDate monday = LocalDate.of(2026, 11, 30);
        LocalDate sunday = LocalDate.of(2026, 12, 6);
        // Spoken on a Monday, "next Monday" is a week later, not today.
        assertEquals(marker("2026-12-07"), due("Send the draft next Monday", monday));
        assertEquals(marker("2026-11-30"), due("Send the draft Monday", monday));
        // Spoken on a Sunday, the following week starts the next day.
        assertEquals(marker("2026-12-07"), due("Send the draft next Monday", sunday));
        assertEquals(marker("2026-12-13"), due("Send the draft next Sunday", sunday));
        assertEquals(marker("2026-12-06"), due("Send the draft Sunday", sunday));
    }

    // --- year rollover ---

    @Test
    public void deadlinesRollOverIntoTheNextYear() {
        LocalDate newYearsEve = LocalDate.of(2026, 12, 31); // Thursday
        assertEquals(marker("2027-01-01"), due("Call the bank tomorrow", newYearsEve));
        assertEquals(marker("2027-01-02"), due("Call the bank the day after tomorrow", newYearsEve));
        assertEquals(marker("2027-01-04"), due("Call the bank Monday", newYearsEve));
        assertEquals(marker("2027-01-04"), due("Call the bank next Monday", newYearsEve));
        assertEquals(marker("2027-01-10"), due("Call the bank next Sunday", newYearsEve));
    }

    // --- phrases that stay as text ---

    @Test
    public void nextWeekStaysAsText() {
        assertEquals("", due("Send the report next week", DEC_1));
    }

    @Test
    public void ambiguousLeadInsDoNotInferADeadline() {
        assertEquals("", due("Bring snacks for Thursday", DEC_1));
        assertEquals("", due("Ask about Friday", DEC_1));
        assertEquals("", due("Plan something this Friday", DEC_1));
        assertEquals("", due("Call Ann maybe tomorrow", DEC_1));
        assertEquals("", due("Call Ann Monday or Tuesday", DEC_1));
    }

    @Test
    public void relativeWordsInTheMiddleOfATaskAreIgnored() {
        assertEquals("", due("Ask whether tomorrow works for the plumber", DEC_1));
    }

    // --- unknown recording date ---

    @Test
    public void unknownRecordingDateLeavesRelativeDeadlinesAsText() {
        assertEquals("", due("Call the vet tomorrow", null));
        assertEquals("", due("Send the draft by next Monday", null));
        assertEquals("", due("Submit the form Friday", null));
    }

    // --- explicit dates ---

    @Test
    public void validExplicitDateIsKeptWhenNoRelativeDeadlineApplies() {
        assertEquals(marker("2026-12-15"), TaskMarkdown.dueDateSuffix("Renew the passport", DEC_1, "2026-12-15"));
        assertEquals(marker("2026-12-15"), TaskMarkdown.dueDateSuffix("Renew the passport", null, "2026-12-15"));
    }

    @Test
    public void relativeDeadlineOverridesTheModelsExplicitDate() {
        assertEquals(marker("2026-12-02"),
            TaskMarkdown.dueDateSuffix("Call the vet tomorrow", DEC_1, "2026-12-09"));
    }

    @Test
    public void invalidExplicitDatesAreDropped() {
        assertEquals("", TaskMarkdown.dueDateSuffix("Pay rent", DEC_1, "2026-02-30"));
        assertEquals("", TaskMarkdown.dueDateSuffix("Pay rent", DEC_1, "2026-13-01"));
        assertEquals("", TaskMarkdown.dueDateSuffix("Pay rent", DEC_1, "0000-01-01"));
        assertEquals("", TaskMarkdown.dueDateSuffix("Pay rent", DEC_1, "Dec 5"));
        assertEquals("", TaskMarkdown.dueDateSuffix("Pay rent", DEC_1, "2026-12-5"));
    }
}
