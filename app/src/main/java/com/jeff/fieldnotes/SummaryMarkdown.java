package com.jeff.fieldnotes;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SummaryMarkdown {
    private static final Pattern FRONTMATTER = Pattern.compile("\\A---\\h*\\R(.*?)\\R---\\h*(?:\\R|\\z)", Pattern.DOTALL);
    private static final Pattern TITLE = Pattern.compile("(?m)^title:\\h*(.+)$");
    private static final Pattern CREATED = Pattern.compile("(?m)^created:\\h*[^\\r\\n]*$");
    private static final Pattern HEADING = Pattern.compile("\\A#\\h+([^\\r\\n]+)(?:\\R|\\z)");
    private static final Pattern NUMBERED_TOPIC =
        Pattern.compile("^\\d+[.)]\\s+\\*\\*([^*]+)\\*\\*\\s*:\\s*(.+)$");
    private static final Set<String> MEETING_SECTIONS = Set.of("Executive Summary", "Key Points",
        "Main Topics", "Action Items", "Decisions", "What Changed", "Open Questions", "Risks / Blockers",
        "Discussion Notes", "Next Steps", "Related Notes");
    private static final String FALLBACK_TITLE = "Summary - Meeting Notes";

    private SummaryMarkdown() {}

    static String normalize(String raw, LocalDate created, boolean meetingNotes) {
        String markdown = raw.strip();
        if (markdown.startsWith("```")) {
            int firstBreak = markdown.indexOf('\n');
            if (firstBreak >= 0) markdown = markdown.substring(firstBreak + 1).strip();
            if (markdown.endsWith("\n```")) markdown = markdown.substring(0, markdown.length() - 4).stripTrailing();
        }
        if (markdown.isBlank()) throw new IllegalStateException("The model returned an empty summary.");
        Matcher frontmatter = FRONTMATTER.matcher(markdown);
        boolean hasMetadata = frontmatter.find();
        String metadata = hasMetadata ? frontmatter.group(1) : "";
        String body = markdown.substring(hasMetadata ? frontmatter.end() : 0).stripLeading();
        Matcher heading = HEADING.matcher(body);
        String h1 = heading.find() ? heading.group(1) : "";
        Matcher titleField = TITLE.matcher(metadata);
        String label = titleField.find() ? titleField.group(1) : h1;
        String title = safeTitle(label, meetingNotes);
        String titleLine = "title: \"" + title + "\"";
        metadata = TITLE.matcher(metadata).replaceAll("");
        metadata = CREATED.matcher(metadata).replaceAll("").strip();
        if (meetingNotes && !Pattern.compile("(?m)^tags:").matcher(metadata).find()) {
            metadata += (metadata.isEmpty() ? "" : "\n") + "tags:\n  - meeting-notes\n  - summary";
        }
        if (!h1.isEmpty()) body = body.substring(heading.end()).stripLeading();
        if (meetingNotes) body = cleanMeetingSections(body);
        return "---\n" + titleLine + "\ncreated: " + created
            + (metadata.isEmpty() ? "" : "\n" + metadata) + "\n---\n# " + title + "\n\n"
            + body.stripTrailing() + "\n";
    }

    private static String cleanMeetingSections(String body) {
        String section = "";
        StringBuilder output = new StringBuilder();
        Set<String> listLines = new HashSet<>();
        for (String line : body.split("\\R", -1)) {
            if (line.startsWith("### ") && MEETING_SECTIONS.contains(line.substring(4).strip())) {
                line = line.substring(1);
            }
            if (line.startsWith("## ")) {
                section = line.stripTrailing();
                listLines.clear();
            }
            if (section.equals("## Key Points")) line = line.replaceFirst("^\\d+[.)]\\s+", "- ");
            if (section.equals("## Main Topics")) {
                Matcher topic = NUMBERED_TOPIC.matcher(line);
                if (topic.matches()) line = "\n### " + topic.group(1).strip() + "\n\n" + topic.group(2);
            }
            if (line.strip().matches("[-*+]|- \\[ \\]")) continue;
            if (line.startsWith("- ") && !listLines.add(line.stripTrailing())) continue;
            output.append(line).append('\n');
        }
        return output.toString();
    }

    static String withSourceLink(String document, String stem) {
        String link = "[[" + stem + "]]";
        if (document.contains(link)) return document;
        String heading = "## Related Notes\n";
        int index = document.indexOf("\n" + heading);
        if (index < 0) return document.stripTrailing() + "\n\n" + heading + "\n- " + link + "\n";
        int body = index + 1 + heading.length();
        return document.substring(0, body) + "\n- " + link + "\n" + document.substring(body);
    }

    static String body(String markdown) {
        String content = markdown.stripLeading();
        Matcher frontmatter = FRONTMATTER.matcher(content);
        return frontmatter.find() ? content.substring(frontmatter.end()) : content;
    }

    static String recordingTitle(String markdown, String fallback) {
        if (VisitNotesMarkdown.isVisitSummary(markdown)) {
            String title = visitTitle(markdown);
            return title.isEmpty() ? fallback : title;
        }
        String content = markdown.stripLeading();
        Matcher frontmatter = FRONTMATTER.matcher(content);
        if (frontmatter.find()) {
            Matcher title = TITLE.matcher(frontmatter.group(1));
            if (title.find()) return safeTitle(title.group(1), false).replaceFirst("^Summary - ", "");
        }
        return fallback;
    }

    static String exportName(String markdown) {
        if (VisitNotesMarkdown.isVisitSummary(markdown)) {
            String title = visitTitle(markdown);
            return (title.isEmpty() ? "Visit Summary" : title) + ".md";
        }
        Matcher frontmatter = FRONTMATTER.matcher(markdown.stripLeading());
        if (frontmatter.find()) {
            Matcher title = TITLE.matcher(frontmatter.group(1));
            if (title.find()) return safeTitle(title.group(1), false) + ".md";
        }
        return "Fieldnotes-summary.md";
    }

    /** "Visit Summary: Dr. Patel | 2026-12-01" becomes "Visit Summary - Dr. Patel - 2026-12-01". */
    private static String visitTitle(String markdown) {
        String heading = VisitNotesMarkdown.title(markdown).replaceAll("\\h*[:|]\\h+", " - ");
        return heading.isBlank() ? "" : safeTitle(heading, false);
    }

    private static String safeTitle(String value, boolean prefix) {
        String label = value.strip().replaceAll("^['\"]|['\"]$", "")
            .replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", " ").replaceAll("\\s+", " ")
            .replaceAll("[. ]+$", "").strip();
        if (label.isBlank() || label.equalsIgnoreCase("Summary -")) return FALLBACK_TITLE;
        if (prefix && !label.startsWith("Summary - ")) label = "Summary - " + label;
        if (label.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\\..*)?")) label = "Summary - " + label;
        int length = label.codePointCount(0, label.length());
        if (length > 90) label = label.substring(0, label.offsetByCodePoints(0, 90)).replaceAll("[. ]+$", "");
        return label;
    }
}
