package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;

/** The shared Markdown helpers and the edge cases they fixed. */
public class MarkdownSharedTest {
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);

    @Test
    public void unfenceRemovesAWholeReplyFence() {
        assertEquals("## Tasks\n- [ ] Call Sam", Markdown.unfence("```markdown\n## Tasks\n- [ ] Call Sam\n```"));
        assertEquals("## Tasks", Markdown.unfence("```\n## Tasks\n```  \n"));
        assertEquals("## Tasks", Markdown.unfence("```\n## Tasks"));
        assertEquals("No fence", Markdown.unfence("  No fence  "));
        assertEquals("", Markdown.unfence("```"));
    }

    @Test
    public void unfenceKeepsBackticksThatEndATextLine() {
        assertEquals("Run `npm test```", Markdown.unfence("```\nRun `npm test```"));
    }

    @Test
    public void visitNoteKeepsTrailingBackticksOnATextLine() {
        String note = VisitNotesMarkdown.normalize("```\n## Summary\n\nUse the code ```abc```",
            DEC_1, DEC_1);
        assertTrue(note, note.contains("Use the code ```abc```"));
    }

    @Test
    public void sentenceCapitalizesAndEnds() {
        assertEquals("Send the deck.", Markdown.sentence("send the deck"));
        assertEquals("Ready?", Markdown.sentence("ready?"));
        assertEquals("", Markdown.sentence(""));
    }

    @Test
    public void bodyAndFrontmatter() {
        String doc = "---\ntitle: \"A\"\n---\n# A\n\nText\n";
        assertEquals("# A\n\nText\n", Markdown.body(doc));
        assertEquals("title: \"A\"", Markdown.frontmatter(doc));
        assertEquals("Plain", Markdown.body("Plain"));
    }

    @Test
    public void hugeAmountsAreFlaggedInsteadOfFailingTheSummary() {
        assertEquals("## Tasks\n\n- [ ] Revisit this in 99999999999 days #needs-date #verify-date ➕ 2026-12-01",
            TaskMarkdown.fromModel("## Tasks\n- [ ] Revisit this in 99999999999 days", DEC_1));
        assertEquals("## Tasks\n\n- [ ] File it within 2000000000 business days #needs-date #verify-date ➕ 2026-12-01",
            TaskMarkdown.fromModel("## Tasks\n- [ ] File it within 2000000000 business days", DEC_1));
        assertEquals("## Tasks\n\n- [ ] Check back in 999 days ➕ 2026-12-01 📅 2029-08-26",
            TaskMarkdown.fromModel("## Tasks\n- [ ] Check back in 999 days", DEC_1));
        assertEquals("## Tasks\n\n- [ ] Pay invoice 4400 by the end of the month, due in 2025 days ➕ 2026-12-01 📅 2026-12-31",
            TaskMarkdown.fromModel("## Tasks\n- [ ] Pay invoice 4400 by the end of the month, due in 2025 days", DEC_1));
    }
}
