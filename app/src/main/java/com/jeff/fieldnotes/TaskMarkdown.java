package com.jeff.fieldnotes;

import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TaskMarkdown {
    private static final String SAVED_HEADER = "---\nfieldnotes_prompt: todo-voice-memo\n---\n";
    private static final String NO_TASKS = "No actionable tasks found.";
    private static final Pattern EMPTY_CHECKLIST = Pattern.compile("(?i)^no actionable tasks found\\.?$");
    private static final Pattern CHECKBOX = Pattern.compile("^(?:(?:[-*+]|\\d+[.)])\\h+)?\\[([ xX])\\]\\h*(.*)$");
    private static final Pattern BLOCK_START = Pattern.compile(
        "^(?:#{1,6}(?:\\h|$)|>|```|~~~|[-*+](?:\\h|$)|\\d+[.)]\\h|(?:[-*_]\\h*){3,})");
    private static final Pattern DUE = Pattern.compile("\\s+📅\\s*(.*)$");
    private static final Pattern ISO_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern RELATIVE_DUE = Pattern.compile(
        "(?i)\\h+(the day after tomorrow|today|tomorrow|tonight|"
            + "(next\\h+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday))"
            + "(?:\\h+(?:morning|afternoon|evening|night))?[.!]?$");
    private static final Pattern RELATIVE_EXCLUSION = Pattern.compile(
        "(?i)\\b(?:for|from|about|after|before|until|since|next|this|last|or|and|maybe|possibly)\\h*$");
    private static final Pattern YAML_SPECIAL = Pattern.compile("[\\x7f-\\x9f\\u2028\\u2029\\ufffe\\uffff]");

    private TaskMarkdown() {}

    static boolean isSavedChecklist(String markdown) {
        return markdown.startsWith(SAVED_HEADER);
    }

    static String savedChecklist(String body) {
        return SAVED_HEADER + body.strip() + "\n";
    }

    static String fromModel(String markdown, LocalDate recordingDate) {
        Map<String, String> tasks = new LinkedHashMap<>();
        boolean noTasks = false;
        StringBuilder description = new StringBuilder();
        boolean inTask = false;
        for (String line : modelBody(markdown).split("\\R", -1)) {
            String content = line.strip();
            boolean noTaskLine = EMPTY_CHECKLIST.matcher(content).matches();
            noTasks |= noTaskLine;
            Matcher checkbox = CHECKBOX.matcher(content);
            boolean startsCheckbox = checkbox.matches();
            if (startsCheckbox || content.isEmpty() || noTaskLine || BLOCK_START.matcher(content).find()) {
                addTask(tasks, description.toString(), recordingDate);
                description.setLength(0);
                inTask = startsCheckbox && checkbox.group(1).equals(" ");
                if (inTask) description.append(checkbox.group(2));
            } else if (inTask) {
                if (description.length() > 0) description.append(' ');
                description.append(content);
            }
        }
        addTask(tasks, description.toString(), recordingDate);
        if (tasks.isEmpty() && !noTasks) {
            throw new UnrecognizedChecklist();
        }
        return "## Tasks\n\n" + (tasks.isEmpty() ? NO_TASKS : "- [ ] " + String.join("\n- [ ] ", tasks.values()));
    }

    static String modelBody(String markdown) {
        String body = markdown.strip();
        int firstBreak = body.indexOf('\n');
        if (body.startsWith("```") && firstBreak >= 0) {
            int lastBreak = body.lastIndexOf('\n');
            int end = body.substring(lastBreak + 1).equals("```") ? lastBreak : body.length();
            body = end > firstBreak ? body.substring(firstBreak + 1, end).strip() : "";
        }
        return SummaryMarkdown.body(body).strip();
    }

    static final class UnrecognizedChecklist extends IllegalStateException {
        UnrecognizedChecklist() {
            super("The local model did not return a recognizable checklist.");
        }
    }

    private static void addTask(Map<String, String> tasks, String description, LocalDate recordingDate) {
        Matcher due = DUE.matcher(description);
        String date = "";
        if (due.find()) {
            date = due.group(1).strip();
            description = description.substring(0, due.start()).stripTrailing();
        }
        if (description.isBlank()) return;
        String suffix = dueDateSuffix(description, recordingDate, date);
        String key = description.toLowerCase(Locale.ROOT).replaceAll("[.!]+$", "");
        String previous = tasks.putIfAbsent(key, description + suffix);
        if (previous != null && !suffix.isEmpty() && !DUE.matcher(previous).find()) {
            tasks.put(key, description + suffix);
        }
    }

    /** True when the shared resolver recognizes a relative deadline at the end of the task. */
    static boolean hasRelativeDue(String description) {
        Matcher relative = RELATIVE_DUE.matcher(description);
        return relative.find() && !RELATIVE_EXCLUSION.matcher(description.substring(0, relative.start())).find();
    }

    static String dueDateSuffix(String description, LocalDate recordingDate, String explicitDate) {
        Matcher relative = RELATIVE_DUE.matcher(description);
        String date = explicitDate;
        if (relative.find() && !RELATIVE_EXCLUSION.matcher(description.substring(0, relative.start())).find()) {
            date = recordingDate == null ? "" : resolveRelativeDue(relative, recordingDate).toString();
        }
        return validDate(date) ? " 📅 " + date : "";
    }

    private static LocalDate resolveRelativeDue(Matcher relative, LocalDate recordingDate) {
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

    private static boolean validDate(String date) {
        if (!ISO_DATE.matcher(date).matches()) return false;
        try {
            return LocalDate.parse(date).getYear() > 0;
        } catch (DateTimeParseException error) {
            return false;
        }
    }

    static String shareText(String description) {
        String text = description.strip();
        int marker = text.lastIndexOf(" 📅 ");
        if (marker < 0) return text;
        String date = text.substring(marker + " 📅 ".length()).strip();
        if (!validDate(date)) return text;
        return text.substring(0, marker).stripTrailing() + "\nDue " + date;
    }

    /** A double-quoted YAML string that also escapes characters YAML does not allow unescaped. */
    static String yamlString(String value) {
        Matcher special = YAML_SPECIAL.matcher(JSONObject.quote(value));
        StringBuffer quoted = new StringBuffer();
        while (special.find()) {
            String escaped = String.format(Locale.ROOT, "\\u%04X", (int) special.group().charAt(0));
            special.appendReplacement(quoted, Matcher.quoteReplacement(escaped));
        }
        return special.appendTail(quoted).toString();
    }

    static String forExport(String saved, LocalDate date, String name) {
        String metadata = "recording_date: " + date + "\n";
        if (!name.isBlank()) metadata += "title: " + yamlString(name) + "\n";
        return "---\n" + metadata + "---\n\n" + SummaryMarkdown.body(saved).strip() + "\n";
    }
}
