package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.yaml.snakeyaml.Yaml;

import java.time.LocalDate;
import java.util.Map;

/**
 * Export .md frontmatter for To-do Voice Memos (spec "Markdown export" and 2.1.0 checks)
 * and Meeting Notes normalization (spec 2.2.4 executive summary).
 */
public class MarkdownExportTest {
    private static final LocalDate NOV_28 = LocalDate.of(2026, 11, 28);
    private static final String SAVED = TaskMarkdown.savedChecklist(
        "## Tasks\n\n- [ ] Call the vet 📅 2026-11-30\n- [ ] Pick up the prescription");

    private static Map<String, Object> frontmatter(String markdown) {
        assertTrue(markdown, markdown.startsWith("---\n"));
        int end = markdown.indexOf("\n---\n", 4);
        return new Yaml().load(markdown.substring(4, end));
    }

    // --- To-do Voice Memo ---

    @Test
    public void namedMemoMatchesTheSpecExample() {
        assertEquals("---\n"
            + "recording_date: 2026-11-28\n"
            + "title: \"Weekend errands\"\n"
            + "---\n\n"
            + "## Tasks\n\n"
            + "- [ ] Call the vet 📅 2026-11-30\n"
            + "- [ ] Pick up the prescription\n", TaskMarkdown.forExport(SAVED, NOV_28, "Weekend errands"));
    }

    @Test
    public void unnamedMemoHasOnlyRecordingDate() {
        String exported = TaskMarkdown.forExport(SAVED, NOV_28, "");
        assertTrue(exported.startsWith("---\nrecording_date: 2026-11-28\n---\n\n## Tasks\n"));
        assertFalse(exported.contains("title:"));
        assertFalse(TaskMarkdown.forExport(SAVED, NOV_28, "   \n").contains("title:"));
    }

    @Test
    public void exportDropsTheInternalPromptHeader() {
        assertFalse(TaskMarkdown.forExport(SAVED, NOV_28, "").contains("fieldnotes_prompt"));
    }

    @Test
    public void exportKeepsUserEditsToTheBody() {
        String edited = TaskMarkdown.savedChecklist("## Tasks\n\n- [x] Call the vet 📅 2026-11-30\n- [ ] My own note");
        assertTrue(TaskMarkdown.forExport(edited, NOV_28, "")
            .endsWith("## Tasks\n\n- [x] Call the vet 📅 2026-11-30\n- [ ] My own note\n"));
    }

    @Test
    public void recordingDateParsesAsAYamlDate() {
        Object date = frontmatter(TaskMarkdown.forExport(SAVED, NOV_28, "")).get("recording_date");
        assertEquals("2026-11-28", new java.text.SimpleDateFormat("yyyy-MM-dd") {{
            setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        }}.format((java.util.Date) date));
    }

    @Test
    public void titleWithQuotesColonAndBackslashIsEscapedYaml() {
        String name = "Call \"Bob\": C:\\temp # notes";
        String exported = TaskMarkdown.forExport(SAVED, NOV_28, name);
        assertTrue(exported.contains("title: \"Call \\\"Bob\\\": C:\\\\temp # notes\"\n"));
        assertEquals(name, frontmatter(exported).get("title"));
    }

    @Test
    public void titleWithUnicodeAndLineSeparatorsRoundTripsThroughYaml() {
        String name = "Café plans\u2028line two\u0085end — 日本";
        assertEquals(name, frontmatter(TaskMarkdown.forExport(SAVED, NOV_28, name)).get("title"));
    }

    @Test
    public void titleThatLooksLikeYamlStaysAString() {
        for (String name : new String[] {"yes", "123", "null", "- item", "[a, b]", "{x: 1}", "'single'"}) {
            assertEquals(name, frontmatter(TaskMarkdown.forExport(SAVED, NOV_28, name)).get("title"));
        }
    }

    // --- Meeting Notes ---

    @Test
    public void meetingNotesKeepTheFullExecutiveSummary() {
        String model = "# Budget review\n\n## Executive Summary\n\n"
            + "Mr. Smith approved the plan. The budget rises next quarter.\nA second line stays too.\n\n"
            + "## Key Points\n\n1. First point\n2. Second point\n- Second point\n";
        String normalized = SummaryMarkdown.normalize(model, LocalDate.of(2026, 12, 1), true);
        assertEquals("---\n"
            + "title: \"Summary - Budget review\"\n"
            + "created: 2026-12-01\n"
            + "tags:\n  - meeting-notes\n  - summary\n"
            + "---\n"
            + "# Summary - Budget review\n\n"
            + "## Executive Summary\n\n"
            + "Mr. Smith approved the plan. The budget rises next quarter.\nA second line stays too.\n\n"
            + "## Key Points\n\n- First point\n- Second point\n", normalized);
        Map<String, Object> yaml = frontmatter(normalized);
        assertEquals("Summary - Budget review", yaml.get("title"));
        assertEquals(java.util.List.of("meeting-notes", "summary"), yaml.get("tags"));
    }

    @Test
    public void meetingNotesExportNameComesFromTheTitle() {
        String normalized = SummaryMarkdown.normalize("# Q4: Plan/Review?\n\nBody", LocalDate.of(2026, 12, 1), true);
        assertEquals("Summary - Q4 Plan Review.md", SummaryMarkdown.exportName(normalized));
        assertEquals("Fieldnotes-summary.md", SummaryMarkdown.exportName("No frontmatter"));
    }

    @Test
    public void meetingNotesWithoutATitleUseTheFallback() {
        String normalized = SummaryMarkdown.normalize("## Key Points\n\n- One", LocalDate.of(2026, 12, 1), true);
        assertTrue(normalized.startsWith("---\ntitle: \"Summary - Meeting Notes\"\n"));
    }
}
