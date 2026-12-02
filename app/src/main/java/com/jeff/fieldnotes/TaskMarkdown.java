package com.jeff.fieldnotes;

import org.json.JSONObject;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TaskMarkdown {
    private static final String SAVED_HEADER = "---\nfieldnotes_prompt: todo-voice-memo\n---\n";
    private static final String NO_TASKS = "No actionable tasks found.";
    private static final Pattern EMPTY_CHECKLIST = Pattern.compile("(?i)^no actionable tasks found\\.?$");
    private static final Pattern BLOCK_START = Pattern.compile(
        "^(?:#{1,6}(?:\\h|$)|>|```|~~~|[-*+](?:\\h|$)|\\d+[.)]\\h|(?:[-*_]\\h*){3,})");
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
            Matcher checkbox = Markdown.LOOSE_CHECKBOX.matcher(content);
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
        return Markdown.body(Markdown.unfence(markdown)).strip();
    }

    static final class UnrecognizedChecklist extends IllegalStateException {
        UnrecognizedChecklist() {
            super("The local model did not return a recognizable checklist.");
        }
    }

    private static void addTask(Map<String, String> tasks, String raw, LocalDate recordingDate) {
        TaskDates.Fields fields = TaskDates.strip(raw);
        String description = fields.description;
        if (description.isBlank()) return;
        TaskDates.Result dates = TaskDates.resolve(fields, recordingDate, null);
        String task = description + dates.suffix(recordingDate);
        String key = description.toLowerCase(Locale.ROOT).replaceAll("[.!]+$", "");
        String previous = tasks.putIfAbsent(key, task);
        if (previous != null && dates.due != null && !previous.contains(" 📅 ")) tasks.put(key, task);
    }

    /**
     * The text a task's Share button sends, for To-do, Meeting Notes and Doctor Visit Notes alike: the task without
     * its Obsidian Tasks fields, and a separate "Due YYYY-MM-DD" line when it has a valid due date.
     */
    static String shareText(String description) {
        String text = TranscriptCommitments.forExport(description.strip()).strip();
        TaskDates.Fields fields = TaskDates.strip(text);
        if (fields.explicitDue.isEmpty()) return fields.description;
        LocalDate due = TaskDates.validDate(fields.explicitDue);
        if (due == null) return text;
        return fields.description + "\nDue " + due;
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
        return "---\n" + metadata + "---\n\n" + Markdown.body(saved).strip() + "\n";
    }
}
