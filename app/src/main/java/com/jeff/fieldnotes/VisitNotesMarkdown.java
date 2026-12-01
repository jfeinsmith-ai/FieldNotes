package com.jeff.fieldnotes;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Post-processing for the Doctor Visit Notes prompt. The model writes the note; Fieldnotes rebuilds the
 * frontmatter and the Action Items section so every task has an owner tag, the recording's date as
 * the created date, and a due date resolved by the app rather than by the model.
 */
final class VisitNotesMarkdown {
    static final String TYPE = "visit-summary";
    static final String ACTION_ITEMS = "## Action Items";
    static final String NO_ACTIONS = "No action items were discussed.";
    private static final String OPEN_QUESTIONS = "## Open Questions and Items to Verify";
    private static final String[] TEXT_KEYS = {"provider", "specialty", "facility", "patient"};
    private static final String[] GROUPS = {"Patient", "Caregiver", "Provider / Office", "Unassigned"};

    private static final Pattern FRONTMATTER = Pattern.compile("\\A---\\h*\\R(.*?)\\R---\\h*(?:\\R|\\z)", Pattern.DOTALL);
    private static final Pattern TYPE_LINE = Pattern.compile("(?m)^type:\\h*[\"']?" + TYPE + "[\"']?\\h*$");
    private static final Pattern FIELD = Pattern.compile("^([A-Za-z][\\w-]*):\\h*(.*)$");
    private static final Pattern LIST_ITEM = Pattern.compile("^\\h+-\\h+(.+)$");
    private static final Pattern H1 = Pattern.compile("\\A#\\h+[^\\r\\n]*(?:\\R|\\z)");
    private static final Pattern CHECKBOX = Pattern.compile("^(?:[-*+]|\\d+[.)])\\h+\\[([ xX])\\]\\h*(.*)$");
    private static final Pattern TAG = Pattern.compile("(?<!\\S)#(\\p{L}[\\p{L}\\p{N}_/-]*)");
    private static final Pattern DATE_FIELD = Pattern.compile("\\h*(➕|📅|⏳|🛫|✅)\\h*([0-9]{4}-[0-9]{2}-[0-9]{2})?");
    private static final Pattern PRIORITY = Pattern.compile("\\h*(⏫|🔺|🔼|🔽|⏬)");
    private static final Pattern ISO_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern YAML_PLAIN = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} .,'()/&+-]*");
    private static final Pattern YAML_KEYWORD = Pattern.compile("(?i)null|true|false|yes|no|on|off|y|n");

    // Due-date phrases from the Doctor Visit Notes rules that the shared resolver does not cover.
    private static final String AMOUNT = "\\d+|an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"
        + "|(?:a\\h+)?couple(?:\\h+of)?|(?:a\\h+)?few";
    private static final Pattern IN_AMOUNT = Pattern.compile("(?i)\\b(?:in|within)\\h+(?:the\\h+next\\h+)?(" + AMOUNT
        + ")\\h+(business\\h+days?|days?|weeks?|months?)\\b");
    private static final Pattern END_OF_MONTH = Pattern.compile(
        "(?i)\\bend\\h+of\\h+(?:(next)\\h+month|(?:the|this)\\h+month|month)\\b");
    private static final Pattern BEFORE_NEXT_VISIT = Pattern.compile(
        "(?i)\\bbefore\\h+(?:your|my|the|his|her|their|our)\\h+next\\h+(?:visit|appointment)\\b");
    private static final Pattern URGENT = Pattern.compile(
        "(?i)\\b(?:right\\h+away|as\\h+soon\\h+as\\h+possible|asap|immediately|today|tonight)\\b");
    private static final Pattern AMBIGUOUS = Pattern.compile("(?i)\\b(?:soon|at\\h+some\\h+point|sometime|eventually"
        + "|when\\h+you\\h+can|in\\h+the\\h+near\\h+future|next\\h+(?:week|month)|end\\h+of\\h+(?:the\\h+|this\\h+)?week"
        + "|\\d+\\h*(?:-|–|to|or)\\h*\\d+\\h+(?:business\\h+)?(?:days?|weeks?|months?))\\b");

    private VisitNotesMarkdown() {}

    static boolean isVisitSummary(String markdown) {
        Matcher frontmatter = FRONTMATTER.matcher(markdown.stripLeading());
        return frontmatter.find() && TYPE_LINE.matcher(frontmatter.group(1)).find();
    }

    /**
     * @param recordingDate the original local recording date, or null when unknown; relative deadlines
     *                      are only resolved against a known date
     * @param noteDate      the date written to the frontmatter and the created-date field
     */
    static String normalize(String raw, LocalDate recordingDate, LocalDate noteDate) {
        String markdown = raw.strip();
        if (markdown.startsWith("```")) {
            int firstBreak = markdown.indexOf('\n');
            markdown = firstBreak < 0 ? "" : markdown.substring(firstBreak + 1).strip();
            if (markdown.endsWith("```")) markdown = markdown.substring(0, markdown.length() - 3).stripTrailing();
        }
        if (markdown.isBlank()) throw new IllegalStateException("The model returned an empty summary.");
        Matcher frontmatter = FRONTMATTER.matcher(markdown);
        Map<String, String> fields = new LinkedHashMap<>();
        List<String> attendees = new ArrayList<>();
        String body = markdown;
        if (frontmatter.find()) {
            readFields(frontmatter.group(1), fields, attendees);
            body = markdown.substring(frontmatter.end());
        }
        body = body.stripLeading();
        Matcher heading = H1.matcher(body);
        if (heading.find()) body = body.substring(heading.end());

        String provider = fields.getOrDefault("provider", "");
        StringBuilder yaml = new StringBuilder("---\ntype: " + TYPE + "\ndate: " + noteDate + "\n");
        for (String key : TEXT_KEYS) yaml.append(key).append(':').append(scalar(fields.get(key))).append('\n');
        yaml.append("attendees: [");
        for (int index = 0; index < attendees.size(); index++) {
            yaml.append(index == 0 ? "" : ", ").append(quoted(attendees.get(index)));
        }
        yaml.append("]\nvisit-type:").append(scalar(fields.get("visit-type"))).append('\n');
        String nextAppointment = fields.getOrDefault("next-appointment", "");
        yaml.append("next-appointment:").append(scalar(nextAppointment)).append('\n');
        yaml.append("tags: [health/visit]\n---\n");

        String title = "# Visit Summary" + (provider.isBlank() ? "" : ": " + provider) + " | " + noteDate;
        String sections = rebuildSections(body, recordingDate, noteDate, validDate(nextAppointment));
        return yaml + "\n" + title + "\n\n" + sections.strip() + "\n";
    }

    /** The H1 of a saved visit summary, or empty. */
    static String title(String markdown) {
        Matcher frontmatter = FRONTMATTER.matcher(markdown.stripLeading());
        if (!frontmatter.find()) return "";
        Matcher heading = Pattern.compile("(?m)^#\\h+([^\\r\\n]+)$")
            .matcher(markdown.stripLeading().substring(frontmatter.end()));
        return heading.find() ? heading.group(1).strip() : "";
    }

    private static void readFields(String metadata, Map<String, String> fields, List<String> attendees) {
        String key = "";
        for (String line : metadata.split("\\R")) {
            Matcher item = LIST_ITEM.matcher(line);
            if (item.matches()) {
                if (key.equals("attendees")) addAttendees(item.group(1), attendees);
                continue;
            }
            Matcher field = FIELD.matcher(line.strip());
            if (!field.matches()) continue;
            key = field.group(1).toLowerCase(Locale.ROOT);
            String value = field.group(2).replaceFirst("\\h+#.*$", "").strip();
            if (key.equals("attendees")) addAttendees(value, attendees);
            else fields.put(key, unquote(value));
        }
    }

    private static void addAttendees(String value, List<String> attendees) {
        String list = value.strip();
        if (list.startsWith("[") && list.endsWith("]")) list = list.substring(1, list.length() - 1);
        for (String name : list.split(",")) {
            String clean = unquote(name.strip());
            if (!clean.isEmpty() && !attendees.contains(clean)) attendees.add(clean);
        }
    }

    private static String unquote(String value) {
        String clean = value.strip();
        if (clean.length() >= 2 && (clean.startsWith("\"") && clean.endsWith("\"")
            || clean.startsWith("'") && clean.endsWith("'"))) {
            clean = clean.substring(1, clean.length() - 1).strip();
        }
        return clean.replaceAll("\\s+", " ");
    }

    private static String scalar(String value) {
        return value == null || value.isBlank() ? "" : " " + quoted(value);
    }

    private static String quoted(String value) {
        if (YAML_PLAIN.matcher(value).matches() && !YAML_KEYWORD.matcher(value).matches()) return value;
        return TaskMarkdown.yamlString(value);
    }

    private static String rebuildSections(String body, LocalDate recordingDate, LocalDate noteDate, LocalDate nextVisit) {
        List<String[]> sections = new ArrayList<>();
        String heading = "";
        StringBuilder content = new StringBuilder();
        for (String line : body.split("\\R", -1)) {
            if (line.startsWith("## ") || line.startsWith("# ")) {
                sections.add(new String[]{heading, content.toString()});
                heading = line.startsWith("# ") ? "#" + line.stripTrailing() : line.stripTrailing();
                content.setLength(0);
            } else {
                content.append(line).append('\n');
            }
        }
        sections.add(new String[]{heading, content.toString()});

        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (String group : GROUPS) groups.put(group, new ArrayList<>());
        Set<String> verify = new LinkedHashSet<>();
        boolean hasActions = false;
        boolean hasQuestions = false;
        for (String[] section : sections) {
            if (section[0].equalsIgnoreCase(ACTION_ITEMS)) {
                hasActions = true;
                readTasks(section[1], groups, verify, recordingDate, noteDate, nextVisit);
            }
            hasQuestions |= isOpenQuestions(section[0]);
        }

        StringBuilder actions = new StringBuilder();
        for (Map.Entry<String, List<String>> group : groups.entrySet()) {
            if (group.getValue().isEmpty()) continue;
            actions.append("### ").append(group.getKey()).append("\n\n")
                .append(String.join("\n", group.getValue())).append("\n\n");
        }
        String actionSection = actions.length() == 0 ? NO_ACTIONS + "\n\n" : actions.toString();
        StringBuilder questions = new StringBuilder();
        for (String task : verify) questions.append("- Confirm the due date for: ").append(task).append('\n');

        StringBuilder output = new StringBuilder();
        boolean actionsWritten = false;
        for (String[] section : sections) {
            // The prompt's instructions are not part of the note if the model echoes them.
            if (section[0].matches("(?i)##\\h+final check.*")) continue;
            if (section[0].equalsIgnoreCase(ACTION_ITEMS)) {
                if (!actionsWritten) output.append(ACTION_ITEMS).append("\n\n").append(actionSection);
                actionsWritten = true;
                continue;
            }
            if (!hasActions && !actionsWritten && (isOpenQuestions(section[0]) || section[0].equals("## Glossary"))) {
                output.append(ACTION_ITEMS).append("\n\n").append(actionSection);
                actionsWritten = true;
            }
            if (!section[0].isEmpty()) output.append(section[0]).append("\n\n");
            String text = section[1].strip();
            if (isOpenQuestions(section[0]) && questions.length() > 0) {
                text = (text.isEmpty() ? "" : text + "\n") + questions.toString().strip();
            }
            if (!text.isEmpty()) output.append(text).append("\n\n");
        }
        if (!actionsWritten) output.append(ACTION_ITEMS).append("\n\n").append(actionSection);
        if (!hasQuestions && questions.length() > 0) {
            output.append(OPEN_QUESTIONS).append("\n\n").append(questions).append('\n');
        }
        return output.toString();
    }

    private static boolean isOpenQuestions(String heading) {
        return heading.toLowerCase(Locale.ROOT).startsWith("## open questions");
    }

    private static void readTasks(String section, Map<String, List<String>> groups, Set<String> verify,
                                  LocalDate recordingDate, LocalDate noteDate, LocalDate nextVisit) {
        String owner = "";
        for (String line : section.split("\\R")) {
            String content = line.strip();
            if (content.startsWith("### ")) {
                owner = ownerForHeading(content.substring(4));
                continue;
            }
            Matcher checkbox = CHECKBOX.matcher(content);
            if (!checkbox.matches()) continue;
            Task task = task(checkbox.group(2), owner, recordingDate, noteDate, nextVisit);
            if (task == null) continue;
            String item = "- [" + (checkbox.group(1).equals(" ") ? " " : "x") + "] " + task.line;
            List<String> group = groups.get(groupFor(task.owner));
            if (!group.contains(item)) group.add(item);
            if (task.verify) verify.add(task.description);
        }
    }

    static final class Task {
        final String description;
        final String owner;
        final String line;
        final boolean verify;

        Task(String description, String owner, String line, boolean verify) {
            this.description = description;
            this.owner = owner;
            this.line = line;
            this.verify = verify;
        }
    }

    /** Rebuilds one task line (without the checkbox) in Obsidian Tasks order: text, tags, priority, dates. */
    static Task task(String raw, String sectionOwner, LocalDate recordingDate, LocalDate noteDate, LocalDate nextVisit) {
        String text = raw;
        String explicit = "";
        Matcher dates = DATE_FIELD.matcher(text);
        while (dates.find()) {
            if (dates.group(1).equals("📅") && dates.group(2) != null) explicit = dates.group(2);
        }
        text = DATE_FIELD.matcher(text).replaceAll("");
        boolean urgent = text.contains("⏫");
        text = PRIORITY.matcher(text).replaceAll("");
        String owner = sectionOwner.isEmpty() ? "unresolved" : sectionOwner;
        boolean verify = false;
        List<String> tags = new ArrayList<>();
        Matcher tag = TAG.matcher(text);
        while (tag.find()) {
            String name = tag.group(1);
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.startsWith("owner/")) {
                String tagged = ownerForTag(lower.substring("owner/".length()));
                if (!tagged.isEmpty()) owner = tagged;
            } else if (lower.equals("verify-date")) {
                verify = true;
            } else if (!lower.equals("needs-date") && !tags.contains(name)) {
                tags.add(name);
            }
        }
        String description = TAG.matcher(text).replaceAll("").replaceAll("\\h+", " ").strip()
            .replaceAll("\\h+([.,;!?])$", "$1");
        if (description.isEmpty()) return null;

        LocalDate due = null;
        boolean resolved = false;
        if (TaskMarkdown.hasRelativeDue(description)) {
            resolved = true;
            String suffix = TaskMarkdown.dueDateSuffix(description, recordingDate, "");
            if (!suffix.isEmpty()) due = LocalDate.parse(suffix.substring(" 📅 ".length()));
        } else {
            LocalDate extra = extraDue(description, recordingDate, nextVisit);
            if (extra != null || matchesExtra(description)) {
                resolved = true;
                due = extra;
            }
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
            due = validDate(explicit);
        }

        StringBuilder line = new StringBuilder(description).append(" #owner/").append(owner);
        for (String name : tags) line.append(" #").append(name);
        if (due == null) line.append(" #needs-date");
        if (verify) line.append(" #verify-date");
        if (urgent) line.append(" ⏫");
        if (noteDate != null) line.append(" ➕ ").append(noteDate);
        if (due != null) line.append(" 📅 ").append(due);
        return new Task(description, owner, line.toString(), verify);
    }

    private static boolean matchesExtra(String description) {
        return IN_AMOUNT.matcher(description).find() || END_OF_MONTH.matcher(description).find()
            || BEFORE_NEXT_VISIT.matcher(description).find();
    }

    /** Resolves the Doctor Visit Notes phrases that the shared To-do resolver leaves as text. */
    static LocalDate extraDue(String description, LocalDate recordingDate, LocalDate nextVisit) {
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
        if (amount.find()) {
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

    private static String ownerForHeading(String heading) {
        String value = heading.toLowerCase(Locale.ROOT);
        if (value.contains("patient")) return "patient";
        if (value.contains("caregiver") || value.contains("family")) return "caregiver";
        if (value.contains("staff")) return "staff";
        if (value.contains("provider") || value.contains("office") || value.contains("doctor")) return "provider";
        return "";
    }

    private static String ownerForTag(String tag) {
        switch (tag) {
            case "patient":
            case "caregiver":
            case "provider":
            case "staff":
            case "unresolved":
                return tag;
            case "unassigned":
                return "unresolved";
            default:
                return "";
        }
    }

    private static String groupFor(String owner) {
        switch (owner) {
            case "patient": return "Patient";
            case "caregiver": return "Caregiver";
            case "provider":
            case "staff": return "Provider / Office";
            default: return "Unassigned";
        }
    }

    private static LocalDate validDate(String date) {
        if (date == null || !ISO_DATE.matcher(date.strip()).matches()) return null;
        try {
            return LocalDate.parse(date.strip());
        } catch (DateTimeParseException error) {
            return null;
        }
    }
}
