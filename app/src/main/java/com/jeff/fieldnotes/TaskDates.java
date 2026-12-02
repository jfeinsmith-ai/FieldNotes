package com.jeff.fieldnotes;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The one due-date resolver shared by To-do Voice Memo, Meeting Notes and Doctor Visit Notes. It turns a task's
 * spoken timeframe into Obsidian Tasks fields, resolved against the original local recording date:
 * {@code [#needs-date] [#verify-date] [⏫] ➕ created [📅 due]}.
 *
 * <p>Order of precedence: the basic relative phrases at the end of a task ({@link #relativeDue}),
 * then amounts ("in two weeks", "within 5 business days"), "end of the month", and "before your next visit";
 * then urgent wording ("right away", "ASAP", "today"), which also adds ⏫; then an explicit calendar date the
 * model wrote. Ambiguous wording ("soon", "next week", "2-3 months") adds #verify-date. A task left without a
 * due date gets #needs-date. When the recording date is unknown, relative wording stays unresolved.
 */
final class TaskDates {
    private static final Pattern DATE_FIELD = Pattern.compile(
        "\\h*(➕|📅|⏳|🛫|✅)\\h*([^➕📅⏳🛫✅⏫🔺🔼🔽⏬#]*)");
    private static final Pattern PRIORITY = Pattern.compile("\\h*(⏫|🔺|🔼|🔽|⏬)");
    private static final Pattern DATE_TAG = Pattern.compile("(?i)\\h*(?<!\\S)#(needs-date|verify-date)(?![\\p{L}\\p{N}_/-])");
    private static final Pattern ISO_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern RELATIVE_DUE = Pattern.compile(
        "(?i)\\h+(the day after tomorrow|today|tomorrow|tonight|"
            + "(next\\h+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday))"
            + "(?:\\h+(?:morning|afternoon|evening|night))?[.!]?$");
    private static final Pattern RELATIVE_EXCLUSION = Pattern.compile(
        "(?i)\\b(?:for|from|about|after|before|until|since|next|this|last|or|and|maybe|possibly)\\h*$");
    /** Amounts above this ("in 5000 days") are not trusted as a deadline and get #verify-date instead. */
    static final int MAX_AMOUNT = 999;

    private static final String AMOUNT = "\\d+|an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"
        + "|(?:a\\h+)?couple(?:\\h+of)?|(?:a\\h+)?few";
    private static final Pattern IN_AMOUNT = Pattern.compile("(?i)\\b(?:in|within)\\h+(?:the\\h+next\\h+)?(" + AMOUNT
        + ")\\h+(business\\h+days?|days?|weeks?|months?)\\b");
    private static final Pattern END_OF_MONTH = Pattern.compile(
        "(?i)\\bend\\h+of\\h+(?:(next)\\h+month|(?:the|this)\\h+month|month)\\b");
    private static final Pattern BEFORE_NEXT_VISIT = Pattern.compile(
        "(?i)\\bbefore\\h+(?:your|my|the|his|her|their|our)\\h+next\\h+(?:visit|appointment)\\b");
    private static final Pattern URGENT = Pattern.compile(
        "(?i)\\b(?:right\\h+away|as\\h+soon\\h+as\\h+possible|asap|immediately|today)\\b");
    private static final Pattern AMBIGUOUS = Pattern.compile("(?i)\\b(?:soon|at\\h+some\\h+point|sometime|eventually"
        + "|when\\h+you\\h+can|in\\h+the\\h+near\\h+future|next\\h+(?:week|month)|end\\h+of\\h+(?:the\\h+|this\\h+)?week"
        + "|\\d+\\h*(?:-|–|to|or)\\h*\\d+\\h+(?:business\\h+)?(?:days?|weeks?|months?))\\b");

    private TaskDates() {}

    /** A task's text with any Obsidian Tasks date, priority and date-status fields taken out. */
    static final class Fields {
        final String description;
        final String explicitDue;
        final boolean urgent;
        final boolean verify;

        Fields(String description, String explicitDue, boolean urgent, boolean verify) {
            this.description = description;
            this.explicitDue = explicitDue;
            this.urgent = urgent;
            this.verify = verify;
        }
    }

    static Fields strip(String raw) {
        String text = raw;
        String explicit = "";
        Matcher dates = DATE_FIELD.matcher(text);
        while (dates.find()) {
            if (dates.group(1).equals("📅")) explicit = dates.group(2).strip();
        }
        text = DATE_FIELD.matcher(text).replaceAll("");
        boolean urgent = text.contains("⏫") || text.contains("🔺");
        text = PRIORITY.matcher(text).replaceAll("");
        boolean verify = false;
        Matcher tag = DATE_TAG.matcher(text);
        while (tag.find()) verify |= tag.group(1).equalsIgnoreCase("verify-date");
        text = DATE_TAG.matcher(text).replaceAll("");
        return new Fields(Markdown.tidy(text), explicit, urgent, verify);
    }

    static final class Result {
        final LocalDate due;
        final boolean urgent;
        final boolean verify;

        Result(LocalDate due, boolean urgent, boolean verify) {
            this.due = due;
            this.urgent = urgent;
            this.verify = verify;
        }

        /** Obsidian Tasks fields, each with a leading space. A null created date leaves ➕ out. */
        String suffix(LocalDate created) {
            StringBuilder fields = new StringBuilder();
            if (due == null) fields.append(" #needs-date");
            if (verify) fields.append(" #verify-date");
            if (urgent) fields.append(" ⏫");
            if (created != null) fields.append(" ➕ ").append(created);
            if (due != null) fields.append(" 📅 ").append(due);
            return fields.toString();
        }
    }

    /**
     * @param recordingDate original local recording date, or null when unknown
     * @param nextVisit     the next appointment date for "before your next visit", or null
     */
    static Result resolve(Fields task, LocalDate recordingDate, LocalDate nextVisit) {
        String description = task.description;
        boolean urgent = task.urgent;
        boolean verify = task.verify;
        LocalDate due = null;
        boolean resolved = false;
        Matcher relative = relativeMatch(description);
        if (relative != null) {
            resolved = true;
            due = recordingDate == null ? null : relativeDue(relative, recordingDate);
        } else if (matchesPhrase(description)) {
            resolved = true;
            // Only an "in N days" deadline can be implausibly long; month-end and next-visit wording still resolve.
            boolean amountOnly = !END_OF_MONTH.matcher(description).find()
                && !BEFORE_NEXT_VISIT.matcher(description).find();
            if (amountOnly && amountTooLarge(description)) verify = true;
            else due = phraseDue(description, recordingDate, nextVisit);
        }
        if (URGENT.matcher(description).find()) {
            urgent = true;
            if (!resolved) {
                resolved = true;
                due = recordingDate;
            }
        }
        if (!resolved) {
            if (AMBIGUOUS.matcher(description).find()) verify = true;
            due = validDate(task.explicitDue);
        }
        return new Result(due, urgent, verify);
    }

    /** The relative deadline at the end of a task ("call the vet tomorrow"), or null when there is none. */
    private static Matcher relativeMatch(String description) {
        Matcher relative = RELATIVE_DUE.matcher(description);
        if (!relative.find() || RELATIVE_EXCLUSION.matcher(description.substring(0, relative.start())).find()) {
            return null;
        }
        return relative;
    }

    static boolean hasRelativeDue(String description) {
        return relativeMatch(description) != null;
    }

    /**
     * " 📅 YYYY-MM-DD" for a relative deadline at the end of a task, resolved against the recording date, else for a
     * valid explicit date, else empty. A relative deadline with an unknown recording date stays unresolved.
     */
    static String dueDateSuffix(String description, LocalDate recordingDate, String explicitDate) {
        Matcher relative = relativeMatch(description);
        LocalDate due = relative == null ? validDate(explicitDate)
            : recordingDate == null ? null : relativeDue(relative, recordingDate);
        return due == null ? "" : " 📅 " + due;
    }

    private static LocalDate relativeDue(Matcher relative, LocalDate recordingDate) {
        switch (relative.group(1).toLowerCase(Locale.ROOT)) {
            case "today":
            case "tonight":
                return recordingDate;
            case "tomorrow":
                return recordingDate.plusDays(1);
            case "the day after tomorrow":
                return recordingDate.plusDays(2);
            default:
                DayOfWeek weekday = DayOfWeek.valueOf(relative.group(3).toUpperCase(Locale.ROOT));
                if (relative.group(2) != null) {
                    return recordingDate.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                        .plusDays(weekday.getValue() - DayOfWeek.MONDAY.getValue());
                }
                return recordingDate.with(TemporalAdjusters.nextOrSame(weekday));
        }
    }

    private static boolean amountTooLarge(String description) {
        Matcher amount = IN_AMOUNT.matcher(description);
        return amount.find() && amount.group(1).matches("\\d+")
            && (amount.group(1).length() > 4 || Integer.parseInt(amount.group(1)) > MAX_AMOUNT);
    }

    private static boolean matchesPhrase(String description) {
        return IN_AMOUNT.matcher(description).find() || END_OF_MONTH.matcher(description).find()
            || BEFORE_NEXT_VISIT.matcher(description).find();
    }

    /** Resolves amounts, "end of the month" and "before your next visit". */
    static LocalDate phraseDue(String description, LocalDate recordingDate, LocalDate nextVisit) {
        if (BEFORE_NEXT_VISIT.matcher(description).find()) {
            return nextVisit == null ? null : nextVisit.minusDays(1);
        }
        if (recordingDate == null) return null;
        Matcher month = END_OF_MONTH.matcher(description);
        if (month.find()) {
            LocalDate base = month.group(1) != null ? recordingDate.plusMonths(1) : recordingDate;
            return base.with(TemporalAdjusters.lastDayOfMonth());
        }
        Matcher amount = IN_AMOUNT.matcher(description);
        if (amount.find() && !amountTooLarge(description)) {
            int count = count(amount.group(1));
            String unit = amount.group(2).toLowerCase(Locale.ROOT);
            if (unit.startsWith("business")) return plusBusinessDays(recordingDate, count);
            if (unit.startsWith("day")) return recordingDate.plusDays(count);
            if (unit.startsWith("week")) return recordingDate.plusWeeks(count);
            return recordingDate.plusMonths(count);
        }
        return null;
    }

    private static int count(String amount) {
        String value = amount.toLowerCase(Locale.ROOT).replaceAll("\\h+", " ");
        if (value.matches("\\d+")) return Integer.parseInt(value);
        if (value.contains("couple")) return 2;
        if (value.contains("few")) return 3;
        switch (value) {
            case "a": case "an": case "one": return 1;
            case "two": return 2;
            case "three": return 3;
            case "four": return 4;
            case "five": return 5;
            case "six": return 6;
            case "seven": return 7;
            case "eight": return 8;
            case "nine": return 9;
            case "ten": return 10;
            case "eleven": return 11;
            default: return 12;
        }
    }

    private static LocalDate plusBusinessDays(LocalDate start, int days) {
        LocalDate date = start;
        for (int added = 0; added < days; ) {
            date = date.plusDays(1);
            if (date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY) added++;
        }
        return date;
    }

    static LocalDate validDate(String date) {
        if (date == null || !ISO_DATE.matcher(date.strip()).matches()) return null;
        try {
            LocalDate parsed = LocalDate.parse(date.strip());
            return parsed.getYear() > 0 ? parsed : null;
        } catch (DateTimeParseException error) {
            return null;
        }
    }
}
